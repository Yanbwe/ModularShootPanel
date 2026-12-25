package org.yanbwe.modularshootpanel.client.ui;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshootpanel.ModularShootPanel;
import org.yanbwe.modularshootpanel.client.PanelConfig;
import org.yanbwe.modularshootpanel.client.PanelData;
import org.yanbwe.modularshootpanel.client.PanelUiDataBridge;
import org.yanbwe.modularshootpanel.client.TargetGunManager;

import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.utils.XmlUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * PanelUiHost is the client-only LDLib2 UI host for the ModularShoot panel.
 *
 * <p>This static facade owns the single lazily-initialised {@link ModularUI}
 * instance that renders the shoot-panel overlay / HUD. Its visual layout is
 * <em>XML driven</em>: on first use it loads the {@link #PANEL_XML} resource
 * (a copy of the user-authored {@code run/ldlib2/assets/ldlib2/panel.xml},
 * ore theme) via {@link XmlUtils#loadXml(ResourceLocation)}, deserialises it
 * into a {@link UI} and wraps it in a {@link ModularUI}. When that resource is
 * unavailable or malformed a lightweight placeholder UI is shown so the mod
 * never crashes on a missing resource.</p>
 *
 * <p>On top of the static template the host performs <em>data binding</em>: the
 * {@link #bind(Player, PanelData)} method fills the gun-name {@link Label},
 * the gun {@link ItemSlot} and — for every plugin category of the target gun —
 * a dynamically-created category container (copied from the
 * {@code type_accessory} template, keeping its {@code flex-row wrap} slot-row
 * layout) whose {@link ItemSlot}s each display one installed plugin stack. The
 * transient binding state is tracked in {@link #CONTAINER_TYPES},
 * {@link #SLOT_PLUGINS} and {@link #DYNAMIC_CONTAINERS}. The snapshot is
 * consumed through {@link PanelUiDataBridge} because the {@code client} data
 * records are package-private.</p>
 *
 * <p><em>Hit-query</em> helpers let the surrounding event code resolve what the
 * cursor is over: {@link #getSlotAt(double, double)} / {@link #getPluginForSlot}
 * for slot-click uninstall, {@link #getContainerAt(double, double)} /
 * {@link #getTypeForContainer} for drop-onto-category install, and
 * {@link #isOverPanel(double, double)} to decide whether a click should start a
 * panel drag. The underlying {@link ModularUI} input pass-throughs are also
 * forwarded here so the template's own interactive elements keep working.</p>
 *
 * <p>Lifecycle: {@link #ensureUi(Player)} creates the UI once per init cycle;
 * {@link #invalidate()} resets it and clears all binding state so the next use
 * re-loads the XML. Rendering and mouse input are thin pass-throughs to the
 * underlying {@link com.lowdragmc.lowdraglib2.gui.ui.ModularUI.ModularUIWidget}.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class PanelUiHost {

    /** Identifier of the XML UI template bounded to {@code assets/modularshootpanel/xml/panel.xml}. */
    public static final ResourceLocation PANEL_XML = ResourceLocation.parse("modularshootpanel:xml/panel.xml");

    /** Id of the root element inside {@link #PANEL_XML}. */
    private static final String ROOT_ID = "panel_root";

    /** Panel width (px), matching the XML root width, used for drag clamping. */
    public static final int PANEL_WIDTH = 78;

    /** Fallback panel height used before the first layout pass. */
    public static final int FALLBACK_PANEL_HEIGHT = 20;

    /** Id of the static gun-slot element. */
    private static final String GUN_SLOT_ID = "gun_slot";

    /** Id of the static gun-name label element. */
    private static final String GUN_NAME_ID = "gun_name";

    /** Id of the plugin-category container used as the runtime template. */
    private static final String TEMPLATE_ID = "type_accessory";

    /** Ids of the static (XML-authored) category containers removed on a rebuild. */
    private static final String[] STATIC_CONTAINER_IDS = {
            "type_barrel", "type_accessory", "type_magic"
    };

    /** The lazily initialised ModularUI. {@code null} until {@link #ensureUi(Player)}. */
    @Nullable
    private static ModularUI ui;

    /** The root element of the loaded XML template (the UI's root), or the placeholder root. */
    @Nullable
    private static UIElement root;

    /** The loaded {@link UI} object (kept so the root element stays reachable). */
    @Nullable
    private static UI uiObject;

    /** Guards against repeated template-load attempts once {@link #ensureUi(Player)} has run. */
    private static boolean initAttempted;

    /** Whether the last {@link #ensureUi(Player)} loaded the real XML template (vs. the placeholder). */
    private static boolean templateLoaded;

    /**
     * Maps each currently-displayed dynamic category container to the plugin
     * category id it represents, so a drop can resolve the target type id.
     */
    private static final Map<UIElement, ResourceLocation> CONTAINER_TYPES = new IdentityHashMap<>();

    /**
     * Maps each currently-displayed plugin {@link ItemSlot} to the plugin
     * instance it shows, so a slot click can resolve the instance to uninstall.
     */
    private static final Map<UIElement, PluginInstance> SLOT_PLUGINS = new IdentityHashMap<>();

    /**
     * The dynamic category containers created by the last
     * {@link #bind(Player, PanelData)} call; removed (and re-created) on the
     * next rebuild.
     */
    private static final List<UIElement> DYNAMIC_CONTAINERS = new ArrayList<>();

    /**
     * The category-container template taken out of the XML tree on the first
     * bind (so it never renders itself) and reused as the clone source for
     * every subsequent rebuild — the static element must survive target
     * switches, otherwise later binds have nothing to clone from.
     */
    @Nullable
    private static UIElement categoryTemplate;

    /** The panel's current screen-space x, last applied by {@link #applyPosition}. */
    private static int currentPanelX;

    /** The panel's current screen-space y, last applied by {@link #applyPosition}. */
    private static int currentPanelY;

    /** The screen the hosted UI was last initialised against (see {@link #ensureUiInitialized}). */
    @Nullable
    private static Screen initializedScreen;

    /** The category container currently highlighted while dragging a plugin over it. */
    @Nullable
    private static UIElement highlightedContainer;

    /** Whether the panel body is collapsed to just the title row. */
    private static boolean collapsed;

    /** The background texture of {@link #highlightedContainer} before it was highlighted. */
    @Nullable
    private static com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture savedContainerBackground;

    /** Whether a {@link #bind(Player, PanelData)} has actually run against the current UI. */
    private static boolean dataBound;

    /** The screen width at the last UI initialisation. */
    private static int initializedWidth;

    /** The screen height at the last UI initialisation. */
    private static int initializedHeight;

    private PanelUiHost() {
    }

    /**
     * Ensures the hosted {@link ModularUI} is initialised, loading it on first call.
     *
     * <p>If {@link #PANEL_XML} is present it is parsed into a {@link UI} and
     * wrapped in a {@link ModularUI}; the {@code panel_root} element is captured
     * in {@link #root}. Otherwise a placeholder UI carrying a hint message is
     * created so the caller can always render something. Repeated calls after
     * the first successful attempt are no-ops unless {@link #invalidate()} was
     * called in between.</p>
     *
     * @param player the local player; used for the server-bound side of the UI.
     *               May be null on a purely client frame.
     */
    public static void ensureUi(@Nullable Player player) {
        if (initAttempted) {
            return;
        }
        initAttempted = true;

        try {
            var document = XmlUtils.loadXml(PANEL_XML);
            if (document == null) {
                ModularShootPanel.LOGGER.warn("[PanelUiHost] panel.xml not found or unparseable: {}", PANEL_XML);
            }
            var xmlUi = UI.of(document);
            UIElement panelRoot = xmlUi.rootElement;
            // A taffy root node ignores absolute left/top (there is no parent to
            // offset against), so the panel element is wrapped in a full-screen
            // container: the wrapper sits at (0,0) and the panel becomes an
            // absolutely-positioned child whose left/top resolve against it.
            UIElement wrapper = new UIElement();
            wrapper.getLayout().widthPercent(100).heightPercent(100);
            wrapper.addChild(panelRoot);
            // Keep the stylesheets parsed from the XML (e.g. ore.lss driving
            // panel_bg / preview_bg) — a fresh UI.of without them would leave
            // every class-based style unapplied (no panel background).
            uiObject = UI.of(wrapper, xmlUi.stylesheets, size -> size);
            ui = new ModularUI(uiObject, player);
            root = panelRoot;
            templateLoaded = root != null && root.getId() != null && !root.getId().isEmpty();
            ModularShootPanel.LOGGER.info("[PanelUiHost] template loaded: root={} id={}", root != null, root != null ? root.getId() : null);
        } catch (RuntimeException e) {
            // A malformed / unreadable template must never take the panel down:
            // fall back to the placeholder.
            ModularShootPanel.LOGGER.warn("[PanelUiHost] failed to load panel.xml, using placeholder", e);
            uiObject = buildPlaceholderUI();
            ui = new ModularUI(uiObject, player);
            root = uiObject.rootElement;
            templateLoaded = false;
        }
    }

    /**
     * Whether a real XML template was loaded and its root element is available.
     *
     * @return {@code true} when {@link #PANEL_XML} loaded and {@code panel_root}
     *         was found.
     */
    public static boolean isTemplateLoaded() {
        return templateLoaded;
    }

    /**
     * Whether the hosted UI is ready for data binding (a real template loaded).
     *
     * @return {@code true} when {@link #ui} and {@link #root} are both present.
     */
    public static boolean isBound() {
        return ui != null && root != null;
    }

    /**
     * Binds the current {@link PanelData} snapshot into the hosted UI.
     *
     * <p>Called by the panel's event wiring (on dirty and on screen open) to
     * refresh the gun-name label, the gun slot and every plugin-category
     * container. When {@code data} is {@code null} the panel is put into its
     * empty state (dynamic containers cleared, gun slot emptied, gun name shows
     * the {@code modularshootpanel.panel.empty.hint} guide). Otherwise the gun
     * name/slot are filled and the category containers are fully rebuilt from
     * the snapshot's areas.</p>
     *
     * @param player the local (client) player, used to resolve the live target
     *               gun stack for the gun slot; may be {@code null}.
     * @param data   the panel-data snapshot to bind, or {@code null} for the
     *               empty (no target gun) state.
     */
    public static void bind(@Nullable Player player, @Nullable PanelData data) {
        if (ui == null || root == null) {
            ModularShootPanel.LOGGER.info("[PanelUiHost] bind skipped (ui={}, root={})", ui != null, root != null);
            return;
        }
        if (data != null) {
            var areas = PanelUiDataBridge.collectAreas(data);
            ModularShootPanel.LOGGER.info("[PanelUiHost] binding data: areas={} rows={}",
                    areas.size(), data.rows().size());
            for (var a : areas) {
                ModularShootPanel.LOGGER.info("[PanelUiHost]   area {} installed={} capacity={}",
                        a.typeId(), a.installed(), a.capacity());
            }
        } else {
            ModularShootPanel.LOGGER.info("[PanelUiHost] binding data: null (no target gun)");
        }

        // The panel title is a fixed text but must follow the game language.
        selectLabel("panel_title").ifPresent(label ->
                label.setValue(Component.translatable("modularshootpanel.panel.title")));

        if (data == null) {
            // No target gun: clear dynamic containers and show the empty guide.
            clearDynamicContainers();
            selectLabel(GUN_NAME_ID).ifPresent(label ->
                    label.setValue(Component.translatable("modularshootpanel.panel.empty.hint")));
            selectSlot(GUN_SLOT_ID).ifPresent(slot -> slot.setItem(ItemStack.EMPTY));
            dataBound = true;
            return;
        }

        // Gun name + gun slot.
        selectLabel(GUN_NAME_ID).ifPresent(label -> label.setValue(data.title()));
        ItemStack gun = null;
        if (player != null) {
            gun = TargetGunManager.getInstance().getTargetGun(player);
        }
        ItemStack gunStack = gun != null ? gun : ItemStack.EMPTY;
        selectSlot(GUN_SLOT_ID).ifPresent(slot -> slot.setItem(gunStack));

        rebuildCategoryContainers(player, data);
        dataBound = true;
    }

    /**
     * Rebuilds every dynamic plugin-category container from the given snapshot.
     *
     * <p>First removes all previously-created dynamic containers and the static
     * XML ones ({@link #STATIC_CONTAINER_IDS}), then clears the binding maps.
     * The {@code type_accessory} element is used as the runtime template (copied
     * before it is removed), replacing its label text with the category's
     * "{@code name(installed/capacity)}" summary and its slot-row with one
     * {@link ItemSlot} per installed plugin of that category.</p>
     *
     * @param player the local (client) player supplying registry access for
     *               plugin stacks; may be {@code null}.
     * @param data   the panel-data snapshot; must not be {@code null}.
     */
    private static void rebuildCategoryContainers(@Nullable Player player, PanelData data) {
        // Remove previous run's dynamic containers.
        clearDynamicContainers();

        // Grab (and cache) the runtime template. The static XML container is
        // removed from the tree so it never renders, but the reference is kept
        // as the clone source for every rebuild — it must survive target
        // switches, otherwise later binds have nothing to clone from.
        if (categoryTemplate == null) {
            categoryTemplate = root.selectId(TEMPLATE_ID).findFirst().orElse(null);
            if (categoryTemplate != null) {
                categoryTemplate.removeSelf();
            }
        }

        // Remove the remaining static XML category containers (the template is
        // handled above, so it is skipped here).
        for (String containerId : STATIC_CONTAINER_IDS) {
            if (containerId.equals(TEMPLATE_ID)) {
                continue;
            }
            root.selectId(containerId).findFirst().ifPresent(UIElement::removeSelf);
        }

        CONTAINER_TYPES.clear();
        SLOT_PLUGINS.clear();

        if (categoryTemplate == null) {
            ModularShootPanel.LOGGER.warn("[PanelUiHost] category template type_accessory not found");
            return;
        }
        ModularShootPanel.LOGGER.info("[PanelUiHost] category template found; rebuilding containers");

        for (PanelUiDataBridge.PanelAreaBinding area : PanelUiDataBridge.collectAreas(data)) {
            UIElement container = categoryTemplate.copy();
            container.setId("type_" + area.typeId().getPath());

            List<UIElement> children = container.getChildren();
            // children[0] = category name label, children[1] = count label
            // (installed/capacity), children[2] = the slot row. The name and the
            // count are on separate lines so a long category name can never push
            // the count out of the panel.
            if (children.size() > 0 && children.get(0) instanceof Label nameLabel) {
                nameLabel.setValue(area.name());
            }
            if (children.size() > 1 && children.get(1) instanceof Label countLabel) {
                countLabel.setValue(Component.literal(
                        "(" + area.installed() + "/" + area.capacity() + ")")
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }

            if (children.size() > 2) {
                UIElement slotRow = children.get(2);
                // Keep one copy of the template slot before clearing the example slots.
                UIElement slotTemplate = slotPickSlotTemplate(slotRow);
                for (UIElement example : new ArrayList<>(slotRow.getChildren())) {
                    example.removeSelf();
                }
                if (slotTemplate != null) {
                    List<PluginInstance> plugins = PanelUiDataBridge.collectPlugins(data, area.typeId());
                    for (int i = 0; i < plugins.size(); i++) {
                        PluginInstance instance = plugins.get(i);
                        ItemStack pluginStack = buildPluginStack(instance.pluginId(), player);
                        if (pluginStack == null) {
                            // The API refuses stacks for plugins whose definition no longer resolves.
                            ModularShootPanel.LOGGER.warn("[PanelUiHost] no plugin stack for {}; slot skipped",
                                    instance.pluginId());
                            continue;
                        }
                        ItemSlot slot = (ItemSlot) slotTemplate.copy();
                        slot.setItem(pluginStack);
                        slot.setId("slot_" + area.typeId().getPath() + "_" + i);
                        slotRow.addChild(slot);
                        SLOT_PLUGINS.put(slot, instance);
                    }
                }
            }

            UIElement content = root.selectId("panel_content").findFirst().orElse(root);
            content.addChild(container);
            CONTAINER_TYPES.put(container, area.typeId());
            DYNAMIC_CONTAINERS.add(container);
            ModularShootPanel.LOGGER.info("[PanelUiHost] created container {} with {} slots",
                    area.typeId(), SLOT_PLUGINS.size());
        }
    }

    /**
     * Picks an {@link ItemSlot} template element from the given (still-populated)
     * slot row, preferring a child typed {@code item-slot}.
     *
     * @param slotRow the container's slot-row element that still holds the
     *                example slots.
     * @return the first {@link ItemSlot} child to clone, or {@code null} when
     *         the row has none.
     */
    @Nullable
    private static UIElement slotPickSlotTemplate(UIElement slotRow) {
        UIElement byId = slotRow.selectId("item-slot").findFirst().orElse(null);
        if (byId != null) {
            return byId;
        }
        return slotRow.allChildrenStream().filter(e -> e instanceof ItemSlot).findFirst().orElse(null);
    }

    /**
     * Builds a plugin stack carrying the given plugin id through the public API.
     *
     * @param pluginId the plugin id to embed in the stack.
     * @param player   the local player supplying registry access; may be
     *                 {@code null}.
     * @return a fresh plugin {@link ItemStack}, or {@code null} when no player
     *         is available or the API cannot build the stack (e.g. the plugin
     *         definition no longer resolves).
     */
    @Nullable
    private static ItemStack buildPluginStack(ResourceLocation pluginId, @Nullable Player player) {
        if (player == null) {
            return null;
        }
        return ModularShootAPI.createPluginStack(pluginId, player.registryAccess()).value().orElse(null);
    }

    /**
     * Returns the currently-displayed {@link Label} with the given id, if any.
     *
     * @param id the element id.
     * @return an optional holding the {@link Label}, or empty when absent/typed differently.
     */
    private static Optional<Label> selectLabel(String id) {
        return root == null ? Optional.empty() : root.selectId(id, Label.class).findFirst();
    }

    /**
     * Returns the currently-displayed {@link ItemSlot} with the given id, if any.
     *
     * @param id the element id.
     * @return an optional holding the {@link ItemSlot}, or empty when absent/typed differently.
     */
    private static Optional<ItemSlot> selectSlot(String id) {
        return root == null ? Optional.empty() : root.selectId(id, ItemSlot.class).findFirst();
    }

    /**
     * Removes every dynamic container created by the last {@link #bind} call.
     */
    private static void clearDynamicContainers() {
        for (UIElement container : DYNAMIC_CONTAINERS) {
            container.removeSelf();
        }
        DYNAMIC_CONTAINERS.clear();
    }

    /**
     * Returns the plugin-slot element under the given point, if any.
     *
     * @param mx the cursor x in GUI-scaled (screen) coordinates.
     * @param my the cursor y in GUI-scaled (screen) coordinates.
     * @return the hovered plugin {@link ItemSlot}, or {@code null} when none.
     */
    @Nullable
    public static UIElement getSlotAt(double mx, double my) {
        for (UIElement slot : SLOT_PLUGINS.keySet()) {
            if (slot.hitTest(mx, my) != null) {
                return slot;
            }
        }
        return null;
    }

    /**
     * Returns the category-container element under the given point, if any.
     *
     * @param mx the cursor x in GUI-scaled (screen) coordinates.
     * @param my the cursor y in GUI-scaled (screen) coordinates.
     * @return the hovered category container, or {@code null} when none.
     */
    @Nullable
    public static UIElement getContainerAt(double mx, double my) {
        for (UIElement container : CONTAINER_TYPES.keySet()) {
            if (container.hitTest(mx, my) != null) {
                return container;
            }
        }
        return null;
    }

    /**
     * Returns the plugin instance shown by the given plugin slot, if any.
     *
     * @param slot the plugin {@link UIElement} (an {@link ItemSlot}) to look up.
     * @return the bound {@link PluginInstance}, or {@code null} when not bound.
     */
    @Nullable
    public static PluginInstance getPluginForSlot(UIElement slot) {
        return SLOT_PLUGINS.get(slot);
    }

    /**
     * Returns the plugin category id represented by the given container, if any.
     *
     * @param container the category container {@link UIElement} to look up.
     * @return the category {@link ResourceLocation}, or {@code null} when not bound.
     */
    @Nullable
    public static ResourceLocation getTypeForContainer(UIElement container) {
        return CONTAINER_TYPES.get(container);
    }

    /**
     * Whether the given point lies within the panel's root element.
     *
     * @param mx the cursor x in GUI-scaled (screen) coordinates.
     * @param my the cursor y in GUI-scaled (screen) coordinates.
     * @return {@code true} when the point is over the panel (root hit-test hit).
     */
    public static boolean isOverPanel(double mx, double my) {
        return root != null && root.hitTest(mx, my) != null;
    }

    /**
     * Whether the given point lies on the collapse/expand toggle button.
     *
     * @param mx the cursor x in GUI-scaled (screen) coordinates.
     * @param my the cursor y in GUI-scaled (screen) coordinates.
     * @return {@code true} when the point is over the toggle label.
     */
    public static boolean isOverToggle(double mx, double my) {
        if (root == null) {
            return false;
        }
        UIElement header = root.selectId("panel_header").findFirst().orElse(null);
        if (header == null) {
            return false;
        }
        // The toggle occupies the right-most strip of the header row; judged by
        // rectangle so it does not depend on the tiny label's hit-test.
        double hx = header.getPositionX();
        double hy = header.getPositionY();
        double hw = header.getSizeWidth();
        double hh = header.getSizeHeight();
        return mx >= hx + hw - 16 && mx < hx + hw && my >= hy && my < hy + hh;
    }

    /**
     * Whether the given point lies on the panel header (title row). The header
     * is a drag zone that always wins over the slot hit-test below it, so
     * grabbing the title bar moves the panel instead of uninstalling a plugin.
     *
     * @param mx the cursor x in GUI-scaled (screen) coordinates.
     * @param my the cursor y in GUI-scaled (screen) coordinates.
     * @return {@code true} when the point is over the header row.
     */
    public static boolean isOverHeader(double mx, double my) {
        if (root == null) {
            return false;
        }
        return root.selectId("panel_header").findFirst()
                .map(header -> header.hitTest(mx, my) != null)
                .orElse(false);
    }

    /**
     * Collapses the panel body to just the title row, or expands it back.
     *
     * <p>The scroll view is hidden and forced to zero height so the root
     * shrinks to the header; expanding restores the auto height. The UI is
     * re-initialised afterwards so the layout re-measures.</p>
     */
    public static void toggleCollapsed() {
        if (root == null) {
            return;
        }
        collapsed = !collapsed;
        root.selectId("panel_scroller").findFirst().ifPresent(scroller -> {
            // display:none takes the scroll view out of the layout entirely so
            // the root shrinks to the title row (LayoutStyle setters cannot be
            // used directly — their overloads expose taffy types).
            if (collapsed) {
                scroller.addLocalStylesheet("#panel_scroller { display: none; }");
            } else {
                scroller.clearLocalStylesheets();
            }
            scroller.markTaffyStyleDirty();
        });
        if (ui != null && initializedScreen != null) {
            ui.setScreenAndInit(initializedScreen);
        }
        root.selectId("panel_toggle").findFirst().ifPresent(toggle -> {
            if (toggle instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.Button button) {
                button.setText(collapsed ? "+" : "-");
            } else if (toggle instanceof Label label) {
                label.setValue(Component.literal(collapsed ? "+" : "-"));
            }
        });
    }

    /**
     * Whether the panel body is currently collapsed.
     *
     * @return {@code true} when collapsed to the title row.
     */
    public static boolean isCollapsed() {
        return collapsed;
    }

    /**
     * Builds the placeholder UI shown when no panel template exists yet.
     *
     * <p>A full-screen root element carries a single grey {@link Label}
     * explaining that the panel template is not ready.</p>
     *
     * @return a {@link UI} wrapping the placeholder root element.
     */
    private static UI buildPlaceholderUI() {
        var placeholderRoot = new UIElement();
        placeholderRoot.getLayout().widthPercent(100).heightPercent(100);
        var hint = new Label().setText(
                        Component.literal("Panel UI template not ready - missing modularshootpanel:xml/panel.xml"))
                .textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        placeholderRoot.addChildren(hint);
        return UI.of(placeholderRoot);
    }

    /**
     * Renders the hosted UI, initialising it on demand.
     *
     * <p>If no local player is available yet the frame is skipped. This should
     * be called every client frame that should draw the panel.</p>
     *
     * @param gui         the {@link GuiGraphics} to render into.
     * @param mouseX      the current mouse x in GUI-scaled coordinates.
     * @param mouseY      the current mouse y in GUI-scaled coordinates.
     * @param partialTick the partial tick time between game ticks.
     */
    public static void render(GuiGraphics gui, Screen screen, int mouseX, int mouseY, float partialTick) {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        // GUN_ONLY display mode: hide the panel entirely while no target gun is
        // selected (matches the design's "有枪才显示" mode).
        if (PanelConfig.getDisplayMode() == PanelConfig.DisplayMode.GUN_ONLY
                && TargetGunManager.getInstance().getTargetUuid() == null) {
            return;
        }
        ensureUi(player);
        if (ui == null) {
            return;
        }
        ensureUiInitialized(screen);
        if (root != null) {
            applyPosition(screen);
        }
        updateContainerHighlight(player, mouseX, mouseY);
        ui.getWidget().render(gui, mouseX, mouseY, partialTick);
    }

    /**
     * Highlights the category container currently under the cursor while the
     * player drags a plugin, and clears the highlight once the cursor leaves
     * (or the carried item is no longer a plugin).
     *
     * <p>Uses a translucent white overlay on the container's background so the
     * drop target is obvious; the original background is restored when the
     * highlight moves away.</p>
     *
     * @param player the local (client) player whose carried stack is inspected.
     * @param mx     the cursor x in screen coordinates.
     * @param my     the cursor y in screen coordinates.
     */
    private static void updateContainerHighlight(Player player, double mx, double my) {
        UIElement target = null;
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty() && ModularShootAPI.isPlugin(carried, player.registryAccess())) {
            target = getContainerAt(mx, my);
        }
        if (target == highlightedContainer) {
            return;
        }
        if (highlightedContainer != null) {
            UIElement previous = highlightedContainer;
            var previousBackground = savedContainerBackground;
            highlightedContainer = null;
            savedContainerBackground = null;
            if (previousBackground != null) {
                previous.style(s -> s.backgroundTexture(previousBackground));
            }
        }
        if (target != null) {
            savedContainerBackground = target.getStyle().backgroundTexture();
            target.style(s -> s.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0x50FFFFFF)));
            highlightedContainer = target;
        }
    }

    /**
     * Initialises the hosted {@link ModularUI} with the current screen once (or
     * again when the screen / its size changed).
     *
     * <p>Without {@link ModularUI#setScreenAndInit(Screen)} the layout measures
     * against a zero-sized canvas and nothing is drawn, so this must run before
     * the first render.</p>
     *
     * @param screen the active screen (its size feeds the layout).
     */
    private static void ensureUiInitialized(Screen screen) {
        if (initializedScreen != screen || initializedWidth != screen.width || initializedHeight != screen.height) {
            ui.setScreenAndInit(screen);
            initializedScreen = screen;
            initializedWidth = screen.width;
            initializedHeight = screen.height;
        }
    }

    /**
     * Places the panel root at the configured (or default) screen position.
     *
     * <p>The root element's on-screen position is derived from
     * {@link ModularUI#getLeftPos()}/{@code getTopPos()}, which {@code init}
     * computes from the root's <em>taffy layout location</em> when the root is
     * absolutely positioned (otherwise the root is centered on the screen).
     * A local stylesheet therefore sets {@code position: absolute; left; top}
     * on {@code panel_root} and the UI is re-initialised so the left/top are
     * re-derived — the configured {@link PanelConfig} position wins when set,
     * otherwise the default spot to the right of the inventory window is
     * used. Re-initialising only runs when the position actually changed
     * (e.g. while dragging), keeping idle frames cheap.</p>
     *
     * @param screen the active screen (used for the default position)
     */
    private static void applyPosition(Screen screen) {
        int x;
        int y;
        if (PanelConfig.getPanelX() < 0) {
            if (screen instanceof AbstractContainerScreen<?> acs) {
                x = acs.getGuiLeft() + acs.getXSize() + 2;
                y = acs.getGuiTop() + 2;
            } else {
                x = screen.width - PANEL_WIDTH - 4;
                y = 4;
            }
        } else {
            x = PanelConfig.getPanelX();
            y = PanelConfig.getPanelY();
        }
        x = Math.max(0, Math.min(x, screen.width - PANEL_WIDTH));
        y = Math.max(0, Math.min(y, screen.height - Math.max(1, getPanelHeight())));
        if (x == currentPanelX && y == currentPanelY) {
            return;
        }
        currentPanelX = x;
        currentPanelY = y;
        root.clearLocalStylesheets();
        root.addLocalStylesheet("#" + ROOT_ID + " { position: absolute; left: " + x + "; top: " + y + "; }");
        // The left/top above only take effect once the layout is recomputed and
        // ModularUI re-derives leftPos/topPos from the root's taffy location, so
        // re-initialise unconditionally (the ensureUiInitialized guard would
        // otherwise skip this because the screen was already initialised).
        ui.setScreenAndInit(screen);
        initializedScreen = screen;
        initializedWidth = screen.width;
        initializedHeight = screen.height;
        ModularShootPanel.LOGGER.debug("[PanelUiHost] panel positioned at ({}, {})", x, y);
    }

    /**
     * Returns the panel's current measured width, or {@link #PANEL_WIDTH} before
     * the first layout pass.
     *
     * @return the panel width in screen pixels.
     */
    public static int getPanelWidth() {
        if (root != null && root.getSizeWidth() > 0) {
            return (int) root.getSizeWidth();
        }
        return PANEL_WIDTH;
    }

    /**
     * Returns the panel's current measured height, or
     * {@link #FALLBACK_PANEL_HEIGHT} before the first layout pass.
     *
     * @return the panel height in screen pixels.
     */
    public static int getPanelHeight() {
        if (root != null && root.getSizeHeight() > 0) {
            return (int) root.getSizeHeight();
        }
        return FALLBACK_PANEL_HEIGHT;
    }

    /**
     * Returns the panel's current screen-space x (last applied position).
     *
     * @return the panel x, matching what was rendered on the last frame.
     */
    public static int getCurrentPanelX() {
        return currentPanelX;
    }

    /**
     * Returns the panel's current screen-space y (last applied position).
     *
     * @return the panel y, matching what was rendered on the last frame.
     */
    public static int getCurrentPanelY() {
        return currentPanelY;
    }

    /**
     * Forwards a mouse-click to the hosted UI.
     *
     * @param mouseX X position of the mouse in GUI-scaled coordinates.
     * @param mouseY Y position of the mouse in GUI-scaled coordinates.
     * @param button the mouse button (as used by GameMouseButton).
     * @return {@code true} if the UI consumed the click.
     */
    public static boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!ensureUiForInput()) {
            return false;
        }
        return ui.getWidget().mouseClicked(mouseX, mouseY, button);
    }

    /**
     * Forwards a mouse-release to the hosted UI.
     *
     * @param mouseX X position of the mouse in GUI-scaled coordinates.
     * @param mouseY Y position of the mouse in GUI-scaled coordinates.
     * @param button the released mouse button.
     * @return {@code true} if the UI consumed the release.
     */
    public static boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!ensureUiForInput()) {
            return false;
        }
        return ui.getWidget().mouseReleased(mouseX, mouseY, button);
    }

    /**
     * Forwards a mouse-drag to the hosted UI.
     *
     * @param mouseX X position of the mouse in GUI-scaled coordinates.
     * @param mouseY Y position of the mouse in GUI-scaled coordinates.
     * @param button the dragged mouse button.
     * @param dragX  the horizontal drag delta since the last event.
     * @param dragY  the vertical drag delta since the last event.
     * @return {@code true} if the UI consumed the drag.
     */
    public static boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!ensureUiForInput()) {
            return false;
        }
        return ui.getWidget().mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /**
     * Forwards a mouse-scroll to the hosted UI.
     *
     * @param mouseX X position of the mouse in GUI-scaled coordinates.
     * @param mouseY Y position of the mouse in GUI-scaled coordinates.
     * @param deltaX the horizontal scroll amount.
     * @param deltaY the vertical scroll amount.
     * @return {@code true} if the UI consumed the scroll.
     */
    public static boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (!ensureUiForInput()) {
            return false;
        }
        return ui.getWidget().mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    /**
     * Forwards a mouse-move to the hosted UI.
     *
     * @param mouseX X position of the mouse in GUI-scaled coordinates.
     * @param mouseY Y position of the mouse in GUI-scaled coordinates.
     */
    public static void mouseMoved(double mouseX, double mouseY) {
        if (!ensureUiForInput()) {
            return;
        }
        ui.getWidget().mouseMoved(mouseX, mouseY);
    }

    /**
     * Initialises the UI for an input event and reports whether input can be forwarded.
     *
     * @return {@code true} when the UI is ready to receive input.
     */
    private static boolean ensureUiForInput() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        ensureUi(player);
        return ui != null;
    }

    /**
     * Drops the current UI and forces the next use to re-init.
     *
     * <p>Also clears all transient binding state. Call on resource reload and on
     * world switch so a re-exported (or newly designed) template is picked up.</p>
     */
    public static void invalidate() {
        clearDynamicContainers();
        CONTAINER_TYPES.clear();
        SLOT_PLUGINS.clear();
        ui = null;
        uiObject = null;
        root = null;
        initAttempted = false;
        templateLoaded = false;
        initializedScreen = null;
        dataBound = false;
        categoryTemplate = null;
        highlightedContainer = null;
        savedContainerBackground = null;
        collapsed = false;
    }

    /**
     * Whether {@link #bind(Player, PanelData)} has run against the current UI.
     *
     * @return {@code true} once the panel data has been bound at least once.
     */
    public static boolean isDataBound() {
        return dataBound;
    }
}
