package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.hud.HudFont;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws a custom menu screen by abusing the menu title: the title is a string of resource
 * pack glyphs that paint a background over the vanilla chest screen, then plates and text on
 * the slot rows. The game draws the title before the items, so items sit on top.
 *
 * <p>Coordinates are pixels from the top-left corner of the chest screen. Slot (row, col)
 * shows its item at x = 8 + 18 * col, y = 18 + 18 * row.
 */
public final class MenuCanvas {

    /** One stretch of the title: which font, which colour, which characters. */
    public record Segment(String font, int color, String text) {
    }

    public static final String HUD_FONT = HudFont.FONT;
    /** The game's normal font, used for the heading. */
    public static final String DEFAULT_FONT = "default";

    /** Left edge of slot column 0, including its one pixel border. */
    public static final int GRID_LEFT = 7;
    public static final int SLOT = 18;
    /** Where text starts on a row whose first slot holds an icon. */
    public static final int TEXT_AFTER_ICON = GRID_LEFT + SLOT + 3;
    /** Right edge for right-aligned text on a full row. */
    public static final int ROW_TEXT_RIGHT = GRID_LEFT + 9 * SLOT - 4;

    private static final int WHITE = 0xFFFFFF;

    private final HudFont font;
    private final List<Segment> segments = new ArrayList<>();
    /** Where the next glyph will be drawn. The game starts the title at x = 8. */
    private int x = HudFont.TITLE_X;

    public MenuCanvas(HudFont font, char background) {
        this.font = font;
        put(HUD_FONT, WHITE, 0, String.valueOf(background), font.advance(background));
    }

    public static String rowFont(int row) {
        return "row" + row;
    }

    /** A plate glyph with its left edge on the given slot column. */
    public MenuCanvas plate(int row, int col, char plate, int color) {
        put(rowFont(row), color, GRID_LEFT + col * SLOT, String.valueOf(plate), font.advance(plate));
        return this;
    }

    public MenuCanvas text(int row, int left, String text, int color) {
        String clean = HudFont.printable(text);
        put(rowFont(row), color, left, clean, HudFont.textWidth(clean));
        return this;
    }

    public MenuCanvas textRight(int row, int right, String text, int color) {
        String clean = HudFont.printable(text);
        // The last letter is followed by a one pixel gap that should not count.
        return text(row, right - (HudFont.textWidth(clean) - 1), clean, color);
    }

    public MenuCanvas bar(int row, int left, int level, int color) {
        char glyph = HudFont.bar(level);
        put(rowFont(row), color, left, String.valueOf(glyph), font.advance(glyph));
        return this;
    }

    /** The heading, in the game's normal font. Must be the last thing added. */
    public List<Segment> finish(String heading, int color) {
        put(HUD_FONT, color, HudFont.TITLE_X, "", 0);
        segments.add(new Segment(DEFAULT_FONT, color, heading));
        return segments;
    }

    /** Moves the cursor to {@code left}, then draws {@code text}, which is {@code advance} pixels wide. */
    private void put(String fontName, int color, int left, String text, int advance) {
        String out = HudFont.spaces(left - x) + text;
        x = left + advance;
        if (out.isEmpty()) {
            return;
        }
        if (!segments.isEmpty()) {
            Segment last = segments.get(segments.size() - 1);
            if (last.font().equals(fontName) && last.color() == color) {
                segments.set(segments.size() - 1, new Segment(fontName, color, last.text() + out));
                return;
            }
        }
        segments.add(new Segment(fontName, color, out));
    }
}
