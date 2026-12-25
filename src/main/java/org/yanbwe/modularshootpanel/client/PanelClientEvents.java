package org.yanbwe.modularshootpanel.client;

import java.util.Optional;
import java.util.UUID;

import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshootpanel.ModularShootPanel;
import org.yanbwe.modularshootpanel.client.ui.PanelUiHost;
import org.yanbwe.modularshootpanel.network.InstallRequestPacket;
import org.yanbwe.modularshootpanel.network.UninstallRequestPacket;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client-side event wiring for the ModularShoot: Panel UI.
 *
 * <p>This {@code @EventBusSubscriber} registers on the NeoForge game bus for
 * the client physical side only, and routes the relevant screen/tick events to
 * the target-gun state machine ({@link TargetGunManager}) and the LDLib2 UI
 * host ({@link PanelUiHost}).</p>
 *
 * <p>Interaction routing:</p>
 * <ul>
 *   <li>Init + ClientTick keep the target-gun state refreshed while the
 *       inventory screen is open; Init also forces an initial data bind.</li>
 *   <li>Render.Post binds dirty state into {@link PanelUiHost} and paints the
 *       panel.</li>
 *   <li>MouseButtonPressed.Pre handles Shift+middle-click gun selection; a
 *       left-click on a plugin slot uninstalls it, and any other left-click on
 *       the panel starts a panel drag. Clicks on backpack slots record the
 *       pickup slot for install put-back.</li>
 *   <li>MouseButtonReleased.Pre stops a drag (persisting the position) or, when
 *       a carried plugin is released over a category container, sends an
 *       install request.</li>
 *   <li>MouseDragged.Pre moves the panel while a drag is in progress.</li>
 * </ul>
 *
 * <p>Scrolling is not handled here: the panel is rendered by {@link PanelUiHost}
 * and mouse input (including scroll) is already forwarded to the underlying
 * {@link com.lowdragmc.lowdraglib2.gui.ui.ModularUI} widget, whose own
 * {@code ScrollerView}/scrollable elements consume it.</p>
 *
 * <p><strong>Client-only.</strong> The {@code Dist.CLIENT} filter ensures this
 * class is registered only on the physical client; it must never be loaded on
 * dedicated servers.</p>
 */
@EventBusSubscriber(modid = ModularShootPanel.MODID, value = Dist.CLIENT)
public final class PanelClientEvents {

    /** Whether the player is currently dragging the panel. */
    private static boolean dragging;

    /** The mouse x where the drag started (screen space). */
    private static double dragStartMouseX;

    /** The mouse y where the drag started (screen space). */
    private static double dragStartMouseY;

    /** The panel x position captured when the drag started. */
    private static int dragStartPanelX;

    /** The panel y position captured when the drag started. */
    private static int dragStartPanelY;

    /** Private constructor: utility class with only static subscribers. */
    private PanelClientEvents() {
    }

    /**
     * Returns whether the given screen is one of the inventory-family panels
     * this mod attaches to: the survival {@link InventoryScreen} and its
     * creative sibling {@link CreativeModeInventoryScreen}.
     *
     * @param screen the active screen, possibly {@code null}
     * @return {@code true} when the screen is a panel-carrying inventory screen
     */
    private static boolean isPanelScreen(Screen screen) {
        return screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen;
    }

    /**
     * Refreshes the target-gun state whenever the inventory screen is (re)built.
     *
     * <p>Opening (or resizing) the inventory screen is a good moment to
     * reconcile the panel's target and force an initial data bind so the very
     * first frame shows the correct gun.</p>
     *
     * @param event the init-post screen event
     */
    @SubscribeEvent
    public static void onInventoryScreenInit(ScreenEvent.Init.Post event) {
        if (!isPanelScreen(event.getScreen())) {
            return;
        }
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        // Re-target the main-hand gun every time the inventory opens; when the
        // main hand holds no gun, the current target is left untouched.
        ItemStack mainHand = player.getMainHandItem();
        if (ModularShootAPI.isGun(mainHand, player.registryAccess())) {
            TargetGunManager.getInstance().trySelectTarget(mainHand, player.registryAccess());
        }
        TargetGunManager.getInstance().tick(player);
        bindDirty(player);
    }

