package org.yanbwe.modularshootpanel.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.annotation.Nullable;

import org.yanbwe.modularshoot.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.plugin.PluginDefinition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * Static renderer for the ModularShoot: Panel overlay drawn on top of the
 * {@link InventoryScreen}.
 *
 * <p>This class is the single place that knows <em>how</em> the shoot panel is
 * laid out and painted: panel background, title bar, the draggable/resettable
 * title row, the scrollable installed-plugin list and the per-category install
 * areas. It also owns the transient interaction state that later tasks
 * (Task 7 mouse handling, sounds, dragging release) build on — the current
 * target gun stack, the scroll offset and the layout rectangles computed on
 * the most recent render frame.</p>
 *
 * <p>Everything here is a {@code static} member because the renderer is invoked
 * straight from a {@code ScreenEvent.Render.Post} subscriber; there is no per
 * -screen instance to hang state on, and the panel is a screen-wide (not
 * per-render) concern. State is only mutated on the client render/input thread.</p>
 *
 * <p><strong>Client-only class.</strong> It is referenced exclusively by
 * {@link PanelClientEvents} (a {@code Dist.CLIENT} subscriber) and is never
 * loaded on dedicated servers.</p>
 *
 * <p>The class is not instantiable; all members are static.</p>
 */
public final class PanelOverlayRenderer {

    /** Panel total width in screen pixels. */
    public static final int PANEL_WIDTH = 118;

    /** Title bar height in screen pixels. */
    public static final int TITLE_HEIGHT = 12;

    /** Per-row height of an installed-plugin row. */
    public static final int ROW_HEIGHT = 20;

    /** Per-row height of an install area row. */
    public static final int AREA_HEIGHT = 18;

    /** Max height of the scrollable plugin-list body, in screen pixels. */
    public static final int BODY_MAX_HEIGHT = 104;

    /** Horizontal padding between the panel border and its contents. */
    public static final int PADDING = 4;

    /** The current target gun stack rendered on the last frame, or {@code null}. */
    @Nullable
    private static ItemStack currentGun;

    /** Vertical scroll offset (pixels) into the plugin-list body. */
    private static int scrollOffset;

    /** Number of plugin rows rendered on the last frame (drives max scroll). */
    private static int lastRowCount;

    /** Whether the user is currently dragging the panel by its title bar. */
    private static boolean dragging;

    /**
     * Horizontal drag offset captured when dragging starts: the cursor's
     * distance from the panel's left edge.
     */
    private static double dragOffsetX;

    /**
     * Vertical drag offset captured when dragging starts: the cursor's
     * distance from the panel's top edge.
     */
    private static double dragOffsetY;

    /** The layout rectangles computed on the last render frame. */
    @Nullable
    private static Layout currentLayout;

    /** Private constructor: utility class is not instantiable. */
    private PanelOverlayRenderer() {
    }

    /**
     * Returns whether the given screen is one of the inventory-family panels
     * this overlay attaches to: the survival {@link InventoryScreen} and its
     * creative sibling {@link CreativeModeInventoryScreen}.
     *
     * @param screen the active screen, possibly {@code null}
     * @return {@code true} when the screen is a panel-carrying inventory screen
     */
    private static boolean isPanelScreen(Screen screen) {
        return screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen;
    }

    /**
     * Axis-aligned rectangle used by the panel layout.
     *
     * <p>Hit-testing delegates to {@link PanelGeometry#hitTest}, so every
     * rectangle shares the half-open {@code [x, x+w)} / {@code [y, y+h)}
     * convention used elsewhere in the panel.</p>
     *
     * @param x rectangle left edge
     * @param y rectangle top edge
     * @param w rectangle width
     * @param h rectangle height
     */
    record Rect(int x, int y, int w, int h) {
        /**
         * Tests whether a point falls inside this rectangle.
         *
         * @param mx the point's x coordinate (screen space)
         * @param my the point's y coordinate (screen space)
         * @return {@code true} when the point is inside, per
         *         {@link PanelGeometry#hitTest}
         */
        boolean hitTest(double mx, double my) {
            return PanelGeometry.hitTest(mx, my, this.x, this.y, this.w, this.h);
        }
    }

