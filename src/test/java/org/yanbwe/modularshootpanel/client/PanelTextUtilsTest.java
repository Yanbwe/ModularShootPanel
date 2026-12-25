package org.yanbwe.modularshootpanel.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.PluginInstance;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;

/**
 * Unit tests for the panel-local display text helpers in {@link PanelTextUtils}.
 */
class PanelTextUtilsTest {

    /** Plain definition text stays literal text. */
    @Test
    void resolveText_plainTextStaysLiteral() {
        Component resolved = PanelTextUtils.resolveText("Test Plugin");
        assertEquals("Test Plugin", resolved.getString());
    }

    /** A {@code lang:}-prefixed definition text becomes a translation key. */
    @Test
    void resolveText_langPrefixBecomesTranslationKey() {
        Component resolved = PanelTextUtils.resolveText("lang:modularshootpanel.panel.title");
        TranslatableContents contents = assertInstanceOf(TranslatableContents.class, resolved.getContents());
        assertEquals("modularshootpanel.panel.title", contents.getKey());
    }

    /** Hex colours are parsed with or without a leading {@code #}. */
    @Test
    void parseHexColor_acceptsWithAndWithoutHash() {
        assertEquals(0xFF8800, PanelTextUtils.parseHexColor("#FF8800"));
        assertEquals(0xFF8800, PanelTextUtils.parseHexColor("FF8800"));
    }

    /** Invalid hex colours fall back to white. */
    @Test
    void parseHexColor_invalidFallsBackToWhite() {
        assertEquals(0xFFFFFF, PanelTextUtils.parseHexColor("not-a-colour"));
    }

    /** A degraded plugin keeps the shared grey translation with the id path as argument. */
    @Test
    void degradedPluginName_usesSharedTranslationInGrey() {
        PluginInstance instance = PluginInstance.create(
                ResourceLocation.parse("modularshoot:missing_plugin"),
                UUID.randomUUID(),
                ResourceLocation.parse("modularshoot:test_type"));
        Component name = PanelTextUtils.degradedPluginName(instance);
        TranslatableContents contents = assertInstanceOf(TranslatableContents.class, name.getContents());
        assertEquals("modularshoot.tooltip.degraded_plugin", contents.getKey());
        assertEquals("missing_plugin", contents.getArgs()[0]);
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY), name.getStyle().getColor());
    }
}
