package org.yanbwe.modularshootpanel.client;

import org.yanbwe.modularshoot.component.PluginInstance;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Client-side display-text helpers for definition-provided plugin texts.
 *
 * <p>These mirror the small display rules the framework's tooltip used to
 * expose: {@code lang:}-prefixed names become translation keys, other names
 * stay literal text, definition colours are parsed as hex with a white
 * fallback, and an installed plugin whose definition no longer resolves gets
 * the shared grey degraded-name translation. They are kept local so the panel
 * only depends on the framework's public API.</p>
 */
public final class PanelTextUtils {

    private PanelTextUtils() {
    }

    /**
     * Resolves a definition display text. Texts starting with {@code lang:} are
     * translation keys (the prefix is stripped); everything else is literal text.
     *
     * @param text the raw definition text; must not be {@code null}
     * @return the resolved component
     */
    public static MutableComponent resolveText(String text) {
        if (text.startsWith("lang:")) {
            return Component.translatable(text.substring(5));
        }
        return Component.literal(text);
    }

    /**
     * Parses a hex colour string with an optional leading {@code #}.
     *
     * @param hex the colour string; must not be {@code null}
     * @return the parsed RGB value, or white ({@code 0xFFFFFF}) when invalid
     */
    public static int parseHexColor(String hex) {
        try {
            String clean = hex.startsWith("#") ? hex.substring(1) : hex;
            return Integer.parseInt(clean, 16);
        } catch (NumberFormatException ex) {
            return 0xFFFFFF;
        }
    }

    /**
     * Builds the grey fallback name of an installed plugin whose definition is
     * missing (degraded).
     *
     * @param instance the installed plugin instance; must not be {@code null}
     * @return the grey degraded-name component
     */
    public static Component degradedPluginName(PluginInstance instance) {
        return Component.translatable("modularshoot.tooltip.degraded_plugin", instance.pluginId().getPath())
                .withStyle(ChatFormatting.GRAY);
    }
}
