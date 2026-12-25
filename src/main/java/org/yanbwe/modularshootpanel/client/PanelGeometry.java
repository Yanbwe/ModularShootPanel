package org.yanbwe.modularshootpanel.client;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;

/**
 * Pure geometry and ordering helpers for the ModularShoot plugin panel.
 *
 * <p>This class collects the small, side-effect-free functions used by the
 * panel's data model ({@link PanelData}) and its renderer: rectangular
 * hit-testing, installed-instance counting per plugin category, and category
 * ordering. With the single exception of {@link #sortAreas(Map, RegistryAccess)}
 * — which needs a {@link RegistryAccess} to resolve plugin-type definitions —
 * every method here is a pure function of its arguments and carries zero
 * Minecraft runtime coupling, so they can be unit-tested headlessly.</p>
 *
 * <p>The class is not instantiable; all members are static.</p>
 */
public final class PanelGeometry {

    /** Private constructor: utility class is not instantiable. */
    private PanelGeometry() {
    }

    /**
     * Tests whether a point falls inside an axis-aligned rectangle.
     *
     * <p>Uses the half-open {@code [x, x+w)} / {@code [y, y+h)} convention:
     * the point at the rectangle's left (or top) edge is a hit, while the
     * point at its right (or bottom) edge — {@code mx == x + w} or
     * {@code my == y + h} — is not. This matches the way Minecraft's
     * {@code AbstractContainerScreen}/{@code Screen} slot hit-testing treats
     * boundaries and lets adjacent cells tile without overlap.</p>
     *
     * @param mx the point's x coordinate in the same space as the rectangle
     * @param my the point's y coordinate in the same space as the rectangle
     * @param x  the rectangle's left edge
     * @param y  the rectangle's top edge
     * @param w  the rectangle's width
     * @param h  the rectangle's height
     * @return {@code true} when {@code x &le; mx &lt; x + w} and
     *         {@code y &le; my &lt; y + h}
     */
    public static boolean hitTest(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /**
     * Counts how many installed plugin instances belong to the given plugin
     * category.
     *
     * <p>A plugin is counted against a category when its persisted
     * {@link PluginInstance#installedTypeId()} equals {@code typeId}. This is
     * the same full-count measurement used by the framework's
     * {@code PluginBarTooltipBuilder} and {@code EffectiveSlotService} so the
     * panel's fill numbers stay consistent with the install/overflow rules,
     * and it also counts plugins whose category definition is currently
     * missing (their instances are retained on the gun).</p>
     *
     * @param plugins the installed plugin instances, in install order; must
     *                not be {@code null}
     * @param typeId  the plugin category id to count; must not be
     *                {@code null}
     * @return the number of instances whose {@code installedTypeId} equals
     *         {@code typeId}
     */
    public static int installedCount(List<PluginInstance> plugins, ResourceLocation typeId) {
        int count = 0;
        for (PluginInstance plugin : plugins) {
            if (plugin.installedTypeId().equals(typeId)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Sorts the given slot map's category ids for panel display.
     *
     * <p>Ordering follows the framework's {@code PluginBarTooltipBuilder} so
     * the panel and the gun tooltip agree on category order (设计文档: priority
     * then id):</p>
     * <ol>
     *   <li>Primary key — category {@link PluginTypeDefinition#priority()}
     *       <em>descending</em>; a category whose definition is missing from
     *       the {@code modularshoot:plugin_types} registry sorts as priority
     *       {@code 0}.</li>
     *   <li>Secondary key — {@link ResourceLocation} ascending
     *       (namespace-then-path dictionary order).</li>
     * </ol>
     *
     * @param slots  the gun's effective slot map (category id &rarr;
     *               capacity); must not be {@code null}
     * @param access the runtime registry view used to resolve category
     *               definitions; must not be {@code null}
     * @return an immutable list of every category id in {@code slots}, sorted
     *         as described
     */
    public static List<ResourceLocation> sortAreas(Map<ResourceLocation, Integer> slots, RegistryAccess access) {
        return slots.keySet().stream()
                .sorted(Comparator.comparingInt((ResourceLocation id) -> priorityOf(id, access)).reversed()
                        .thenComparing(ResourceLocation::compareTo))
                .toList();
    }

    /**
     * Resolves a category's sort priority, defaulting a missing definition to
     * {@code 0}.
     *
     * @param typeId the category id to look up; must not be {@code null}
     * @param access the runtime registry view; must not be {@code null}
     * @return the category's {@link PluginTypeDefinition#priority()}, or
     *         {@code 0} when the definition is absent
     */
    private static int priorityOf(ResourceLocation typeId, RegistryAccess access) {
        Optional<PluginTypeDefinition> def = ModularShootAPI.getPluginTypeDefinition(access, typeId);
        return def.map(PluginTypeDefinition::priority).orElse(0);
    }
}