    /**
     * Renders the shoot-panel UI after the inventory screen is drawn, binding
     * any pending data changes first.
     *
     * @param event the render-post screen event
     */
    @SubscribeEvent
    public static void onInventoryScreenRender(ScreenEvent.Render.Post event) {
        if (!isPanelScreen(event.getScreen())) {
            return;
        }
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (TargetGunManager.getInstance().consumeDirty() || !PanelUiHost.isDataBound()) {
            bindDirty(player);
        }
        PanelUiHost.render(
                event.getGuiGraphics(),
                event.getScreen(),
                event.getMouseX(),
                event.getMouseY(),
                event.getPartialTick());
        // The panel renders above the vanilla floating (carried) item, so a
        // plugin dragged over the panel would be hidden behind it; redraw the
        // carried stack on top so the dragged plugin stays visible.
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty()) {
            var gui = event.getGuiGraphics();
            int fx = (int) event.getMouseX() - 8;
            int fy = (int) event.getMouseY() - 8;
            gui.renderItem(carried, fx, fy);
            gui.renderItemDecorations(Minecraft.getInstance().font, carried, fx, fy);
        }
    }

    /**
     * Keeps the target-gun state machine ticking every client tick while the
     * inventory screen is open.
     *
     * @param event the client post-tick event
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player != null && isPanelScreen(minecraft.screen)) {
            TargetGunManager.getInstance().tick(player);
        }
    }

    /**
     * Binds the current target-gun snapshot into {@link PanelUiHost}.
     *
     * <p>Builds a fresh {@link PanelData} for the live target gun (or {@code null}
     * when there is none) and hands it to the UI host. A {@code null} snapshot
     * puts the panel into its empty state.</p>
     *
     * @param player the local (client) player; must not be {@code null}
     */
    private static void bindDirty(Player player) {
        ItemStack gun = TargetGunManager.getInstance().getTargetGun(player);
        PanelUiHost.bind(player, PanelData.build(player, gun, player.registryAccess()));
    }

    /**
     * Moves the shoot panel while it is being dragged.
     *
     * <p>Handled in the <em>Pre</em> phase on purpose: the vanilla container
     * screen ({@code AbstractContainerScreen#mouseDragged}) always returns
     * {@code true}, which makes NeoForge skip the {@code MouseDragged.Post}
     * event entirely, so the panel could never follow the cursor. The Pre event
     * fires before the screen method and is cancelled here so the vanilla drag
     * handler does not run either.</p>
     *
     * <p>The panel position is re-derived as the drag-start position plus the
     * cursor's move since the drag began, clamped to the screen bounds, and
     * written to {@link PanelConfig} so the next render follows the cursor.</p>
     *
     * @param event the mouse-dragged pre screen event
     */
    @SubscribeEvent
    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (isDragging()) {
            event.setCanceled(true);
            double dx = event.getMouseX() - dragStartMouseX;
            double dy = event.getMouseY() - dragStartMouseY;
            int x = clamp((int) Math.round(dragStartPanelX + dx), 0,
                    Math.max(0, event.getScreen().width - PanelUiHost.getPanelWidth()));
            int y = clamp((int) Math.round(dragStartPanelY + dy), 0,
                    Math.max(0, event.getScreen().height - PanelUiHost.getPanelHeight()));
            PanelConfig.setPosition(x, y);
            return;
        }
        // Not dragging the panel: forward the drag to the LDLib2 widget (e.g.
        // grabbing the scroll bar) and cancel when the widget consumes it.
        if (PanelUiHost.mouseDragged(event.getMouseX(), event.getMouseY(),
                event.getMouseButton(), event.getDragX(), event.getDragY())) {
            event.setCanceled(true);
        }
    }

    /**
     * Forwards mouse-wheel input over the panel to the LDLib2 widget so the
     * panel's scroll view can scroll; the event is cancelled so the vanilla
     * inventory screen does not also scroll.
     *
     * @param event the mouse-scrolled pre screen event
     */
    @SubscribeEvent
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!PanelUiHost.isOverPanel(event.getMouseX(), event.getMouseY())) {
            return;
        }
        event.setCanceled(true);
        PanelUiHost.mouseScrolled(event.getMouseX(), event.getMouseY(),
                event.getScrollDeltaX(), event.getScrollDeltaY());
    }

    /**
     * Routes inventory-screen mouse clicks into the panel interaction loop.
     *
     * <p>Only the inventory screen (the plain survival
     * {@link InventoryScreen} and its creative subclass) carries the panel, so
     * every other screen falls through untouched. Within it:</p>
     * <ul>
     *   <li><strong>Shift + middle-click</strong> on a gun slot selects that
     *       gun as the panel target ({@link TargetGunManager#trySelectTarget})
     *       and cancels the vanilla pick-block.</li>
     *   <li><strong>Left-click on a plugin slot</strong> on the panel cancels
     *       the click and issues an uninstall request for that plugin (blocking
     *       when the plugin is locked).</li>
     *   <li><strong>Left-click elsewhere on the panel</strong> is intercepted and
     *       starts a panel drag.</li>
     *   <li><strong>Left-click on a backpack slot</strong> (not intercepted)
     *       records the slot index — only when it actually picks an item up — so
     *       a failed install can return the plugin to the slot it came from.</li>
     * </ul>
     *
     * @param event the mouse-button-pressed pre screen event
     */
    @SubscribeEvent
    public static void onMouseButtonPressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        Player player = Minecraft.getInstance().player;
        if (player == null || !isPanelScreen(screen)) {
            return;
        }
        int button = event.getButton();
        double mx = event.getMouseX();
        double my = event.getMouseY();

        // Branch A: Shift + middle-click selects a gun slot as the panel target.
        if (button == 2 && Screen.hasShiftDown()) {
            if (screen instanceof AbstractContainerScreen<?> acs) {
                Slot slot = findHoveredSlot(acs, mx, my);
                if (slot != null && ModularShootAPI.isGun(slot.getItem(), player.registryAccess())
                        && TargetGunManager.getInstance().trySelectTarget(
                                slot.getItem(), player.registryAccess())) {
                    event.setCanceled(true);
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                            "modularshootpanel.target.selected", slot.getItem().getHoverName()), true);
                }
            }
            return;
        }

        if (button != 0) {
            return;
        }

        // Branch B: left-click panel interactions.
        if (PanelUiHost.isOverPanel(mx, my)) {
            // Always intercept — the click never reaches the inventory underneath.
            event.setCanceled(true);
            // 1) Collapse / expand toggle in the panel header.
            if (PanelUiHost.isOverToggle(mx, my)) {
                PanelUiHost.toggleCollapsed();
                return;
            }
            // 2) The header row is a drag zone: grabbing the title bar always
            //    moves the panel, never uninstalls (it wins over the slots that
            //    may sit right below it after scrolling).
            if (PanelUiHost.isOverHeader(mx, my)) {
                startDragging(mx, my);
                return;
            }
            // 3) Plugin slots: clicking one uninstalls that plugin.
            UIElement slot = PanelUiHost.getSlotAt(mx, my);
            if (slot != null) {
                PluginInstance inst = PanelUiHost.getPluginForSlot(slot);
                ItemStack gun = TargetGunManager.getInstance().getTargetGun(player);
                UUID targetUuid = TargetGunManager.getInstance().getTargetUuid();
                if (inst != null && gun != null && targetUuid != null
                        && !ModularShootAPI.isPluginLocked(gun, inst.instanceUuid())) {
                    PacketDistributor.sendToServer(new UninstallRequestPacket(targetUuid, inst.instanceUuid()));
                }
                // Locked slots are intercepted but never uninstalled.
                return;
            }
            // 4) Let the LDLib2 widget consume interactive elements first (e.g.
            //    the scroll-view's draggable scroll bar).
            if (PanelUiHost.mouseClicked(mx, my, button)) {
                return;
            }
            // 5) Everything else starts a panel drag.
            startDragging(mx, my);
            return;
        }

        // Branch C: left-click on a backpack slot (not intercepted): record the
        // slot index for the install-failure put-back, but only when the click is
        // actually a pick-up (nothing carried yet and the slot is not empty) so
        // later clicks that drop something back do not overwrite the record.
        if (screen instanceof AbstractContainerScreen<?> acs) {
            Slot hovered = findHoveredSlot(acs, mx, my);
            if (hovered != null && player.containerMenu.getCarried().isEmpty() && !hovered.getItem().isEmpty()) {
                PanelClientNetHandler.setLastPickupSlot(hovered.index);
            }
        }
    }

    /**
     * Completes panel mouse interactions on release.
     *
     * <p>Stops an active drag (persisting the dragged position), then — if a
     * plugin is carried and the release lands on a category container — cancels
     * the release (so vanilla does not drop the stack) and sends an
     * {@link InstallRequestPacket} for that container's type.</p>
     *
     * @param event the mouse-button-released pre screen event
     */
    @SubscribeEvent
    public static void onMouseButtonReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        Player player = Minecraft.getInstance().player;
        if (player == null || !isPanelScreen(event.getScreen())) {
            return;
        }

        if (isDragging()) {
            stopDragging();
            PanelConfig.save();
        } else {
            // Forward the release to the LDLib2 widget (e.g. releasing a
            // grabbed scroll bar) so its interaction state stays consistent.
            PanelUiHost.mouseReleased(event.getMouseX(), event.getMouseY(), event.getButton());
        }

        double mx = event.getMouseX();
        double my = event.getMouseY();
        ItemStack carried = player.containerMenu.getCarried();
        if (carried.isEmpty() || !ModularShootAPI.isPlugin(carried, player.registryAccess())) {
            return;
        }

        UUID targetUuid = TargetGunManager.getInstance().getTargetUuid();
        if (targetUuid == null) {
            return;
        }

        UIElement container = PanelUiHost.getContainerAt(mx, my);
        if (container == null) {
            return;
        }

        event.setCanceled(true);
        ResourceLocation preferredTypeId = PanelUiHost.getTypeForContainer(container);
        boolean creative = player.isCreative();
        PacketDistributor.sendToServer(new InstallRequestPacket(
                targetUuid,
                Optional.ofNullable(preferredTypeId),
                creative ? Optional.of(carried.copy()) : Optional.empty()));
    }

    /**
     * Returns the active container slot under the given point, or {@code null}.
     *
     * <p>Replicates the vanilla {@code AbstractContainerScreen#findSlot}
     * hit-test (the 1px-padded 18&times;18 screen-space box around each
     * active slot) so panel input sees exactly the same hovered slot the
     * screen would.</p>
     *
     * @param acs the container screen whose slots to scan
     * @param mx  the mouse x position (screen space)
     * @param my  the mouse y position (screen space)
     * @return the hovered {@link Slot}, or {@code null} when none is hovered
     */
    private static Slot findHoveredSlot(AbstractContainerScreen<?> acs, double mx, double my) {
        for (Slot slot : acs.getMenu().slots) {
            if (!slot.isActive()) {
                continue;
            }
            int x = acs.getGuiLeft() + slot.x - 1;
            int y = acs.getGuiTop() + slot.y - 1;
            if (PanelGeometry.hitTest(mx, my, x, y, 18, 18)) {
                return slot;
            }
        }
        return null;
    }

    /**
     * Marks the panel as being dragged and records the cursor's position and the
     * panel's current position as the drag baseline, so follow-up drag events can
     * move the panel without it "jumping" under the cursor.
     *
     * <p>The {@code PanelConfig} position is used as the starting point; a
     * "not customized" ({@code -1}) panel position is treated as {@code 0} for
     * the baseline.</p>
     *
     * @param mx the cursor's x coordinate when dragging started
     * @param my the cursor's y coordinate when dragging started
     */
    private static void startDragging(double mx, double my) {
        dragStartMouseX = mx;
        dragStartMouseY = my;
        // Baseline is the panel's actual rendered position (config value when
        // customized, otherwise the default spot beside the inventory window),
        // so the panel never jumps when the first drag starts.
        dragStartPanelX = PanelUiHost.getCurrentPanelX();
        dragStartPanelY = PanelUiHost.getCurrentPanelY();
        dragging = true;
    }

    /**
     * Clears the dragging state.
     */
    private static void stopDragging() {
        dragging = false;
    }

    /**
     * Returns whether the panel is currently being dragged.
     *
     * @return {@code true} when dragging
     */
    private static boolean isDragging() {
        return dragging;
    }

    /**
     * Clamps a value into the inclusive range {@code [min, max]}.
     *
     * @param value the value to clamp
     * @param min   the inclusive lower bound
     * @param max   the inclusive upper bound
     * @return the clamped value
     */
    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
