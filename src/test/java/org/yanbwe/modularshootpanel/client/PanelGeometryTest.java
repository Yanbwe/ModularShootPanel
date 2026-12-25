package org.yanbwe.modularshootpanel.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;

import com.mojang.serialization.Lifecycle;

import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/**
 * Unit tests for the pure, headless helpers in {@link PanelGeometry}.
 *
 * <p>{@link #hitTest(double, double, int, int, int, int)} and
 * {@link #installedCount(List, ResourceLocation)} carry no Minecraft runtime
 * coupling and need no bootstrap. {@link #sortAreas(Map, RegistryAccess)}
 * resolves plugin-type definitions through a {@link RegistryAccess}, so the
 * tests build a minimal registry view containing a
 * {@code modularshoot:plugin_types} registry, following the same probe-verified
 * bootstrap recipe used by the framework's {@code PluginInstallServiceTest}
 * (FML shim, {@code SharedConstants}, vanilla {@code Bootstrap.bootStrap()},
 * then {@code GameData.unfreezeData()}). No {@code Level}/{@code Player} is
 * built here — only the datapack registry is stubbed, so the FluidType /
 * NeoForge-attribute scaffolding of the framework test is not needed.</p>
 */
class PanelGeometryTest {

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

    // ---- hitTest ---------------------------------------------------------

    /** A point strictly inside the rectangle is a hit. */
    @Test
    void hitTest_insideIsHit() {
        assertTrue(PanelGeometry.hitTest(15.0, 15.0, 10, 10, 20, 20));
    }

    /** The left edge (mx == x) is a hit (half-open interval). */
    @Test
    void hitTest_leftEdgeIsHit() {
        assertTrue(PanelGeometry.hitTest(10.0, 25.0, 10, 10, 20, 20));
    }

    /** The top edge (my == y) is a hit. */
    @Test
    void hitTest_topEdgeIsHit() {
        assertTrue(PanelGeometry.hitTest(25.0, 10.0, 10, 10, 20, 20));
    }

    /** The right edge (mx == x + w) is NOT a hit (half-open interval). */
    @Test
    void hitTest_rightEdgeIsNotHit() {
        assertFalse(PanelGeometry.hitTest(30.0, 15.0, 10, 10, 20, 20));
    }

    /** The bottom edge (my == y + h) is NOT a hit. */
    @Test
    void hitTest_bottomEdgeIsNotHit() {
        assertFalse(PanelGeometry.hitTest(15.0, 30.0, 10, 10, 20, 20));
    }

    /** A point outside the rectangle on every side is not a hit. */
    @Test
    void hitTest_outsideIsNotHit() {
        assertFalse(PanelGeometry.hitTest(-1.0, 5.0, 10, 10, 20, 20));
        assertFalse(PanelGeometry.hitTest(100.0, 50.0, 10, 10, 20, 20));
        assertFalse(PanelGeometry.hitTest(50.0, -5.0, 10, 10, 20, 20));
        assertFalse(PanelGeometry.hitTest(5.0, 100.0, 10, 10, 20, 20));
    }

    // ---- installedCount --------------------------------------------------

    /** An empty installed list counts to zero. */
    @Test
    void installedCount_emptyListIsZero() {
        ResourceLocation type = ResourceLocation.parse("modularshoot:barrel");
        assertEquals(0, PanelGeometry.installedCount(List.of(), type));
    }

    /** Only instances whose installedTypeId matches are counted. */
    @Test
    void installedCount_countsOnlyMatchingType() {
        ResourceLocation barrel = ResourceLocation.parse("modularshoot:barrel");
        ResourceLocation combat = ResourceLocation.parse("modularshoot:combat");
        ResourceLocation accessory = ResourceLocation.parse("modularshoot:accessory");
        List<PluginInstance> plugins = List.of(
                instance("modularshoot:rapid", barrel),
                instance("modularshoot:pierce", combat),
                instance("modularshoot:grip", barrel),
                instance("modularshoot:scope", combat),
                instance("modularshoot:floof", accessory));
        assertEquals(2, PanelGeometry.installedCount(plugins, barrel));
        assertEquals(2, PanelGeometry.installedCount(plugins, combat));
        assertEquals(1, PanelGeometry.installedCount(plugins, accessory));
    }

    /** A category with no matching instance counts to zero. */
    @Test
    void installedCount_noMatchIsZero() {
        ResourceLocation barrel = ResourceLocation.parse("modularshoot:barrel");
        ResourceLocation combat = ResourceLocation.parse("modularshoot:combat");
        List<PluginInstance> plugins = List.of(
                instance("modularshoot:grip", barrel));
        assertEquals(0, PanelGeometry.installedCount(plugins, combat));
    }

    /** Plugins of a missing-type category still count by installedTypeId. */
    @Test
    void installedCount_missingCategoryStillCounts() {
        ResourceLocation vanished = ResourceLocation.parse("modularshoot:vanished");
        List<PluginInstance> plugins = List.of(
                instance("modularshoot:a", vanished),
                instance("modularshoot:b", vanished));
        assertEquals(2, PanelGeometry.installedCount(plugins, vanished));
    }

    // ---- sortAreas -------------------------------------------------------

