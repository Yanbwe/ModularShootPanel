package org.yanbwe.modularshootpanel.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client-side {@link ModConfigSpec} for ModularShoot: Panel — holds the
 * settings that control the in-game shoot panel ({@code modularshootpanel-client.toml}).
 *
 * <p>Editable from the in-game config screen ({@code Options → Mods →
 * ModularShoot: Panel}), via the {@link net.neoforged.neoforge.client.gui.IConfigScreenFactory}
 * registered in {@link org.yanbwe.modularshootpanel.ModularShootPanelClient}.</p>
 *
 * <p><strong>Client-only class.</strong> Registered with
 * {@link net.neoforged.neoforge.common.ModConfig.Type#CLIENT} in the
 * {@code @Mod(dist = Dist.CLIENT)} constructor; never loaded on dedicated
 * servers.</p>
 *
 * <p>All values are read through {@code ModConfigSpec.ConfigValue#get()},
 * which returns the live value — edits made in the in-game config screen
 * take effect on the next render frame without a restart.</p>
 *
 * <p>This class is not instantiable.</p>
 */
public final class PanelConfig {

    /**
     * When the shoot panel should be rendered on screen.
     * <ul>
     *   <li>{@link #ALWAYS} — always visible.</li>
     *   <li>{@link #GUN_ONLY} — visible only while a gun is equipped.</li>
     * </ul>
     */
    public enum DisplayMode {
        /** The panel is always visible on screen. */
        ALWAYS,
        /** The panel is visible only while a shootable gun is equipped. */
        GUN_ONLY
    }

    /** The built client config spec, registered via {@code ModContainer#registerConfig}. */
    public static final ModConfigSpec SPEC;

    /** When the panel should be shown on screen. */
    private static final ModConfigSpec.EnumValue<DisplayMode> DISPLAY_MODE;

    /**
     * Custom panel X position, or {@code -1} for "not customized"
     * (fall back to the default top-right corner position).
     */
    private static final ModConfigSpec.IntValue PANEL_X;

    /**
     * Custom panel Y position, or {@code -1} for "not customized"
     * (fall back to the default top-right corner position).
     */
    private static final ModConfigSpec.IntValue PANEL_Y;

    /** Panel background opacity, in {@code [0.2, 1.0]}. */
    private static final ModConfigSpec.DoubleValue OPACITY;

    /** Whether the install area should be highlighted when applicable. */
    private static final ModConfigSpec.BooleanValue HIGHLIGHT_INSTALL_AREA;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        DISPLAY_MODE = builder
                .comment(
                        "When the shoot panel should be displayed on screen.",
                        "ALWAYS  : the panel is always visible.",
                        "GUN_ONLY: the panel is visible only while a shootable gun is equipped.",
                        "Default: ALWAYS.")
                .translation("modularshootpanel.configuration.displayMode")
                .defineEnum("displayMode", DisplayMode.ALWAYS);

        PANEL_X = builder
                .comment(
                        "Custom X position of the panel (screen pixels), or -1 for 'not customized'.",
                        "When -1, the panel falls back to its default position at the top-right corner.",
                        "Range -1 to 4000, default -1.")
                .translation("modularshootpanel.configuration.panelX")
                .defineInRange("panelX", -1, -1, 4000);

        PANEL_Y = builder
                .comment(
                        "Custom Y position of the panel (screen pixels), or -1 for 'not customized'.",
                        "When -1, the panel falls back to its default position at the top-right corner.",
                        "Range -1 to 4000, default -1.")
                .translation("modularshootpanel.configuration.panelY")
                .defineInRange("panelY", -1, -1, 4000);

        OPACITY = builder
                .comment(
                        "Opacity of the panel background, in the range 0.2-1.0.",
                        "0.85 (85%) is the default.",
                        "Range 0.2 to 1.0, default 0.85.")
                .translation("modularshootpanel.configuration.opacity")
                .defineInRange("opacity", 0.85, 0.2, 1.0);

        HIGHLIGHT_INSTALL_AREA = builder
                .comment(
                        "Highlight the install area when applicable.",
                        "When enabled, the area where a component can be installed is highlighted.",
                        "Default: true.")
                .translation("modularshootpanel.configuration.highlightInstallArea")
                .define("highlightInstallArea", true);

        SPEC = builder.build();
    }

    private PanelConfig() {
    }

    /** Returns the configured display mode. */
    public static DisplayMode getDisplayMode() {
        return DISPLAY_MODE.get();
    }

    /** Returns the custom panel X position, or {@code -1} if not customized. */
    public static int getPanelX() {
        return PANEL_X.get();
    }

    /** Returns the custom panel Y position, or {@code -1} if not customized. */
    public static int getPanelY() {
        return PANEL_Y.get();
    }

    /** Returns the panel background opacity, in {@code [0.2, 1.0]}. */
    public static float getOpacity() {
        return OPACITY.get().floatValue();
    }

    /** Returns whether the install area highlight is enabled. */
    public static boolean isHighlightEnabled() {
        return HIGHLIGHT_INSTALL_AREA.get();
    }

    /**
     * Sets a custom panel position.
     *
     * <p>Called by the dragging-release flow (from later tasks) to persist
     * the position the player dragged the panel to.</p>
     *
     * @param x the new panel X position
     * @param y the new panel Y position
     */
    public static void setPosition(int x, int y) {
        PANEL_X.set(x);
        PANEL_Y.set(y);
    }

    /**
     * Resets the panel to the default position.
     *
     * <p>Called by the reset flow (from later tasks) to fall back to the
     * default top-right corner position.</p>
     */
    public static void resetPosition() {
        PANEL_X.set(-1);
        PANEL_Y.set(-1);
    }

    /** Persists the current config values to disk. */
    public static void save() {
        SPEC.save();
    }
}
