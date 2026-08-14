package org.yanbwe.modularshootpanel.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * Unit tests for the pure static helpers in {@link PanelLogic}.
 *
 * <p>{@link PanelLogic} is side-effect free, so its helpers can be tested
 * headlessly once the vanilla registries plus the framework's {@code gun_data}
 * component holder are bootstrapped. That bootstrap is set up in the static
 * initializer below, following the same probe-verified recipe used by the
 * framework's own {@code PluginInstallServiceTest} (FML shim, {@code
 * SharedConstants}, vanilla {@code Bootstrap.bootStrap()}, {@code
 * GameData.unfreezeData()}, then a reflective {@code DeferredHolder} binding
 * for {@code GUN_DATA}). Unlike that test, this one never builds a
 * {@code Level}/{@code Player}, so the FluidType registry and NeoForge
 * attribute registrations it also performs are not needed here.</p>
 *
 * <p>{@code isThrottled} is a pure arithmetic check and needs no bootstrap at
 * all; the other helpers build real {@link ItemStack}s, which requires the
 * bootstrap to be in place.</p>
 */
class PanelLogicTest {

    /**
     * Whether the {@link ModularShootDataComponents#GUN_DATA} DeferredHolder
     * could be reflectively bound to a direct {@link Holder} in this JVM.
     * When {@code false}, the stack-based {@code locateGunSlot} cases are
     * skipped.
     */
    private static final boolean GUN_DATA_BOUND;

    static {
        // FML shim: FeatureFlags.<clinit> -> FeatureFlagLoader needs a
        // non-null LoadingModList; of() installs an empty instance.
        net.neoforged.fml.loading.LoadingModList.of(
                List.of(), List.of(), List.of(), List.of(), Map.of());
        // DataFixers.<clinit> requires a current game version.
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        // Full vanilla registry bootstrap (also freezes vanilla registries via
        // the NeoForge vanillaSnapshot patch).
        net.minecraft.server.Bootstrap.bootStrap();
        // Reopen the registries for test-side registration.
        net.neoforged.neoforge.registries.GameData.unfreezeData();
        GUN_DATA_BOUND = bindComponentHolders();
    }

    /**
     * Binds the {@code GUN_DATA} DeferredHolder to a direct {@link Holder}
     * wrapping a freshly built {@link DataComponentType}, mirroring the
     * framework test's probe verdict 4. Failure is tolerated and reported as
     * {@code false} so dependent tests can be skipped instead of crashing.
     *
     * @return {@code true} when the holder is bound and usable in JUnit
     */
    private static boolean bindComponentHolders() {
        try {
            Field holderField = DeferredHolder.class.getDeclaredField("holder");
            holderField.setAccessible(true);
            DataComponentType<GunData> gunType = new DataComponentType.Builder<GunData>()
                    .persistent(GunData.CODEC)
                    .build();
            holderField.set(ModularShootDataComponents.GUN_DATA, Holder.direct(gunType));
            return true;
        } catch (Exception e) {
            System.err.println("[PanelLogicTest] GUN_DATA holder bind failed: " + e);
            return false;
        }
    }

    /** Registers a unique item id and returns the registered item. */
    private static Item newUniqueItem(String discriminator) {
        ResourceLocation id = ResourceLocation.parse(
                "minecraft:panel_test_" + discriminator + "_" + UUID.randomUUID());
        Item item = new Item(new Item.Properties());
        Registry.register(BuiltInRegistries.ITEM, id, item);
        return item;
    }

    // ---- isThrottled ------------------------------------------------------

    /** A lag of exactly 5 ticks is allowed through. */
    @Test
    void isThrottled_equalToIntervalIsAllowed() {
        assertFalse(PanelLogic.isThrottled(100, 105));
    }

    /** A lag of 4 ticks is still within the throttle window. */
    @Test
    void isThrottled_withinWindowIsThrottled() {
        assertTrue(PanelLogic.isThrottled(100, 104));
    }

