package org.yanbwe.modularshootpanel.server;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.api.UninstallOutcome;
import org.yanbwe.modularshootpanel.network.InstallRequestPacket;
import org.yanbwe.modularshootpanel.network.InstallResultPacket;
import org.yanbwe.modularshootpanel.network.UninstallRequestPacket;
import org.yanbwe.modularshootpanel.network.UninstallResultPacket;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server-side request processor for ModularShoot: Panel install/uninstall
 * operations.
 *
 * <p>Handles the two client-to-server requests — {@link InstallRequestPacket}
 * and {@link UninstallRequestPacket} — by validating the request against
 * player state and delegating the actual plugin mutation to the
 * {@link ModularShootAPI} facade. Handlers execute on the main server thread
 * (see {@code PanelPayloads}), so they may safely touch world/player state
 * without an explicit {@code enqueueWork} hop.</p>
 *
 * <p>Both handlers share the same shape: a per-player throttle guard, a
 * gun-slot lookup via {@link PanelLogic#locateGunSlot}, a facade call, and a
 * reply ({@link InstallResultPacket} / {@link UninstallResultPacket}) that
 * carries a success flag and a localizable feedback {@link Component}.</p>
 */
public final class PanelRequestProcessor {

    /**
     * Number of ticks that must elapse between two requests from the same
     * player before the next request is allowed; enforced server-side to
     * filter out client or macro bursts.
     */
    private static final int THROTTLE_TICKS = 5;

    /**
     * Per-player tick of the last accepted request. The initial sentinel of
     * {@code -5L} lets the very first request through regardless of the
     * current game time.
     *
     * <p>Entries are pruned lazily: when the map exceeds 64 entries, stale
     * records (over 200 ticks old) are removed on the next accepted request,
     * so abandoned logins do not leak the map indefinitely.</p>
     */
    private static final Map<UUID, Long> LAST_REQUEST_TICK = new HashMap<>();

    private PanelRequestProcessor() {
    }

    /**
     * Handles an incoming {@link InstallRequestPacket}.
     *
     * <p>Pipeline:</p>
     * <ol>
     *   <li>Throttle: reject requests closer than {@value #THROTTLE_TICKS}
     *       ticks to the player's previous one.</li>
     *   <li>Resolve the plugin material (Creative: the client-reported stack;
     *       Survival: the carried stack) and reject empty or non-plugin /
     *       non-single stacks.</li>
     *   <li>Locate the gun slot by instance uuid; reject when absent.</li>
     *   <li>Call {@link ModularShootAPI#installPlugin}, write the returned
     *       gun copy back to the slot, apply the returned consumed plugin
     *       stack to the carried material in Survival, and reply success. On
     *       failure reply with the API's error message.</li>
     * </ol>
     *
     * @param player  the sending server player
     * @param payload the received install request
     * @param ctx     the payload context used to reply
     */
    public static void handleInstall(ServerPlayer player, InstallRequestPacket payload, IPayloadContext ctx) {
        // 1. Throttle.
        long now = player.level().getGameTime();
        long last = LAST_REQUEST_TICK.getOrDefault(player.getUUID(), -5L);
        if (PanelLogic.isThrottled(last, now)) {
            ctx.reply(new InstallResultPacket(false,
                    Component.translatable("modularshootpanel.error.too_fast")));
            return;
        }
        LAST_REQUEST_TICK.put(player.getUUID(), now);
        // Lazy leak guard: once the map grows past a small bound, drop entries
        // whose recorded tick is more than 200 ticks stale.
        if (LAST_REQUEST_TICK.size() > 64) {
            LAST_REQUEST_TICK.entrySet().removeIf(e -> now - e.getValue() > 200);
        }

        RegistryAccess access = player.registryAccess();

        // 2. Resolve and validate the plugin material.
        boolean creative = player.isCreative();
        Optional<ItemStack> material =
                PanelLogic.resolveMaterial(creative, payload.creativePluginStack(), player.containerMenu.getCarried());
        if (material.isEmpty()) {
            ctx.reply(new InstallResultPacket(false,
                    Component.translatable("modularshootpanel.install.error.not_plugin")));
            return;
        }
        ItemStack materialStack = material.get();
        if (!ModularShootAPI.isPlugin(materialStack, access) || materialStack.getCount() != 1) {
            ctx.reply(new InstallResultPacket(false,
                    Component.translatable("modularshootpanel.install.error.not_plugin")));
            return;
        }

        // 3. Locate the gun.
        OptionalInt slot = PanelLogic.locateGunSlot(player.getInventory().items, payload.gunUuid());
        if (slot.isEmpty()) {
            ctx.reply(new InstallResultPacket(false,
                    Component.translatable("modularshootpanel.install.error.gun_not_found")));
            return;
        }
        ItemStack gun = player.getInventory().getItem(slot.getAsInt());

        // 4-7. Install, write back the returned copies, and reply.
        ApiResult<InstallOutcome> result =
                ModularShootAPI.installPlugin(gun, materialStack, player, payload.preferredTypeId().orElse(null));
        if (result.isSuccess()) {
            InstallOutcome outcome = result.value().orElseThrow();
            player.getInventory().setItem(slot.getAsInt(), outcome.installedGun());
            if (!creative) {
                // The API works on copies: apply the consumed carried material here.
                player.containerMenu.setCarried(outcome.consumedPlugin());
            }
            ctx.reply(new InstallResultPacket(true,
                    Component.translatable("modularshootpanel.install.success")));
        } else {
            ctx.reply(new InstallResultPacket(false, result.message()
                    .orElse(Component.translatable("modularshootpanel.install.error.generic"))));
        }
    }

    /**
     * Handles an incoming {@link UninstallRequestPacket}.
     *
     * <p>Pipeline:</p>
     * <ol>
     *   <li>Throttle: same guard as {@link #handleInstall}.</li>
     *   <li>Locate the gun slot by instance uuid; reject when absent.</li>
     *   <li>Call {@link ModularShootAPI#uninstallPlugin} (non-force,
     *       returning items), which mutates the gun stack directly.</li>
     *   <li>Write the (possibly modified) gun back to the slot; on failure map
     *       the {@link ApiErrorCode} to a localizable message.</li>
     * </ol>
     *
     * @param player  the sending server player
     * @param payload the received uninstall request
     * @param ctx     the payload context used to reply
     */
    public static void handleUninstall(ServerPlayer player, UninstallRequestPacket payload, IPayloadContext ctx) {
        // 1. Throttle.
        long now = player.level().getGameTime();
        long last = LAST_REQUEST_TICK.getOrDefault(player.getUUID(), -5L);
        if (PanelLogic.isThrottled(last, now)) {
            ctx.reply(new UninstallResultPacket(false,
                    Component.translatable("modularshootpanel.error.too_fast")));
            return;
        }
        LAST_REQUEST_TICK.put(player.getUUID(), now);
        // Lazy leak guard: once the map grows past a small bound, drop entries
        // whose recorded tick is more than 200 ticks stale.
        if (LAST_REQUEST_TICK.size() > 64) {
            LAST_REQUEST_TICK.entrySet().removeIf(e -> now - e.getValue() > 200);
        }

        // 2. Locate the gun.
        OptionalInt slot = PanelLogic.locateGunSlot(player.getInventory().items, payload.gunUuid());
        if (slot.isEmpty()) {
            ctx.reply(new UninstallResultPacket(false,
                    Component.translatable("modularshootpanel.uninstall.error.not_gun")));
            return;
        }
        ItemStack gun = player.getInventory().getItem(slot.getAsInt());

        // 3-4. Uninstall (mutates the gun stack directly on success).
        ApiResult<UninstallOutcome> result =
                ModularShootAPI.uninstallPlugin(gun, payload.pluginUuid(), player, false, true);
        if (result.isSuccess()) {
            // 5. Non-force + return-items mutates the gun; write it back to
            //    trigger container synchronization.
            player.getInventory().setItem(slot.getAsInt(), gun);
            ctx.reply(new UninstallResultPacket(true,
                    Component.translatable("modularshootpanel.uninstall.success")));
        } else {
            // 6. Map the API error code to a localizable failure message.
            ApiErrorCode code = result.errorCode();
            String key = "modularshootpanel.uninstall.error.not_gun";
            if (code != null) {
                key = switch (code) {
                    case LOCKED -> "modularshootpanel.uninstall.error.locked";
                    case WOULD_OVERFLOW -> "modularshootpanel.uninstall.error.overflow";
                    case INSTANCE_NOT_FOUND -> "modularshootpanel.uninstall.error.not_found";
                    case CANCELLED -> "modularshootpanel.uninstall.error.canceled";
                    default -> "modularshootpanel.uninstall.error.not_gun";
                };
            }
            ctx.reply(new UninstallResultPacket(false, Component.translatable(key)));
        }
    }
}
