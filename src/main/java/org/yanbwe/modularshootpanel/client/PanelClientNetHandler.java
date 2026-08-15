package org.yanbwe.modularshootpanel.client;

import org.yanbwe.modularshootpanel.network.InstallResultPacket;
import org.yanbwe.modularshootpanel.network.UninstallResultPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-side handler for ModularShoot: Panel install/uninstall result
 * packets.
 *
 * <p>Every method runs on the main client thread (dispatched via
 * {@link IPayloadContext#enqueueWork(Runnable)} in {@code PanelPayloads}).
 * On a successful install/uninstall it refreshes the panel state via
 * {@link TargetGunManager#markDirty()}, plays the gun's data-driven slot
 * sound, and shows the server's localized feedback in the action bar. On a
 * failed <em>install</em> it returns the carried plugin to the inventory slot
 * it was picked up from (see {@link #lastPickupSlotIndex} / {@link #setLastPickupSlot(int)}),
 * because the server rejects the request without consuming the material and
 * the vanilla click was already suppressed by the panel's mouse handler.</p>
 *
 * <p><strong>Client-only class.</strong> Referenced exclusively from
 * {@code PanelPayloads} (registered on both sides but only ever invoked for
 * client-side payload direction) and from client event code; the Minecraft
 * reference is only ever resolved on the client thread.</p>
 */
public final class PanelClientNetHandler {

    /**
     * The container slot index the player most recently left-clicked (picked
     * up) in the inventory screen. Used to return a plugin to its original
     * slot when a panel install fails. {@code -1} means "no pickup recorded".
     * Written by {@link PanelClientEvents} before the click is processed and
     * cleared once a failure put-back has been attempted.
     */
    private static volatile int lastPickupSlotIndex = -1;

    /** Private constructor: utility class is not instantiable. */
    private PanelClientNetHandler() {
    }

    /**
     * Records the container slot index the player last left-clicked in the
     * inventory screen, so a failed install can return the carried plugin to
     * that slot.
     *
     * @param index the container slot index just picked up / clicked, or
     *              {@code -1} to clear any recorded pickup
     */
    public static void setLastPickupSlot(int index) {
        lastPickupSlotIndex = index;
    }

    /**
     * Handles an install result packet on the client.
     *
     * <p>On success the carried plugin is dropped (the server already consumed
     * the material), the panel is marked dirty so the next render shows the
     * newly installed row, the gun's {@code plugin_install} sound plays, and
     * the server's success message is shown in the action bar.</p>
     *
     * <p>On failure the carried plugin is returned to the slot it was picked
     * up from via {@link net.minecraft.client.multiplayer.MultiPlayerGameMode#handleInventoryMouseClick},
     * replaying the pick-up as a pure inventory operation (the panel install
     * click itself was already suppressed by {@link PanelClientEvents}), and
     * the server's rejection reason is shown.</p>
     *
     * @param payload the received install result
     * @param ctx     the payload context
     */
    public static void handleInstallResult(InstallResultPacket payload, IPayloadContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            return;
        }

        if (payload.success()) {
            // The server consumed the carried plugin material (and cleared the
            // carried stack server-side); drop the local carried ghost as well.
            player.containerMenu.setCarried(ItemStack.EMPTY);
            TargetGunManager.getInstance().markDirty();
            PanelSound.playGunSlotSound(player,
                    TargetGunManager.getInstance().getTargetGun(player), PanelSound.INSTALL_SOUND_SLOT);
        } else {
            // Failure: the server did not consume the material, so put it back
            // where it was picked up from.
            int index = lastPickupSlotIndex;
            if (index >= 0 && !player.containerMenu.getCarried().isEmpty() && mc.gameMode != null) {
                mc.gameMode.handleInventoryMouseClick(
                        player.containerMenu.containerId, index, 0, ClickType.PICKUP, player);
            }
            lastPickupSlotIndex = -1;
        }
        player.displayClientMessage(payload.message(), true);
    }

    /**
     * Handles an uninstall result packet on the client.
     *
     * <p>On success the panel is marked dirty so the removed row disappears on
     * the next render, the gun's {@code plugin_uninstall} sound plays, and the
     * server's success message is shown. On failure (e.g. locked plugin) only
     * the server's rejection reason is shown — the uninstall click never moves
     * any item so nothing needs to be put back.</p>
     *
     * @param payload the received uninstall result
     * @param ctx     the payload context
     */
    public static void handleUninstallResult(UninstallResultPacket payload, IPayloadContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            return;
        }

        if (payload.success()) {
            TargetGunManager.getInstance().markDirty();
            PanelSound.playGunSlotSound(player,
                    TargetGunManager.getInstance().getTargetGun(player), PanelSound.UNINSTALL_SOUND_SLOT);
        }
        player.displayClientMessage(payload.message(), true);
    }
}