    /** Categories sort by priority descending. */
    @Test
    void sortAreas_priorityDescending() {
        ResourceLocation combat = ResourceLocation.parse("modularshoot:combat");
        ResourceLocation barrel = ResourceLocation.parse("modularshoot:barrel");
        ResourceLocation accessory = ResourceLocation.parse("modularshoot:accessory");
        RegistryAccess access = accessWith(
                entry(combat, 10),
                entry(barrel, 5),
                entry(accessory, 0));
        Map<ResourceLocation, Integer> slots = new LinkedHashMap<>();
        slots.put(barrel, 1);
        slots.put(accessory, 2);
        slots.put(combat, 3);

        List<ResourceLocation> sorted = PanelGeometry.sortAreas(slots, access);
        assertEquals(List.of(combat, barrel, accessory), sorted);
    }

    /** Equal priorities sort by id ascending (path dictionary order). */
    @Test
    void sortAreas_samePriorityIdAscending() {
        ResourceLocation combat = ResourceLocation.parse("modularshoot:combat");
        ResourceLocation barrel = ResourceLocation.parse("modularshoot:barrel");
        ResourceLocation accessory = ResourceLocation.parse("modularshoot:accessory");
        RegistryAccess access = accessWith(
                entry(combat, 5),
                entry(barrel, 5),
                entry(accessory, 5));
        Map<ResourceLocation, Integer> slots = new LinkedHashMap<>();
        slots.put(combat, 1);
        slots.put(accessory, 2);
        slots.put(barrel, 3);

        List<ResourceLocation> sorted = PanelGeometry.sortAreas(slots, access);
        // id ascending: accessory < barrel < combat (by path).
        assertEquals(List.of(accessory, barrel, combat), sorted);
    }

    /** A category whose definition is missing sorts as priority 0. */
    @Test
    void sortAreas_missingDefinitionSortsAsZero() {
        ResourceLocation combat = ResourceLocation.parse("modularshoot:combat");
        ResourceLocation missing = ResourceLocation.parse("modularshoot:missing");
        ResourceLocation barrel = ResourceLocation.parse("modularshoot:barrel");
        // combat priority 5; missing is NOT registered; barrel priority 0.
        RegistryAccess access = accessWith(
                entry(combat, 5),
                entry(barrel, 0));
        Map<ResourceLocation, Integer> slots = new LinkedHashMap<>();
        slots.put(missing, 1);
        slots.put(barrel, 2);
        slots.put(combat, 3);

        List<ResourceLocation> sorted = PanelGeometry.sortAreas(slots, access);
        // combat (5) first; then priority-0 group {barrel, missing} by id:
        // "modularshoot:barrel" < "modularshoot:missing".
        assertEquals(List.of(combat, barrel, missing), sorted);
    }

    /** An empty slot map sorts to an empty list. */
    @Test
    void sortAreas_emptyMapIsEmpty() {
        RegistryAccess access = accessWith(entry(
                ResourceLocation.parse("modularshoot:barrel"), 0));
        assertTrue(PanelGeometry.sortAreas(Map.of(), access).isEmpty());
    }

    // ---- helpers ---------------------------------------------------------

    /** A {@code (category id, definition)} pair for registry setup. */
    private record TypeEntry(ResourceLocation id, PluginTypeDefinition def) {
    }

    /**
     * Builds a {@link TypeEntry} for a category with the given priority and
     * no tags, name or color.
     *
     * @param id       the category id (the registry key)
     * @param priority the category's display priority
     * @return a pair binding {@code id} to its definition
     */
    private static TypeEntry entry(ResourceLocation id, int priority) {
        return new TypeEntry(id, new PluginTypeDefinition(List.of(), priority,
                Optional.empty(), Optional.empty()));
    }

    /**
     * Builds a {@link RegistryAccess} whose only dynamic registry is a
     * {@code modularshoot:plugin_types} registry holding the given entries,
     * aggregated over the bootstrapped vanilla registries.
     *
     * @param entries the category id / definition pairs to register
     * @return a fresh immutable {@link RegistryAccess}
     */
    private static RegistryAccess accessWith(TypeEntry... entries) {
        // The plugin-type registry key is part of the public data contract
        // (modularshoot:plugin_types); only the key is needed to stub it here.
        ResourceKey<Registry<PluginTypeDefinition>> key = ResourceKey.createRegistryKey(
                ResourceLocation.fromNamespaceAndPath("modularshoot", "plugin_types"));
        MappedRegistry<PluginTypeDefinition> types = new MappedRegistry<>(
                key, Lifecycle.stable());
        for (TypeEntry e : entries) {
            Registry.register(types, e.id(), e.def());
        }
        return new RegistryAccess.ImmutableRegistryAccess(
                List.of(types));
    }

    /**
     * Builds a {@link PluginInstance} for the given plugin id / category.
     *
     * @param pluginId the plugin definition id
     * @param typeId   the installed category id
     * @return a new instance with {@code locked = false}
     */
    private static PluginInstance instance(String pluginId, ResourceLocation typeId) {
        return PluginInstance.create(
                ResourceLocation.parse(pluginId), UUID.randomUUID(), typeId);
    }
}
