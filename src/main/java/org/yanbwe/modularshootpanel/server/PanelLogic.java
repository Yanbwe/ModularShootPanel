package org.yanbwe.modularshootpanel.server;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import org.yanbwe.modularshoot.api.ModularShootAPI;

import net.minecraft.world.item.ItemStack;

/**
 * Pure static helper logic backing the {@link PanelRequestProcessor} server
 * handlers for ModularShoot: Panel install/uninstall requests.
 *
 * <p>This class deliberately holds <em>no instance state</em>: every method is
 * {@code static} and side-effect free (apart from reading item stacks and the
 * argument values). It exists so the small, testable decisions used by the
 * network handlers — slot lookup, throttling, and creative material
 * resolution — can be unit-tested in isolation without a running server.</p>
 *
 * <p>All methods are {@code public static}; the class is not instantiable.</p>
 */
public final class PanelLogic {

    private PanelLogic() {
    }

    /**
     * Locates the inventory slot of the gun whose instance uuid equals
     * {@code gunUuid}.
     *
     * <p>Iterates the given item list and returns the index of the first
     * stack whose {@link org.yanbwe.modularshoot.api.GunDataView GunDataView}
     * instance uuid matches {@code gunUuid}. Stacks that carry no
     * {@code gun_data} component (or are empty) are skipped. Returns an empty
     * {@link OptionalInt} when no slot matches, so callers can react to a
     * missing gun without guessing a sentinel index.</p>
     *
     * @param items   the item list to search, typically
     *                {@code player.getInventory().items}; must not be
     *                {@code null}
     * @param gunUuid the gun instance uuid to look for; must not be
     *                {@code null}
     * @return the index of the matching gun slot, or an empty
     *         {@link OptionalInt} when none matches
     */
    public static OptionalInt locateGunSlot(List<ItemStack> items, UUID gunUuid) {
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = items.get(i);
            Optional<UUID> instanceUuid = ModularShootAPI.getGunData(stack)
                    .map(gunData -> gunData.gunInstanceUuid())
                    .filter(uuid -> uuid.equals(gunUuid));
            if (instanceUuid.isPresent()) {
                return OptionalInt.of(i);
            }
        }
        return OptionalInt.empty();
    }

    /**
     * Decides whether a new request from a player should be throttled.
     *
     * <p>Throttles bursts closer than 5 ticks apart: a request arriving
     * strictly less than 5 ticks after the previous one (per the player's
     * last recorded request tick) is rejected. A lag of exactly 5 ticks is
     * allowed through ({@code currentTick - lastTick < 5} is {@code false}),
     * so a normal 4-tick-per-second interaction cadence is fully permitted.</p>
     *
     * @param lastTick    the game tick of the player's previous request
     * @param currentTick the current game tick
     * @return {@code true} when the request should be throttled (rejected),
     *         {@code false} to allow it
     */
    public static boolean isThrottled(long lastTick, long currentTick) {
        return currentTick - lastTick < 5;
    }

    /**
     * Resolves the plugin material stack to install.
     *
     * <p>In Creative mode the stack reported by the client (a concrete plugin
     * reference chosen from the creative menu) is authoritative and returned
     * as-is. In Survival mode the client-reported stack is ignored entirely —
     * the material is instead taken from the player's carried stack so a
     * hacked client cannot fabricate a plugin for free installs.</p>
     *
     * @param creative  whether the player is in Creative mode
     * @param reported  the plugin stack reported by the client in Creative
     *                  mode (empty otherwise); must not be {@code null}
     * @param carried   the stack currently carried by the player, used as the
     *                  material in Survival mode; must not be {@code null}
     * @return the resolved material stack: the reported stack in Creative
     *         mode (which may be empty when the client sent none), otherwise
     *         the carried stack as a non-{@code null} optional
     */
    public static Optional<ItemStack> resolveMaterial(
            boolean creative, Optional<ItemStack> reported, ItemStack carried) {
        return creative ? reported : Optional.of(carried);
    }
}