    /** A lag of 10 ticks is well past the throttle window. */
    @Test
    void isThrottled_farApartIsAllowed() {
        assertFalse(PanelLogic.isThrottled(100, 110));
    }

    // ---- resolveMaterial --------------------------------------------------

    /** In Creative mode the reported stack is returned unchanged. */
    @Test
    void resolveMaterial_creativeUsesReported() {
        ItemStack reported = new ItemStack(newUniqueItem("a"));
        assertSame(reported, PanelLogic.resolveMaterial(true, Optional.of(reported), ItemStack.EMPTY).orElse(null));
    }

    /** In Creative mode an empty reported stack stays empty. */
    @Test
    void resolveMaterial_creativeEmptyReportedStaysEmpty() {
        assertTrue(PanelLogic.resolveMaterial(true, Optional.empty(), ItemStack.EMPTY).isEmpty());
    }

    /**
     * In Survival mode the carried stack wins and the client-reported stack is
     * ignored: the result is an {@code Optional} carrying the carried stack
     * (asserted by reference identity against a distinct reported stack).
     */
    @Test
    void resolveMaterial_survivalUsesCarriedIgnoringReported() {
        ItemStack carried = new ItemStack(newUniqueItem("b"));
        ItemStack reported = new ItemStack(newUniqueItem("a"));
        Optional<ItemStack> result = PanelLogic.resolveMaterial(false, Optional.of(reported), carried);
        assertTrue(result.isPresent());
        assertSame(carried, result.get());
    }

    // ---- locateGunSlot ----------------------------------------------------

    /** An empty inventory has no gun slot. */
    @Test
    void locateGunSlot_emptyListReturnsEmpty() {
        assertEquals(OptionalInt.empty(), PanelLogic.locateGunSlot(List.of(), UUID.randomUUID()));
    }

    /**
     * An inventory full of empty stacks has no gun slot. Exercises {@code
     * getGunData} on an empty stack, which needs the {@code GUN_DATA} holder
     * bound.
     */
    @Test
    void locateGunSlot_allEmptyStacksReturnsEmpty() {
        assumeTrue(GUN_DATA_BOUND, "GUN_DATA DeferredHolder not bound headless; skipping");
        ItemStack empty = ItemStack.EMPTY;
        assertEquals(OptionalInt.empty(),
                PanelLogic.locateGunSlot(List.of(empty, empty, empty), UUID.randomUUID()));
    }

    /**
     * A gun stack carrying a matching instance uuid is located at its index.
     */
    @Test
    void locateGunSlot_matchingGunIsFoundAtItsIndex() {
        assumeTrue(GUN_DATA_BOUND, "GUN_DATA DeferredHolder not bound headless; skipping");
        UUID gunUuid = UUID.randomUUID();
        List<ItemStack> items = List.of(
                new ItemStack(newUniqueItem("other")),
                gunWithUuid(gunUuid),
                new ItemStack(newUniqueItem("more")));
        assertEquals(OptionalInt.of(1), PanelLogic.locateGunSlot(items, gunUuid));
    }

    /** A non-matching uuid is not found. */
    @Test
    void locateGunSlot_wrongUuidReturnsEmpty() {
        assumeTrue(GUN_DATA_BOUND, "GUN_DATA DeferredHolder not bound headless; skipping");
        List<ItemStack> items = List.of(gunWithUuid(UUID.randomUUID()));
        assertEquals(OptionalInt.empty(), PanelLogic.locateGunSlot(items, UUID.randomUUID()));
    }

    /** Builds a stack carrying {@code gun_data} for the given instance uuid. */
    private static ItemStack gunWithUuid(UUID gunUuid) {
        ItemStack stack = new ItemStack(newUniqueItem("gun"));
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                GunData.create(ResourceLocation.parse("modularshoot:test_gun"), gunUuid));
        return stack;
    }
}