    /**
     * Immutable snapshot of every rectangle the panel occupies on one frame.
     *
     * <p>Captured during {@link #render} so that mouse handlers (scroll,
     * tooltip, drag, later click) can hit-test against the most recent layout
     * without recomputing geometry.</p>
     *
     * @param x          panel left edge
     * @param y          panel top edge
     * @param w          panel width
     * @param h          panel height
     * @param titleBar   the draggable title-bar rectangle
     * @param resetButton the reset button rectangle (top-right of the title bar)
     * @param bodyRect   the scrollable plugin-list body rectangle
     * @param rowRects   the per-plugin-row rectangles, in render order
     * @param areaRects  the per-install-area rectangles, in render order
     */
    record Layout(
            int x,
            int y,
            int w,
            int h,
            Rect titleBar,
            Rect resetButton,
            Rect bodyRect,
            List<Rect> rowRects,
            List<Rect> areaRects
    ) {
    }

    /**
     * Returns the panel's most recent layout, or {@code null} before the first
     * render frame.
     *
     * @return the last {@link Layout}, or {@code null} if none is available
     */
    @Nullable
    public static Layout getLayout() {
        return currentLayout;
    }

    /**
     * Renders the shoot-panel overlay for the current frame.
     *
     * <p>Early-returns (draws nothing) when there is no local player or the
     * active screen is not an {@link InventoryScreen}. In
     * {@link org.yanbwe.modularshootpanel.client.PanelConfig.DisplayMode#GUN_ONLY}
     * mode it also hides until a target gun is available. Otherwise it lays out
     * the panel, paints the background/title/rows/areas following the config
     * opacity and highlight settings, draws the hovered row's tooltip and
     * stores the resulting geometry in {@link #currentLayout} for the input
     * handlers.</p>
     *
     * @param g           the gui graphics to draw with
     * @param screen      the active screen (already checked to be an inventory
     *                    screen by the caller)
     * @param mouseX      the mouse x position (screen space)
     * @param mouseY      the mouse y position (screen space)
     * @param partialTick the partial tick time (unused in this implementation)
     */
    public static void render(GuiGraphics g, Screen screen, int mouseX, int mouseY, float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || !isPanelScreen(screen)) {
            return;
        }

        if (PanelConfig.getDisplayMode() == PanelConfig.DisplayMode.GUN_ONLY
                && TargetGunManager.getInstance().getTargetUuid() == null) {
            return;
        }

        ItemStack gun = TargetGunManager.getInstance().getTargetGun(player);
        PanelData data = PanelData.build(player, gun, player.registryAccess());

        int areasCount = data != null ? data.areas().size() : 0;
        // With a target gun, the visible body is the scissored plugin list; with
        // no gun the panel shows a full-height empty body to host the hint. An
        // empty (but present) plugin gun still keeps a small minimum body so the
        // panel does not collapse.
        int bodyVisible = data != null
                ? (data.rows().isEmpty()
                    ? 24
                    : Math.min(BODY_MAX_HEIGHT, data.rows().size() * ROW_HEIGHT))
                : BODY_MAX_HEIGHT;
        // Panel height: title + visible body + padding + each install area row.
        int panelH = TITLE_HEIGHT + bodyVisible + (data != null ? PADDING + areasCount * AREA_HEIGHT : 0);

        // Resolve the panel's top-left position.
        int x;
        int y;
        if (PanelConfig.getPanelX() < 0) {
            if (screen instanceof AbstractContainerScreen<?> acs) {
                x = Math.max(0, acs.getGuiLeft() + acs.getXSize() - PANEL_WIDTH - 2);
                y = acs.getGuiTop() + 2;
            } else {
                x = screen.width - PANEL_WIDTH - 4;
                y = 4;
            }
        } else {
            x = clamp(PanelConfig.getPanelX(), 0, screen.width - PANEL_WIDTH);
            y = clamp(PanelConfig.getPanelY(), 0, screen.height - panelH);
        }

        int bodyX = x + 1;
        int bodyY = y + TITLE_HEIGHT;
        List<Rect> rowRects = new ArrayList<>();
        List<Rect> areaRects = new ArrayList<>();
        Font font = minecraft.font;

