package org.yanbwe.modularshootpanel.client;

import javax.annotation.Nullable;

import org.yanbwe.modularshoot.api.GunSoundsView;
import org.yanbwe.modularshoot.api.ModularShootAPI;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side sound helper for the ModularShoot: Panel install/uninstall
 * interaction loop.
 *
 * <p>Plays the data-driven gun slot sound (design 文档 §音效系统) recorded on
 * the target gun definition: read from the gun's {@code sounds} map by slot
 * name (e.g. {@code plugin_install} / {@code plugin_uninstall}), falling back
 * to honest silence when the gun, its gun-data component, its gun definition,
 * or the slot's sound event is missing or unregistered.</p>
 *
 * <p>When the gun definition declares a {@code sound_range} the sound is played
 * with that fixed audible radius via
 * {@link SoundEvent#createFixedRangeEvent(ResourceLocation, float)}; otherwise
 * the {@link SoundEvent}'s own range applies. The sound is emitted from the
 * player entity as the source so it follows the player's movement, matching the
 * framework's install-sound behaviour.</p>
 *
 * <p>All methods are static; the class is not instantiable. This class is
 * <strong>client-only</strong> — it is only referenced from client event/handler
 * code and must never be loaded on a dedicated server.</p>
 */
public final class PanelSound {

    /** The gun-definition {@code sounds} slot holding the plugin-install sound. */
    public static final String INSTALL_SOUND_SLOT = "plugin_install";

    /** The gun-definition {@code sounds} slot holding the plugin-uninstall sound. */
    public static final String UNINSTALL_SOUND_SLOT = "plugin_uninstall";

    /** Private constructor: utility class is not instantiable. */
    private PanelSound() {
    }

    /**
     * Plays the gun's sound for the given slot (e.g. install or uninstall) at
     * the player, if every required piece resolves.
     *
     * <p>Resolution chain (all-or-nothing) through the public API: a non-null,
     * non-empty {@code gun} whose gun id still resolves to a gun definition
     * that declares the requested {@code slot} in its {@code sounds} map, whose
     * sound id is actually registered in {@link BuiltInRegistries#SOUND_EVENT}.
     * Any link missing → the method plays nothing (silent, no error).</p>
     *
     * <p>When the definition also declares {@code sound_range}, the resolved
     * {@link SoundEvent} is replaced by a fixed-range variant so the sound is
     * audible across that radius; otherwise the event's native range (default
     * 16 blocks) stands. The pitch is a random draw in
     * {@code [1.15, 1.85)} made on the client side only.</p>
     *
     * @param player the local (client) player at whose position the sound is
     *               emitted; must not be {@code null}
     * @param gun    the gun whose definition supplies the sound; may be
     *               {@code null} (silently plays nothing)
     * @param slot   the slot name of the sound to play (e.g.
     *               {@link #INSTALL_SOUND_SLOT}); must not be {@code null}
     */
    public static void playGunSlotSound(Player player, @Nullable ItemStack gun, String slot) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        // Resolve the gun definition's sounds view, the slot's sound id, the
        // registered SoundEvent (filtering unregistered ids), and the optional
        // fixed-range override — all in one silent-if-any-absent chain.
        ModularShootAPI.getGunId(gun)
                .flatMap(gunId -> ModularShootAPI.getGunSounds(gunId, player.level().registryAccess()))
                .ifPresent(sounds -> playSlotSound(player, sounds, slot));
    }

    /**
     * Plays one slot of a resolved sounds view at the player, if the slot's
     * sound id is registered.
     *
     * @param player the local (client) player to emit the sound at
     * @param sounds the gun definition's sounds view
     * @param slot   the sound slot name
     */
    private static void playSlotSound(Player player, GunSoundsView sounds, String slot) {
        SoundEvent registered = sounds.get(slot).map(BuiltInRegistries.SOUND_EVENT::get).orElse(null);
        if (registered == null) {
            return;
        }
        SoundEvent sound = sounds.range()
                .map(range -> SoundEvent.createFixedRangeEvent(registered.getLocation(), range))
                .orElse(registered);
        float pitch = 1.5F + 0.35F * (1 - 2 * player.getRandom().nextFloat());
        player.level().playSound(player, player, sound, SoundSource.PLAYERS, 1.0F, pitch);
    }
}
