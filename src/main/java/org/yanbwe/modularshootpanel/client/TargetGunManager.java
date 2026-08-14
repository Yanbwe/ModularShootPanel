package org.yanbwe.modularshootpanel.client;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import javax.annotation.Nullable;

import org.yanbwe.modularshoot.ModularShootAPI;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshootpanel.server.PanelLogic;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side singleton that tracks <em>which gun instance the shoot panel is
 * targeting</em> — the "target gun" state machine.
 *
 * <p>This class is the single source of truth for the panel's target on the
 * client. It implements the design semantics (设计系统二):</p>
 *
 * <ul>
 *   <li><strong>Default target — main hand:</strong> when no target is set and
 *       the player's main hand holds a ModularShoot gun, that gun becomes the
 *       panel target (see {@link #tick(Player)} step 2).</li>
 *   <li><strong>Explicit selection:</strong> {@link #trySelectTarget(ItemStack, RegistryAccess)}
 *       lets later tasks (Shift + middle-click on a gun slot) point the panel
 *       at an arbitrary gun in the inventory.</li>
 *   <li><strong>Invalidation fallback:</strong> every tick re-validates that the
 *       target gun instance is still in the player's own inventory (hotbar or
 *       main hand included, via {@link PanelLogic#locateGunSlot}) and that its
 *       instance uuid matches. When it has gone, the target falls back to the
 *       main hand; if the main hand no longer holds a gun the target becomes
 *       {@code null} (empty panel).</li>
 *   <li><strong>UUID identity:</strong> a gun's identity is its
 *       {@code gunInstanceUuid}, never its slot index — this prevents mis-identifying
 *       a gun after an inventory slot shuffle.</li>
 *   <li><strong>Dirty-driven panel refresh:</strong> whenever the target gun's
 *       {@code GUN_DATA} component changes (e.g. after an install/uninstall the
 *       server writes the updated data back to the client) or the target itself
 *       changes, the {@link #dirty} flag is set. Later tasks poll
 *       {@link #consumeDirty()} to refresh the panel UI.</li>
 * </ul>
 *
 * <p>This class holds <em>client-side instance state only</em> — it never talks
 * to the server. It is a singleton because the panel target is a screen-wide
 * (not per-render) concern shared by the panel screen, the invalidation tick and
 * the request handlers.</p>
 *
 * <p>Not thread-safe; all access happens on the client (render/input) thread.</p>
 */
public final class TargetGunManager {

    /** The single global instance of the target-gun state machine. */
    private static final TargetGunManager INSTANCE = new TargetGunManager();

    /**
     * The instance uuid of the current target gun, or {@code null} when the
     * panel has no target.
     */
    @Nullable
    private UUID targetUuid;

    /**
     * A defensive copy of the most recently observed valid target gun stack.
     *
     * <p>Stores {@code stack.copy()} semantics — a full deep copy including
     * components — so later {@link #tick(Player)} calls can detect whether the
     * live stack's {@code GUN_DATA} component changed by comparing
     * {@code Objects.equals(stack.get(GUN_DATA), cached.get(GUN_DATA))}.</p>
     */
    @Nullable
    private ItemStack cachedGun;

    /**
     * Whether the panel data is stale and needs a refresh. Set whenever the
     * target or its data changes; cleared by {@link #consumeDirty()}.
     */
    private boolean dirty;

    /** Private constructor: use {@link #getInstance()}. */
    private TargetGunManager() {
    }

    /**
     * Returns the single global {@link TargetGunManager} instance.
     *
     * @return the client-side target-gun state machine singleton
     */
    public static TargetGunManager getInstance() {
        return INSTANCE;
    }

    /**
     * Advances the target-gun state machine for the given player.
     *
     * <p>Designed to be invoked from {@code ClientTickEvent} (or when the
     * inventory/panel opens) by a later task. It performs:</p>
     *
     * <ol>
     *   <li><strong>Existing target re-validation:</strong> if a target is set,
     *       look up its gun slot via {@link PanelLogic#locateGunSlot}. Found —
     *       capture the current stack and mark dirty if its {@code GUN_DATA}
     *       differs from the cached copy. Not found (target invalidated) — fall
     *       back to the main hand if it still holds a gun, otherwise clear the
     *       target entirely ({@code targetUuid = null}).</li>
     *   <li><strong>Default main-hand target:</strong> when there is still no
     *       target (or on first call) and the main hand holds a gun, adopt it
     *       as the default target.</li>
     * </ol>
     *
     * <p>Identity is by {@code gunInstanceUuid}, so a target gun moved between
     * slots is still found in the next tick.</p>
     *
     * @param player the local (client) player; must not be {@code null}
     */
    public void tick(Player player) {
        if (this.targetUuid != null) {
            OptionalInt slot = PanelLogic.locateGunSlot(player.getInventory().items, this.targetUuid);
            if (slot.isPresent()) {
                ItemStack live = player.getInventory().getItem(slot.getAsInt());
                if (this.cachedGun == null || !sameGunData(this.cachedGun, live)) {
                    this.cachedGun = live.copy();
                    this.dirty = true;
                }
            } else {
                // Target gun no longer in the player's inventory: fall back to main hand.
                ItemStack mainHand = player.getMainHandItem();
                Optional<GunData> gunData = ModularShootAPI.getGunData(mainHand);
                if (gunData.isPresent()) {
                    this.targetUuid = gunData.get().gunInstanceUuid();
                    this.cachedGun = mainHand.copy();
                } else {
                    this.targetUuid = null;
                    this.cachedGun = null;
                }
                this.dirty = true;
            }
        }

        // Default target rule: main-hand gun when no target is currently set.
        if (this.targetUuid == null && ModularShootAPI.isGun(player.getMainHandItem(), player.registryAccess())) {
            ItemStack mainHand = player.getMainHandItem();
            Optional<GunData> gunData = ModularShootAPI.getGunData(mainHand);
            if (gunData.isPresent()) {
                this.targetUuid = gunData.get().gunInstanceUuid();
                this.cachedGun = mainHand.copy();
                this.dirty = true;
            }
        }
    }

    /**
     * Attempts to set the explicit panel target to the given gun stack.
     *
     * <p>This is the programmatic hook later tasks (Shift + middle-click on a
     * gun slot) call to point the panel at a specific gun. A {@code null} or
     * non-gun stack is rejected and leaves the current target untouched.</p>
     *
     * @param stack  the gun stack to select as target; may be {@code null}
     *               (rejected)
     * @param access the registry access to classify the stack (typically the
     *               player's {@code registryAccess()}); must not be
     *               {@code null}
     * @return {@code true} when the target was (re)set to {@code stack},
     *         {@code false} when {@code stack} was {@code null}/not a gun
     */
    public boolean trySelectTarget(@Nullable ItemStack stack, RegistryAccess access) {
        if (stack == null || !ModularShootAPI.isGun(stack, access)) {
            return false;
        }
        Optional<GunData> gunData = ModularShootAPI.getGunData(stack);
        if (gunData.isEmpty()) {
            return false;
        }
        this.targetUuid = gunData.get().gunInstanceUuid();
        this.cachedGun = stack.copy();
        this.dirty = true;
        return true;
    }

    /**
     * Returns the instance uuid of the current target gun.
     *
     * @return the target gun instance uuid, or {@code null} when there is none
     */
    @Nullable
    public UUID getTargetUuid() {
        return this.targetUuid;
    }

    /**
     * Returns the current in-inventory stack of the target gun, resolved live.
     *
     * <p>Searches the player's inventory by instance uuid
     * ({@link PanelLogic#locateGunSlot}) and returns the stack at the found
     * slot. Returns {@code null} when there is no target or the target gun is
     * no longer in the inventory.</p>
     *
     * @param player the local (client) player; must not be {@code null}
     * @return the current target gun stack, or {@code null} when unavailable
     */
    @Nullable
    public ItemStack getTargetGun(Player player) {
        if (this.targetUuid == null) {
            return null;
        }
        OptionalInt slot = PanelLogic.locateGunSlot(player.getInventory().items, this.targetUuid);
        if (slot.isEmpty()) {
            return null;
        }
        return player.getInventory().getItem(slot.getAsInt());
    }

    /**
     * Reads and clears the dirty flag.
     *
     * <p>Returns whether the panel data changed since the last
     * {@code consumeDirty()} call, and resets the flag to {@code false} so the
     * next call only reports fresh changes. Polled by later tasks (e.g. each
     * render frame) to decide whether to refresh the panel UI.</p>
     *
     * @return {@code true} if the target or its data changed and a refresh is
     *         needed
     */
    public boolean consumeDirty() {
        boolean wasDirty = this.dirty;
        this.dirty = false;
        return wasDirty;
    }

    /**
     * Marks the panel data as dirty.
     *
     * <p>Called by later tasks (e.g. after a successful install/uninstall
     * result is applied) to force the panel UI to refresh even though the
     * {@code GUN_DATA} comparison in {@link #tick(Player)} may not have
     * detected a change yet.</p>
     */
    public void markDirty() {
        this.dirty = true;
    }

    /**
     * Compares the {@code GUN_DATA} component of two stacks for equality.
     *
     * @param a the first stack (cached copy); must not be {@code null}
     * @param b the second stack (live); must not be {@code null}
     * @return {@code true} when both carry the same {@code GUN_DATA} component
     */
    private static boolean sameGunData(ItemStack a, ItemStack b) {
        return Objects.equals(
                a.get(ModularShootDataComponents.GUN_DATA),
                b.get(ModularShootDataComponents.GUN_DATA));
    }
}