        Layout layout = new Layout(
                x, y, PANEL_WIDTH,
                panelH,
                new Rect(x, y, PANEL_WIDTH, TITLE_HEIGHT),
                new Rect(x + PANEL_WIDTH - 10, y + 2, 8, 8),
                new Rect(bodyX, bodyY, PANEL_WIDTH - 2, BODY_MAX_HEIGHT),
                rowRects,
                areaRects);
        currentLayout = layout;
        currentGun = gun;
        lastRowCount = data != null ? data.rows().size() : 0;

        // Background + border.
        drawBackground(g, x, y, layout.w(), layout.h());

        // Title bar: gun name + reset button (the empty state is drawn once,
        // centered in the body below).
        if (data != null && gun != null && !gun.isEmpty()) {
            drawTitle(g, font, data.title(), x, y);
        }
        drawResetButton(g, font, x, y);

        if (data == null) {
            drawEmptyHint(g, font, x, y, false);
            return;
        }

        // Plugin rows (scissored to the body rect).
        g.enableScissor(bodyX, bodyY, bodyX + PANEL_WIDTH - 2, bodyY + BODY_MAX_HEIGHT);
        int hoveredRow = drawRows(g, font, x, y, bodyY, data, rowRects, mouseX, mouseY);
        if (data.rows().isEmpty()) {
            drawEmptyHint(g, font, x, y, false);
        }
        g.disableScissor();

        // Install areas below the body.
        int areasTop = y + TITLE_HEIGHT + bodyVisible + (data != null ? PADDING : 0);
        drawAreas(g, font, player, x, y, areasTop, data, areaRects, mouseX, mouseY);

