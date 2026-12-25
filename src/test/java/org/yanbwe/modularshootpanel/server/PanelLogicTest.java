package org.yanbwe.modularshootpanel.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ApiRuntime;
import org.yanbwe.modularshoot.api.GunDataView;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Unit tests for the static helpers in {@link PanelLogic}.
 *
 * <p>The helpers build real {@link ItemStack}s, so the static initializer
 * bootstraps the vanilla registries (FML shim, {@code SharedConstants},
 * {@code Bootstrap.bootStrap()}, {@code GameData.unfreezeData()}). The
 * framework's gun data is reached only through the public API: each test
 * installs a stub {@link ApiRuntime} that answers {@code getGunData} from a
 * test-local item-to-uuid map, and restores the previous runtime afterwards.</p>
 */
class PanelLogicTest {

    /** Gun instance uuid per test item, read by the stub API runtime. */
    private static final Map<Item, UUID> GUN_UUIDS = new HashMap<>();

    /** The runtime installed before the current test, restored afterwards. */
    private ApiRuntime previousRuntime;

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
    }

    @BeforeEach
    void installStubRuntime() throws Exception {
        Field runtimeField = ModularShootAPI.class.getDeclaredField("runtime");
        runtimeField.setAccessible(true);
        this.previousRuntime = (ApiRuntime) runtimeField.get(null);
        GUN_UUIDS.clear();
        ModularShootAPI.installRuntime(gunDataStub());
    }

    @AfterEach
    void restoreRuntime() throws Exception {
        Field runtimeField = ModularShootAPI.class.getDeclaredField("runtime");
        runtimeField.setAccessible(true);
        runtimeField.set(null, this.previousRuntime);
        GUN_UUIDS.clear();
    }

    /**
     * Builds a minimal {@link ApiRuntime} whose only meaningful call is
     * {@code getGunData(ItemStack)}: a non-empty stack whose item is registered
     * in {@link #GUN_UUIDS} reports that gun instance uuid; everything else has
     * no gun data. Any other API call fails the test loudly.
     */
    private static ApiRuntime gunDataStub() {
        return (ApiRuntime) Proxy.newProxyInstance(
                ApiRuntime.class.getClassLoader(),
                new Class<?>[] {ApiRuntime.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getGunData": {
                            if (args != null && args.length == 1 && args[0] instanceof ItemStack stack
                                    && !stack.isEmpty()) {
                                UUID uuid = GUN_UUIDS.get(stack.getItem());
                                if (uuid != null) {
                                    return Optional.of(new StubGunData(uuid));
                                }
                            }
                            return Optional.empty();
                        }
                        case "toString":
                            return "PanelLogicTest-stub";
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        default:
                            throw new UnsupportedOperationException(
                                    "Unexpected API call in PanelLogicTest: " + method.getName());
                    }
                });
    }

    /** Read-only gun data view carrying only an instance uuid. */
    private record StubGunData(UUID gunInstanceUuid) implements GunDataView {

        @Override
        public ResourceLocation gunId() {
            return ResourceLocation.fromNamespaceAndPath("modularshoot", "test_gun");
        }

        @Override
        public List<PluginInstance> installedPlugins() {
            return List.of();
        }

        @Override
        public int modifierVersion() {
            return 0;
        }

        @Override
        public CompoundTag state() {
            return new CompoundTag();
        }

        @Override
        public long revision() {
            return 1L;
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

    /** An inventory full of empty stacks has no gun slot. */
    @Test
    void locateGunSlot_allEmptyStacksReturnsEmpty() {
        ItemStack empty = ItemStack.EMPTY;
        assertEquals(OptionalInt.empty(),
                PanelLogic.locateGunSlot(List.of(empty, empty, empty), UUID.randomUUID()));
    }

    /** A gun stack carrying a matching instance uuid is located at its index. */
    @Test
    void locateGunSlot_matchingGunIsFoundAtItsIndex() {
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
        List<ItemStack> items = List.of(gunWithUuid(UUID.randomUUID()));
        assertEquals(OptionalInt.empty(), PanelLogic.locateGunSlot(items, UUID.randomUUID()));
    }

    /** Builds a stack whose item is reported as carrying gun data for the given instance uuid. */
    private static ItemStack gunWithUuid(UUID gunUuid) {
        Item item = newUniqueItem("gun");
        GUN_UUIDS.put(item, gunUuid);
        return new ItemStack(item);
    }
}
