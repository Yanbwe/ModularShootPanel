package org.yanbwe.modularshootpanel.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.yanbwe.modularshoot.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshootpanel.ModularShootPanel;
import org.yanbwe.modularshootpanel.network.InstallRequestPacket;
import org.yanbwe.modularshootpanel.network.UninstallRequestPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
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
 * Client-side event wiring for the ModularShoot: Panel overlay.
 *
 * <p>This {@code @EventBusSubscriber} registers on the NeoForge game bus for
 * the client physical side only, and forwards the relevant screen/tick events
 * to the state machine ({@link TargetGunManager}) and the overlay renderer
 * ({@link PanelOverlayRenderer}).</p>
 *
 * <p>Interaction routing:</p>
 * <ul>
 *   <li>Init + ClientTick keep the target-gun state refreshed while the
 *       inventory screen is open.</li>
 *   <li>Render.Post paints the shoot panel.</li>
 *   <li>MouseDragged.Post moves the panel while {@link PanelOverlayRenderer}
 *       reports a drag in progress.</li>
 *   <li>MouseScrolled.Pre scrolls the plugin list while the cursor is over the
 *       panel body.</li>
 *   <li>MouseButtonPressed.Pre handles Shift+middle-click gun selection, the
 *       reset button, drag start, and the per-row uninstall button, and blocks
 *       left-clicks from falling through the panel to the slots beneath it.</li>
 *   <li>MouseButtonReleased.Pre stops a drag and persists the position, and
 *       turns a left-release over an install area into an install request.</li>
 * </ul>
 *
 * <p><strong>Client-only.</strong> The {@code Dist.CLIENT} filter ensures this
 * class is registered only on the physical client; it must never be loaded on
 * dedicated servers.</p>
 */