        // Hovered-row tooltip is drawn outside the scissor region so it is never
        // clipped to the plugin-list body.
        if (hoveredRow >= 0) {
            drawRowTooltip(g, font, data.rows().get(hoveredRow), mouseX, mouseY);
        }
    }

    /**
     * Paints the panel's translucent background and its 1px border.
     *
     * @param g the gui graphics
     * @param x the panel left edge
     * @param y the panel top edge
     * @param w the panel width
     * @param h the panel height
     */
    private static void drawBackground(GuiGraphics g, int x, int y, int w, int h) {
        int alpha = (int) (PanelConfig.getOpacity() * 255);
        int bg = (alpha << 24) | 0x101010;
        g.fill(x, y, x + w, y + h, bg);
        // 1px border.
        g.fill(x, y, x + w, y + 1, 0xFF3A3A3A);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF3A3A3A);
        g.fill(x, y, x + 1, y + h, 0xFF3A3A3A);
        g.fill(x + w - 1, y, x + w, y + h, 0xFF3A3A3A);
    }

    /**
     * Draws the gun's name in the title bar, truncated to fit the width.
     *
     * @param g     the gui graphics
     * @param font  the client font
     * @param title the gun name component
     * @param x     the panel left edge
     * @param y     the panel top edge
     */
    private static void drawTitle(GuiGraphics g, Font font, Component title, int x, int y) {
        String plain = title.getString();
        if (font.width(plain) > PANEL_WIDTH - 2 * PADDING - 10) {
            plain = font.plainSubstrByWidth(plain, PANEL_WIDTH - 2 * PADDING - 10);
        }
        g.drawString(font, plain, x + PADDING, y + 2, 0xFFFFFF, false);
    }

    /**
     * Draws the reset button glyph in the top-right corner of the title bar.
     *
     * @param g    the gui graphics
     * @param font the client font
     * @param x    the panel left edge
     * @param y    the panel top edge
     */
    private static void drawResetButton(GuiGraphics g, Font font, int x, int y) {
        g.drawString(font, "\u21BA", x + PANEL_WIDTH - 9, y + 2, 0xAAAAAA, false);
    }

    /**
     * Draws a grey, centered empty-state hint in the body (or title) area.
     *
     * @param g      the gui graphics
     * @param font   the client font
     * @param x      the panel left edge
     * @param y      the panel top edge
     * @param inTitle whether to center within the title bar rather than the body
     */
    private static void drawEmptyHint(GuiGraphics g, Font font, int x, int y, boolean inTitle) {
        Component hint = Component.translatable("modularshootpanel.panel.empty.hint");
        int textW = font.width(hint);
        int cx = x + (PANEL_WIDTH - textW) / 2;
        int cy = inTitle ? y + 2 : (y + TITLE_HEIGHT + (BODY_MAX_HEIGHT / 2) - 4);
        g.drawString(font, hint, cx, cy, 0x9AA0A6, false);
    }

    /**
     * Draws every installed-plugin row inside the scissored body and records
     * each row's rectangle. Reports which row (if any) the cursor is over; the
     * caller draws that row's tooltip outside the scissor region so it is never
     * clipped.
     *
     * @param g        the gui graphics
     * @param font     the client font
     * @param x        the panel left edge
     * @param y        the panel top edge
     * @param bodyY    the body's top edge (y + TITLE_HEIGHT)
     * @param data     the panel data snapshot
     * @param rowRects output list filled with each row's rectangle
     * @param mouseX   the mouse x position
     * @param mouseY   the mouse y position
     * @return the 0-based index of the hovered row, or {@code -1} when the
     *         cursor is not over any row
     */
    private static int drawRows(GuiGraphics g, Font font, int x, int y, int bodyY,
                                 PanelData data, List<Rect> rowRects, int mouseX, int mouseY) {
        List<PluginRow> rows = data.rows();
        int hoveredIndex = -1;
        for (int i = 0; i < rows.size(); i++) {
            PluginRow row = rows.get(i);
            int rowY = y + TITLE_HEIGHT + i * ROW_HEIGHT - scrollOffset;
            Rect rowRect = new Rect(x + 1, rowY, PANEL_WIDTH - 2, ROW_HEIGHT);
            rowRects.add(rowRect);

            // Row background tint on hover so the tooltip target is clear.
            if (rowRect.hitTest(mouseX, mouseY)) {
                g.fill(rowRect.x(), rowRect.y(), rowRect.x() + rowRect.w(), rowRect.y() + rowRect.h(), 0x20FFFFFF);
                hoveredIndex = i;
            }

            // Icon (or grey "?" when the definition is degraded).
            PluginDefinition def = row.def();
            drawRowIcon(g, x, rowY, def);

            // Name + type name.
            String name = row.name().getString();
            if (font.width(name) > 60) {
                name = font.plainSubstrByWidth(name, 60);
            }
            g.drawString(font, name, x + 20, rowY + 5, 0xFFFFFF, false);

            String typeName = row.typeName().getString();
            int typeW = font.width(typeName);
            if (typeW > 28) {
                typeName = font.plainSubstrByWidth(typeName, 28);
                typeW = font.width(typeName);
            }
            g.drawString(font, typeName, x + PANEL_WIDTH - 3 - typeW, rowY + 1, 0x8A8A8A, false);

            // Lock glyph on the right of the row name area when locked.
            if (row.locked()) {
                g.drawString(font, "\u2693", x + PANEL_WIDTH - 28, rowY + 6, 0xFFAA00, false);
            }

            // Uninstall button glyph at the far right.
            int buttonColor = row.locked() ? 0x555555 : 0xAAAAAA;
            g.drawString(font, "\u2715", x + PANEL_WIDTH - 13, rowY + 6, buttonColor, false);
        }

        return hoveredIndex;
    }

    /**
     * Draws a row's icon texture (or a grey "?" when degraded).
     *
     * @param g     the gui graphics
     * @param x     the panel left edge
     * @param rowY  the row's top edge
     * @param def   the plugin definition, or {@code null} when degraded
     */
    private static void drawRowIcon(GuiGraphics g, int x, int rowY, @Nullable PluginDefinition def) {
        if (def != null) {
            g.blit(def.itemIcon(), x + 2, rowY + 2, 16, 16, 0.0f, 0.0f, 16, 16, 16, 16);
        } else {
            g.drawString(Minecraft.getInstance().font, "?", x + 7, rowY + 3, 0x888888, false);
        }
    }

    /**
     * Draws the tooltip of a hovered plugin row, built from the plugin stack.
     *
     * @param g    the gui graphics
     * @param font the client font
     * @param row  the hovered plugin row
     * @param mouseX the mouse x position
     * @param mouseY the mouse y position
     */
    private static void drawRowTooltip(GuiGraphics g, Font font, PluginRow row, int mouseX, int mouseY) {
        ItemStack stack = ModularShootItems.PLUGIN_ITEM.get().getDefaultInstance();
        stack.set(ModularShootDataComponents.PLUGIN_DATA.get(), new PluginData(row.instance().pluginId()));
        Item.TooltipContext ctx = Item.TooltipContext.of(Minecraft.getInstance().level);
        List<Component> lines = stack.getTooltipLines(ctx, Minecraft.getInstance().player, TooltipFlag.NORMAL);
        g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
    }

    /**
     * Draws the install-area rows and (when enabled and applicable) highlights
     * the area currently under a carried plugin stack.
     *
     * @param g         the gui graphics
     * @param font      the client font
     * @param player    the local player (for the carried-stack lookup)
     * @param x         the panel left edge
     * @param y         the panel top edge
     * @param areasTop  the y coordinate of the first install-area row
     * @param data      the panel data snapshot
     * @param areaRects output list filled with each area's rectangle
     * @param mouseX    the mouse x position
     * @param mouseY    the mouse y position
     */
    private static void drawAreas(GuiGraphics g, Font font, Player player, int x, int y, int areasTop,
                                  PanelData data, List<Rect> areaRects, int mouseX, int mouseY) {
        List<InstallArea> areas = data.areas();
        int top = areasTop;
        ItemStack carried = player.containerMenu.getCarried();
        for (int i = 0; i < areas.size(); i++) {
            InstallArea area = areas.get(i);
            int areaY = top + i * AREA_HEIGHT;
            Rect areaRect = new Rect(x + 1, areaY, PANEL_WIDTH - 2, AREA_HEIGHT);
            areaRects.add(areaRect);

            boolean highlight = PanelConfig.isHighlightEnabled()
                    && areaRect.hitTest(mouseX, mouseY)
                    && !carried.isEmpty()
                    && ModularShootAPI.isPlugin(carried, player.registryAccess());
            if (highlight) {
                g.fill(areaRect.x(), areaRect.y(), areaRect.x() + areaRect.w(), areaRect.y() + areaRect.h(), 0x40FFFFFF);
                g.fill(areaRect.x(), areaRect.y(), areaRect.x() + areaRect.w(), areaRect.y() + 1, 0xFFFFFFFF);
                g.fill(areaRect.x(), areaRect.y() + areaRect.h() - 1, areaRect.x() + areaRect.w(), areaRect.y() + areaRect.h(), 0xFFFFFFFF);
                g.fill(areaRect.x(), areaRect.y(), areaRect.x() + 1, areaRect.y() + areaRect.h(), 0xFFFFFFFF);
                g.fill(areaRect.x() + areaRect.w() - 1, areaRect.y(), areaRect.x() + areaRect.w(), areaRect.y() + areaRect.h(), 0xFFFFFFFF);
            }

            String name = area.name().getString();
            if (font.width(name) > PANEL_WIDTH - 2 * PADDING - 34) {
                name = font.plainSubstrByWidth(name, PANEL_WIDTH - 2 * PADDING - 34);
            }
            g.drawString(font, name, x + PADDING, areaY + 5, 0xFFFFFF, false);

            String capText = area.capacityText().getString();
            g.drawString(font, capText, x + PANEL_WIDTH - PADDING - font.width(capText), areaY + 5, 0x8A8A8A, false);
        }
    }

    /**
     * Returns whether the given point lies over the panel rectangle.
     *
     * @param mx the point's x coordinate
     * @param my the point's y coordinate
     * @return {@code true} when inside the panel
     */
    public static boolean isOverPanel(double mx, double my) {
        Layout l = currentLayout;
        return l != null && PanelGeometry.hitTest(mx, my, l.x(), l.y(), l.w(), l.h());
    }

    /**
     * Returns whether the given point lies over the plugin-list body.
     *
     * @param mx the point's x coordinate
     * @param my the point's y coordinate
     * @return {@code true} when inside the body rectangle
     */
    public static boolean isOverBody(double mx, double my) {
        Layout l = currentLayout;
        return l != null && l.bodyRect() != null && l.bodyRect().hitTest(mx, my);
    }

    /**
     * Returns whether the given point lies over the title bar.
     *
     * @param mx the point's x coordinate
     * @param my the point's y coordinate
     * @return {@code true} when inside the title bar
     */
    public static boolean isOverTitleBar(double mx, double my) {
        Layout l = currentLayout;
        return l != null && l.titleBar() != null && l.titleBar().hitTest(mx, my);
    }

    /**
     * Returns whether the given point lies over the reset button.
     *
     * @param mx the point's x coordinate
     * @param my the point's y coordinate
     * @return {@code true} when inside the reset button
     */
    public static boolean isOverResetButton(double mx, double my) {
        Layout l = currentLayout;
        return l != null && l.resetButton() != null && l.resetButton().hitTest(mx, my);
    }

    /**
     * Returns the index of the plugin row at the given point, or {@code -1}.
     *
     * @param mx the point's x coordinate
     * @param my the point's y coordinate
     * @return the 0-based row index, or {@code -1} when not over any row
     */
    public static int isOverRow(double mx, double my) {
        Layout l = currentLayout;
        if (l == null || l.rowRects() == null) {
            return -1;
        }
        // The row rectangles carry the scroll offset and are wider than the
        // visible body; reject points outside the body so a scroll-stale row
        // cannot be hit through the panel's padding or below the list.
        if (l.bodyRect() != null && !l.bodyRect().hitTest(mx, my)) {
            return -1;
        }
        for (int i = 0; i < l.rowRects().size(); i++) {
            if (l.rowRects().get(i).hitTest(mx, my)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Returns the index of the install area at the given point, or {@code -1}.
     *
     * @param mx the point's x coordinate
     * @param my the point's y coordinate
     * @return the 0-based area index, or {@code -1} when not over any area
     */
    public static int isOverArea(double mx, double my) {
        Layout l = currentLayout;
        if (l == null || l.areaRects() == null) {
            return -1;
        }
        for (int i = 0; i < l.areaRects().size(); i++) {
            if (l.areaRects().get(i).hitTest(mx, my)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Scrolls the plugin list by a multiple of the scroll delta.
     *
     * <p>A positive {@code delta} (scroll up) decreases the offset; a negative
     * one (scroll down) increases it. The resulting offset is clamped to
     * {@code [0, maxScroll]}, where {@code maxScroll} is derived from the row
     * count of the last rendered frame.</p>
     *
     * @param delta the scroll wheel delta
     */
    public static void scrollBy(double delta) {
        int maxScroll = Math.max(0, lastRowCount * ROW_HEIGHT - BODY_MAX_HEIGHT);
        scrollOffset = clamp(scrollOffset - (int) (delta * 10), 0, maxScroll);
    }

    /**
     * Marks the panel as being dragged (no-offset variant; the cursor-relative
     * offset is captured by {@link #startDragging(double, double)}).
     */
    public static void startDragging() {
        dragging = true;
    }

    /**
     * Marks the panel as being dragged and records the cursor's offset from
     * the panel's top-left corner so that follow-up drag events can move the
     * panel without it "jumping" under the cursor.
     *
     * @param mx the cursor's x coordinate when dragging started
     * @param my the cursor's y coordinate when dragging started
     */
    public static void startDragging(double mx, double my) {
        Layout l = currentLayout;
        if (l != null) {
            dragOffsetX = mx - l.x();
            dragOffsetY = my - l.y();
        } else {
            dragOffsetX = 0;
            dragOffsetY = 0;
        }
        startDragging();
    }

    /**
     * Clears the dragging state.
     */
    public static void stopDragging() {
        dragging = false;
    }

    /**
     * Returns whether the panel is currently being dragged.
     *
     * @return {@code true} when dragging
     */
    public static boolean isDragging() {
        return dragging;
    }

    /**
     * Returns the cursor's recorded x-offset from the panel's left edge.
     *
     * @return the captured drag offset along X
     */
    public static double getDragOffsetX() {
        return dragOffsetX;
    }

    /**
     * Returns the cursor's recorded y-offset from the panel's top edge.
     *
     * @return the captured drag offset along Y
     */
    public static double getDragOffsetY() {
        return dragOffsetY;
    }

    /**
     * Returns the target gun stack rendered on the last frame.
     *
     * @return the current gun, or {@code null} when none was rendered
     */
    @Nullable
    public static ItemStack getCurrentGun() {
        return currentGun;
    }

    /**
     * Returns the number of plugin rows rendered on the last frame.
     *
     * @return the last rendered row count
     */
    public static int getRowCount() {
        return lastRowCount;
    }

    /**
     * Clamps a value into the inclusive range {@code [min, max]}.
     *
     * @param value the value to clamp
     * @param min   the inclusive lower bound
     * @param max   the inclusive upper bound
     * @return the clamped value
     */
    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
