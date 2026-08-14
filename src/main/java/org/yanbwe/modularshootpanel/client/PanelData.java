package org.yanbwe.modularshootpanel.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import org.yanbwe.modularshoot.ModularShootAPI;
import org.yanbwe.modularshoot.client.tooltip.TooltipUtils;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.degradation.PluginDegradationHandler;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;

import net.minecraft.ChatFormatting;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Immutable snapshot of everything the shoot panel needs to draw.
 *
 * <p>This type, together with the sibling records {@link PluginRow} and
 * {@link InstallArea} in the same file, forms the client-side <em>data
 * model</em> for the shoot panel. Because it deals in {@link Component}s and
 * display text, every type and method here is <b>client-only</b>; it must
 * never be referenced from server-side code.</p>
 *
 * <p>Records are immutable and carry no behaviour beyond accessors; all
 * display-name resolution and degradation fallbacks are performed at build
 * time inside {@link #build(Player, ItemStack, RegistryAccess)} (and its
 * private helpers), so the returned snapshot is fully render-ready.</p>
 *
 * <p>Not thread-safe by design — built on demand by the panel screen.</p>
 *
 * @param title the gun's hover name (as rendered by the item stack)
 * @param rows  the installed-plugin rows, in install order
 * @param areas the per-category capacity areas, sorted by
 *              {@link PanelGeometry#sortAreas}
 * @see PanelGeometry
 */
public record PanelData(
        Component title,
        List<PluginRow> rows,
        List<InstallArea> areas
) {

    /**
     * Builds a {@link PanelData} snapshot for the given gun under the supplied
     * registry view.
     *
     * <p>Returns {@code null} when {@code gun} is {@code null} — the panel
     * has nothing to render (e.g. the player holds no target gun). Otherwise
     * it snapshots the gun's {@linkplain ModularShootAPI#getInstalledPlugins
     * installed plugins} (each mapped to a {@link PluginRow}) and its
     * {@linkplain ModularShootAPI#getEffectiveSlots effective slot map}
     * (each category mapped to an {@link InstallArea}, sorted by
     * {@link PanelGeometry#sortAreas}).</p>
     *
     * @param player the local (client) player; must not be {@code null}
     * @param gun    the gun stack to build the panel for; may be {@code null}
     * @param access the player's runtime registry view; must not be
     *               {@code null}
     * @return a fresh {@link PanelData} snapshot, or {@code null} when
     *         {@code gun} is {@code null}
     */
    @Nullable
    public static PanelData build(
            Player player, @Nullable ItemStack gun, RegistryAccess access) {
        if (gun == null) {
            return null;
        }
        Component title = gun.getHoverName();
        List<PluginInstance> plugins = ModularShootAPI.getInstalledPlugins(gun);

        List<PluginRow> rows = new ArrayList<>(plugins.size());
        for (PluginInstance instance : plugins) {
            Optional<PluginDefinition> defOpt =
                    ModularShootAPI.getPluginDefinition(access, instance.pluginId());
            PluginDefinition def = defOpt.orElse(null);
            Component name = buildPluginName(instance, def);
            Component typeName = buildTypeName(access, instance.installedTypeId());
            rows.add(new PluginRow(instance, def, name, typeName, instance.locked()));
        }

        Map<ResourceLocation, Integer> slots = ModularShootAPI.getEffectiveSlots(gun, access);
        List<ResourceLocation> orderedTypeIds = PanelGeometry.sortAreas(slots, access);
        List<InstallArea> areas = new ArrayList<>(orderedTypeIds.size());
        for (ResourceLocation typeId : orderedTypeIds) {
            int capacity = slots.getOrDefault(typeId, 0);
            int installed = PanelGeometry.installedCount(plugins, typeId);
            Optional<PluginTypeDefinition> typeDefOpt =
                    ModularShootAPI.getPluginTypeDefinition(access, typeId);
            PluginTypeDefinition typeDef = typeDefOpt.orElse(null);
            areas.add(new InstallArea(typeId, typeDef, installed, capacity,
                    buildAreaName(typeId, typeDef), buildCapacityText(installed, capacity)));
        }

        return new PanelData(title, List.copyOf(rows), List.copyOf(areas));
    }

    /**
     * Builds a plugin row's display name component.
     *
     * <p>When the definition exists, the name is
     * {@link TooltipUtils#resolveText(String)} of the definition's
     * {@code name} (falling back to the plugin id path when the name is empty
     * or absent), recoloured with the definition's {@code color} when
     * present. When the definition is missing (degraded) the grey
     * {@link PluginDegradationHandler#getDegradedPluginName} fallback is used.</p>
     *
     * @param instance the installed plugin instance
     * @param def      the plugin's definition, or {@code null} when degraded
     * @return the resolved {@link Component} name
     */
    private static Component buildPluginName(
            PluginInstance instance, @Nullable PluginDefinition def) {
        if (def == null) {
            return PluginDegradationHandler.getDegradedPluginName(instance);
        }
        String name = def.name().filter(s -> !s.isEmpty())
                .orElse(instance.pluginId().getPath());
        MutableComponent comp = TooltipUtils.resolveText(name);
        Optional<String> color = def.color();
        if (color.isPresent()) {
            comp = comp.withColor(TooltipUtils.parseHexColor(color.get()));
        }
        return comp;
    }

    /**
     * Builds the display name of a plugin row's install category.
     *
     * <p>When the category definition exists, the name is the definition's
     * {@code name} (falling back to the category id path when the name is
     * empty or absent), recoloured with the definition's {@code color} when
     * present. When the definition is missing (degraded) the grey
     * {@code modularshoot.tooltip.unknown_type} translation is used.</p>
     *
     * @param access the runtime registry view
     * @param typeId the plugin's installed category id
     * @return the resolved {@link Component} type-name
     */
    private static Component buildTypeName(RegistryAccess access, ResourceLocation typeId) {
        Optional<PluginTypeDefinition> defOpt =
                ModularShootAPI.getPluginTypeDefinition(access, typeId);
        if (defOpt.isEmpty()) {
            return Component.translatable("modularshoot.tooltip.unknown_type")
                    .withStyle(ChatFormatting.GRAY);
        }
        PluginTypeDefinition def = defOpt.get();
        String name = def.name().filter(s -> !s.isEmpty()).orElse(typeId.getPath());
        MutableComponent comp = TooltipUtils.resolveText(name);
        Optional<String> color = def.color();
        if (color.isPresent()) {
            comp = comp.withColor(TooltipUtils.parseHexColor(color.get()));
        }
        return comp;
    }

    /**
     * Builds an {@link InstallArea}'s display name component.
     *
     * <p>The name is the definition's {@code name} (falling back to the
     * category id path when the name is empty or absent), recoloured with
     * the definition's {@code color} when present; a missing definition
     * renders as the bare id path.</p>
     *
     * @param typeId the category id
     * @param def    the category's definition, or {@code null} when missing
     * @return the resolved {@link Component} name
     */
    private static Component buildAreaName(
            ResourceLocation typeId, @Nullable PluginTypeDefinition def) {
        String name = def != null
                ? def.name().filter(s -> !s.isEmpty()).orElse(typeId.getPath())
                : typeId.getPath();
        MutableComponent comp = TooltipUtils.resolveText(name);
        if (def != null) {
            Optional<String> color = def.color();
            if (color.isPresent()) {
                comp = comp.withColor(TooltipUtils.parseHexColor(color.get()));
            }
        }
        return comp;
    }

    /**
     * Builds the grey "{@code installed/capacity}" suffix for an
     * {@link InstallArea}.
     *
     * @param installed the number of installed instances
     * @param capacity  the category's effective capacity
     * @return a grey {@link Component} rendered via the
     *         {@code modularshootpanel.panel.slot_count} lang key
     */
    private static Component buildCapacityText(int installed, int capacity) {
        return Component.translatable("modularshootpanel.panel.slot_count", installed, capacity)
                .withStyle(ChatFormatting.GRAY);
    }
}

/**
 * One installed plugin instance rendered as a row in the panel's
 * installed-plugins section.
 *
 * <p>Package-private top-level record delivered alongside {@link PanelData} in
 * the same source file.</p>
 *
 * @param instance the installed plugin instance (identity: install order,
 *                 install category, lock state)
 * @param def      the plugin's definition, or {@code null} when its
 *                 {@code pluginId} no longer resolves (degraded — the name
 *                 field then carries the grey fallback)
 * @param name     the display name component (already coloured by the
 *                 definition's {@code color}, or a grey degraded fallback)
 * @param typeName the display name of the plugin's install category (or a
 *                 grey {@code modularshoot.tooltip.unknown_type} fallback)
 * @param locked   whether the instance is locked
 */
record PluginRow(
        PluginInstance instance,
        @Nullable PluginDefinition def,
        Component name,
        Component typeName,
        boolean locked
) {
}

/**
 * One plugin-category (slot type) area rendered in the panel's
 * capacity section.
 *
 * <p>Package-private top-level record delivered alongside {@link PanelData} in
 * the same source file.</p>
 *
 * @param typeId       the plugin category id
 * @param def          the category's definition, or {@code null} when
 *                     missing from the registry (degraded)
 * @param installed    how many plugin instances are installed into this
 *                     category (see {@link PanelGeometry#installedCount})
 * @param capacity     the category's effective slot capacity
 * @param name         the display name component (already coloured by the
 *                     definition's {@code color}, or the id path when the
 *                     definition is missing)
 * @param capacityText the grey "{@code installed/capacity}" suffix
 *                     component
 */
record InstallArea(
        ResourceLocation typeId,
        @Nullable PluginTypeDefinition def,
        int installed,
        int capacity,
        Component name,
        Component capacityText
) {
}