@EventBusSubscriber(modid = ModularShootPanel.MODID, value = Dist.CLIENT)
public final class PanelClientEvents {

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
     * reconcile the panel's target: this hooks the same
     * {@link TargetGunManager#tick(Player)} call that the per-frame tick uses,
     * so the very first render shows the correct gun.</p>
     *
     * @param event the init-post screen event
     */
    @SubscribeEvent
    public static void onInventoryScreenInit(ScreenEvent.Init.Post event) {
        if (!isPanelScreen(event.getScreen())) {
            return;
        }
        Player player = Minecraft.getInstance().player;
        if (player != null) {
            TargetGunManager.getInstance().tick(player);
        }
    }

    /**
     * Renders the shoot-panel overlay after the inventory screen is drawn.
     *
     * <p>Only fires for {@link InventoryScreen} (which includes the normal
     * survival inventory); the renderer is invoked with the mouse/partial-tick
     * values carried by the event. The event is not cancellable, so this runs
     * above everything the screen already drew.</p>
     *
     * @param event the render-post screen event
     */
    @SubscribeEvent
    public static void onInventoryScreenRender(ScreenEvent.Render.Post event) {
        if (!isPanelScreen(event.getScreen())) {
            return;
        }
        PanelOverlayRenderer.render(
                event.getGuiGraphics(),
                event.getScreen(),
                event.getMouseX(),
                event.getMouseY(),
                event.getPartialTick());
    }

    /**
     * Keeps the target-gun state machine ticking every client tick while the
     * inventory screen is open.
     *
     * <p>The event carries no level reference, so the local player is obtained
     * from {@link Minecraft}. If the player is momentarily {@code null} the
     * tick is skipped for this frame.</p>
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
     * Moves the shoot panel while it is being dragged by its title bar.
     *
     * <p>The panel position is re-derived every drag event as the cursor minus
     * the offset captured when the drag started, clamped to the screen bounds,
     * and written to {@link PanelConfig} so the next render follows the
     * cursor. The drag state is started by the mouse-press handler in this
     * class; this subscriber only reacts while it is already active.</p>
     *
     * @param event the mouse-dragged post screen event
     */
    @SubscribeEvent
    public static void onMouseDragged(ScreenEvent.MouseDragged.Post event) {
        if (!PanelOverlayRenderer.isDragging()) {
            return;
        }
        int x = (int) Math.round(event.getMouseX() - PanelOverlayRenderer.getDragOffsetX());
        int y = (int) Math.round(event.getMouseY() - PanelOverlayRenderer.getDragOffsetY());
        Screen screen = event.getScreen();
        x = Math.max(0, Math.min(x, screen.width - PanelOverlayRenderer.PANEL_WIDTH));
        // Clamp to the actual panel height so a tall/collapsed panel can never
        // be dragged off the bottom and end up truncated.
        PanelOverlayRenderer.Layout l = PanelOverlayRenderer.getLayout();
        int maxY = l != null ? screen.height - l.h() : screen.height - PanelOverlayRenderer.TITLE_HEIGHT;
        y = Math.max(0, Math.min(y, maxY));
        PanelConfig.setPosition(x, y);
    }

    /**
     * Scrolls the plugin list when the cursor is over the panel body.
     *
     * <p>When the mouse is over the body, the event is cancelled (so the
     * vanilla inventory screen does not also scroll) and the scroll delta is
     * forwarded to the renderer.</p>
     *
     * @param event the mouse-scrolled pre screen event
     */
    @SubscribeEvent
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (PanelOverlayRenderer.isOverBody(event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            PanelOverlayRenderer.scrollBy(event.getScrollDeltaY());
        }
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
     *   <li><strong>Left-click on the reset button</strong> resets and saves
     *       the panel position.</li>
     *   <li><strong>Left-click on the title bar</strong> starts a panel drag.</li>
     *   <li><strong>Left-click elsewhere on the panel</strong> is intercepted:
     *       on an installed row's {@code ✕} button it issues an uninstall
     *       request (blocking locked rows), and in all other panel regions it
     *       simply blocks the click from falling through to the inventory slots
     *       underneath.</li>
     *   <li><strong>Left-click on a backpack slot</strong> (not intercepted)
     *       records the slot index — only when it actually picks an item up
     *       (nothing already carried and the slot non-empty) — so a failed
     *       install can return the plugin to the slot it came from.</li>
     * </ul>
     *
     * @param event the mouse-button-pressed pre screen event
     */
    @SubscribeEvent
    public static void onMouseButtonPressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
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
                    player.displayClientMessage(Component.translatable(
                            "modularshootpanel.target.selected", slot.getItem().getHoverName()), true);
                }
            }
            return;
        }

        if (button != 0) {
            return;
        }

        // Branch B: left-click panel interactions.
        if (PanelOverlayRenderer.isOverResetButton(mx, my)) {
            event.setCanceled(true);
            PanelConfig.resetPosition();
            PanelConfig.save();
            return;
        }
        if (PanelOverlayRenderer.isOverTitleBar(mx, my)) {
            event.setCanceled(true);
            PanelOverlayRenderer.startDragging(mx, my);
            return;
        }
        if (PanelOverlayRenderer.isOverPanel(mx, my)) {
            // Always intercept — the panel must never let clicks reach the
            // inventory slots it covers.
            event.setCanceled(true);
            handleUninstallButtonClick(player, mx, my);
            return;
        }

        // Branch C: left-click on a backpack slot (not intercepted): record the
        // slot index for the install-failure put-back, but only when the click is
        // actually a pick-up (nothing carried yet and the slot is not empty) so
        // later clicks that drop something back do not overwrite the record.
        if (screen instanceof AbstractContainerScreen<?> acs) {
            Slot slot = findHoveredSlot(acs, mx, my);
            if (slot != null && player.containerMenu.getCarried().isEmpty() && !slot.getItem().isEmpty()) {
                PanelClientNetHandler.setLastPickupSlot(slot.index);
            }
        }
    }

    /**
     * Completes panel mouse interactions on release.
     *
     * <p>Stops an active drag and persists the dragged position, then — if the
     * cursor is over an install area while a plugin is carried — sends an
     * {@link InstallRequestPacket} for that area's preferred plugin type
     * (cancelling the release so vanilla does not drop the stack). The
     * preferred type id is derived from the target gun's effective slot
     * categories in the same order the renderer displays them.</p>
     *
     * @param event the mouse-button-released pre screen event
     */
    @SubscribeEvent
    public static void onMouseButtonReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        Player player = Minecraft.getInstance().player;
        if (player == null || !isPanelScreen(event.getScreen())) {
            return;
        }

        if (PanelOverlayRenderer.isDragging()) {
            PanelOverlayRenderer.stopDragging();
            PanelConfig.save();
        }

        double mx = event.getMouseX();
        double my = event.getMouseY();
        int area = PanelOverlayRenderer.isOverArea(mx, my);
        ItemStack carried = player.containerMenu.getCarried();
        if (area < 0 || carried.isEmpty() || !ModularShootAPI.isPlugin(carried, player.registryAccess())) {
            return;
        }

        PanelOverlayRenderer.Layout l = PanelOverlayRenderer.getLayout();
        if (l == null) {
            return;
        }
        UUID targetUuid = TargetGunManager.getInstance().getTargetUuid();
        if (targetUuid == null) {
            return;
        }
        event.setCanceled(true);
        ResourceLocation preferredTypeId = resolveInstallAreaTypeId(player, area);
        boolean creative = player.isCreative();
        PacketDistributor.sendToServer(new InstallRequestPacket(
                targetUuid,
                Optional.ofNullable(preferredTypeId),
                creative ? Optional.of(carried.copy()) : Optional.empty()));
    }

    /**
     * Handles a left-click on a panel row's uninstall ({@code ✕}) button.
     *
     * <p>The row rectangle already carries the scroll offset, so the button
     * strip is placed at the row's current y with a fixed 16px width flush to
     * the panel's right edge. When the click lands on that strip on the given
     * row, an {@link UninstallRequestPacket} is sent for that plugin instance.
     * Locked rows are intercepted (the click is swallowed) but never
     * uninstalled. Missing gun/target/uuid/out-of-range rows are ignored.</p>
     *
     * @param player the local player performing the click
     * @param mx     the mouse x position (screen space)
     * @param my     the mouse y position (screen space)
     */
    private static void handleUninstallButtonClick(Player player, double mx, double my) {
        int row = PanelOverlayRenderer.isOverRow(mx, my);
        if (row < 0) {
            return;
        }
        PanelOverlayRenderer.Layout l = PanelOverlayRenderer.getLayout();
        if (l == null || l.rowRects() == null || row >= l.rowRects().size()) {
            return;
        }
        PanelOverlayRenderer.Rect rr = l.rowRects().get(row);
        if (!PanelGeometry.hitTest(mx, my, l.x() + PanelOverlayRenderer.PANEL_WIDTH - 18, rr.y(), 16, rr.h())) {
            return;
        }

        ItemStack gun = TargetGunManager.getInstance().getTargetGun(player);
        UUID targetUuid = TargetGunManager.getInstance().getTargetUuid();
        if (gun == null || targetUuid == null) {
            return;
        }
        List<PluginInstance> plugins = ModularShootAPI.getInstalledPlugins(gun);
        if (row >= plugins.size()) {
            return;
        }
        PluginInstance instance = plugins.get(row);
        if (ModularShootAPI.isPluginLocked(gun, instance.instanceUuid())) {
            // Locked: swallow the click, never uninstall.
            return;
        }
        PacketDistributor.sendToServer(new UninstallRequestPacket(targetUuid, instance.instanceUuid()));
    }

    /**
     * Resolves the panel install-area's preferred plugin type id.
     *
     * <p>The areas are displayed in the order {@link PanelGeometry#sortAreas}
     * orders the target gun's effective slot categories, so the given panel
     * area index maps to exactly that sorted list. Returns {@code null} when
     * the target gun or its category list is unavailable.</p>
     *
     * @param player    the local player (for the runtime registry view)
     * @param areaIndex the index of the hovered install area
     * @return the preferred plugin type id, or {@code null} when unresolvable
     */
    private static ResourceLocation resolveInstallAreaTypeId(Player player, int areaIndex) {
        ItemStack gun = TargetGunManager.getInstance().getTargetGun(player);
        if (gun == null) {
            return null;
        }
        RegistryAccess access = player.registryAccess();
        Map<ResourceLocation, Integer> slots = ModularShootAPI.getEffectiveSlots(gun, access);
        List<ResourceLocation> ordered = PanelGeometry.sortAreas(slots, access);
        if (areaIndex >= 0 && areaIndex < ordered.size()) {
            return ordered.get(areaIndex);
        }
        return null;
    }

    /**
     * Returns the active container slot under the given point, or {@code null}.
     *
     * <p>Replicates the vanilla {@code AbstractContainerScreen#findSlot}
     * hit-test (the 1px-padded 18&times;18 screen-space box around each
     * active slot) so panel input sees exactly the same hovered slot the
     * screen would. The slot's {@code x}/{@code y} are container-relative, so
     * they are offset by the screen's {@code guiLeft}/{@code guiTop}.</p>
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
}
