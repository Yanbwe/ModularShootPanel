package org.yanbwe.modularshootpanel.client;

import java.util.ArrayList;
import java.util.List;

import org.yanbwe.modularshoot.component.PluginInstance;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-only access bridge that exposes the panel-data snapshot's per-category
 * iteration in a form usable outside the {@code client} package.
 *
 * <p>{@link PanelData}, {@link PluginRow} and {@link InstallArea} live in the
 * {@code org.yanbwe.modularshootpanel.client} package; the latter two are
 * package-private records, so {@code client.ui.PanelUiHost} (a different
 * package) cannot reference them directly. This class lives in the same
 * package as those records and converts them into public {@link PanelAreaBinding}
 * and {@link PluginInstance} values that the UI host can safely consume, keeping
 * the immutable data-model records themselves untouched.</p>
 *
 * <p>This class is not instantiable; all members are static.</p>
 */
public final class PanelUiDataBridge {

    /**
     * Public, accessible view of one {@link InstallArea} binding, carrying only
     * the fields the UI host needs to rebuild a category container.
     *
     * @param typeId   the plugin category id
     * @param installed how many plugin instances are installed into the category
     * @param capacity  the category's effective slot capacity
     * @param name      the category display name component
     */
    public record PanelAreaBinding(
            ResourceLocation typeId,
            int installed,
            int capacity,
            Component name
    ) {
    }

    private PanelUiDataBridge() {
    }

    /**
     * Returns every install-area of the snapshot as public bindings, preserving
     * the snapshot's own ordering.
     *
     * @param data the panel-data snapshot; must not be {@code null}
     * @return a fresh list of {@link PanelAreaBinding}s
     */
    public static List<PanelAreaBinding> collectAreas(PanelData data) {
        List<PanelAreaBinding> result = new ArrayList<>();
        for (InstallArea area : data.areas()) {
            result.add(new PanelAreaBinding(area.typeId(), area.installed(), area.capacity(), area.name()));
        }
        return result;
    }

    /**
     * Returns the installed plugin instances belonging to the given category, in
     * install order.
     *
     * @param data   the panel-data snapshot; must not be {@code null}
     * @param typeId the plugin category id to filter by
     * @return a fresh list of the matching {@link PluginInstance}s
     */
    public static List<PluginInstance> collectPlugins(PanelData data, ResourceLocation typeId) {
        List<PluginInstance> result = new ArrayList<>();
        for (PluginRow row : data.rows()) {
            if (row.instance().installedTypeId().equals(typeId)) {
                result.add(row.instance());
            }
        }
        return result;
    }
}
