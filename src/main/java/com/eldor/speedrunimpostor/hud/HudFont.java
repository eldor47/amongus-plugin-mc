package com.eldor.speedrunimpostor.hud;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The custom fonts the HUD strip and the menus are drawn with. Every icon, digit and
 * background piece is a glyph in a resource pack font; "space" glyphs move the cursor left or
 * right by an exact number of pixels so pieces can be layered on top of each other.
 *
 * <ul>
 *   <li>{@code speedrunimpostor:hud} holds the strip glyphs and the menu backgrounds.</li>
 *   <li>{@code speedrunimpostor:row0} to {@code row5} hold text and row plates shifted down
 *       so they land on one particular slot row of a chest menu.</li>
 * </ul>
 *
 * <p>Glyph widths are measured from the textures the same way the game client measures them,
 * so repainting a texture never needs a code change.
 */
public final class HudFont {

    public static final String NAMESPACE = "speedrunimpostor";
    public static final String FONT = "hud";
    /** Slot rows a chest menu can have, and so the number of row fonts. */
    public static final int MENU_ROWS = 6;

    /** One texture, cut into a grid of equally sized cells, one glyph per cell. */
    public enum Sheet {
        PANEL("panel", 13, 9, 1, 10, 0xE000, false),
        DIGITS("digits", 7, 6, 12, 1, 0xE010, false),
        ICONS("icons", 9, 7, 7, 1, 0xE020, false),
        BAR("bar", 5, 5, 1, 31, 0xE100, false),
        /** Menu backgrounds. A menu title starts 8 right and 6 down, so ascent 13 puts the top edge at 0. */
        GUI_6("gui_6", 222, 13, 1, 1, 0xE200, false),
        GUI_4("gui_4", 186, 13, 1, 1, 0xE201, false),
        /** Row plates. Only used through the row fonts; the ascent here is replaced per row. */
        PLATES("plates", 18, 0, 1, 4, 0xE300, true);

        public final String file;
        /** Cell height in pixels; glyphs are drawn at their natural size. */
        public final int height;
        /** Pixels above the text baseline. The default font uses 7, so a larger value sits higher. */
        public final int ascent;
        public final int columns;
        public final int rows;
        public final int firstChar;
        /** True for sheets that only exist in the row fonts. */
        public final boolean rowOnly;

        Sheet(String file, int height, int ascent, int columns, int rows, int firstChar, boolean rowOnly) {
            this.file = file;
            this.height = height;
            this.ascent = ascent;
            this.columns = columns;
            this.rows = rows;
            this.firstChar = firstChar;
            this.rowOnly = rowOnly;
        }

        public char at(int index) {
            return (char) (firstChar + index);
        }

        public String resource() {
            return "pack/textures/" + file + ".png";
        }
    }

    public static final char PANEL_LEFT = Sheet.PANEL.at(0);
    public static final char PANEL_RIGHT = Sheet.PANEL.at(1);
    /** Fill pieces are 1, 2, 4 ... 128 pixels wide. */
    private static final int PANEL_FILLS = 8;

    public static final char COLON = Sheet.DIGITS.at(10);
    public static final char TICK = Sheet.DIGITS.at(11);
    /** Every digit takes this much room, so a running timer does not shift from side to side. */
    private static final int DIGIT_WIDTH = 5;

    public static final char CLOCK = Sheet.ICONS.at(0);
    public static final char TASKS = Sheet.ICONS.at(1);
    public static final char CREW = Sheet.ICONS.at(2);
    public static final char KILL = Sheet.ICONS.at(3);
    public static final char SABOTAGE = Sheet.ICONS.at(4);
    public static final char GHOST = Sheet.ICONS.at(5);
    public static final char LOCK = Sheet.ICONS.at(6);

    public static final int BAR_LEVELS = Sheet.BAR.rows - 1;

    public static final char MENU_6 = Sheet.GUI_6.at(0);
    public static final char MENU_4 = Sheet.GUI_4.at(0);
    /** A plate under a whole menu row (9 slots), under half a row (4 slots), under one slot, and under a third of a row (3 slots). */
    public static final char PLATE_ROW = Sheet.PLATES.at(0);
    public static final char PLATE_CARD = Sheet.PLATES.at(1);
    public static final char PLATE_SLOT = Sheet.PLATES.at(2);
    public static final char PLATE_THIRD = Sheet.PLATES.at(3);

    private static final int SPACE_BITS = 9;
    private static final char SPACE_RIGHT = 0xF800;
    private static final char SPACE_LEFT = 0xF810;

    /** Space on each side of the content, inside the background panel. */
    private static final int PADDING = 4;
    private static final int WHITE = 0xFFFFFF;

    // ---- menu geometry (pixels from the top-left corner of a chest screen) ----
    /** Where the game starts drawing a menu title. */
    public static final int TITLE_X = 8;
    private static final int TITLE_Y = 6;
    /** The first slot row starts here; each row is 18 pixels high. */
    private static final int ROWS_TOP = 17;
    private static final int ROW_HEIGHT = 18;
    /** Offsets inside a slot row for the top of each kind of glyph. */
    private static final int PLATE_OFFSET = 0;
    private static final int TEXT_OFFSET = 5;
    private static final int BAR_OFFSET = 7;

    /**
     * Visible widths of the vanilla font for the characters ' ' to '~', measured from the game's
     * own ascii.png. The row fonts reuse that texture, so menu text matches the rest of the game.
     */
    private static final int[] ASCII_WIDTHS = {
            0, 1, 3, 5, 5, 5, 5, 1, 3, 3, 3, 5, 1, 5, 1, 5,
            5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 1, 1, 4, 5, 4, 5,
            6, 5, 5, 5, 5, 5, 5, 5, 5, 3, 5, 5, 5, 5, 5, 5,
            5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 3, 5, 3, 5, 5,
            2, 5, 5, 5, 5, 5, 4, 5, 5, 1, 5, 4, 2, 5, 5, 5,
            5, 5, 5, 5, 3, 5, 5, 5, 5, 5, 5, 3, 1, 3, 6
    };
    private static final int SPACE_WIDTH = 4;

    /** Glyph -> width of its visible pixels. */
    private final Map<Character, Integer> widths = new HashMap<>();

    private HudFont() {
    }

    /** Measures every glyph from the textures on the classpath. */
    public static HudFont load(ClassLoader loader) throws IOException {
        HudFont font = new HudFont();
        for (Sheet sheet : Sheet.values()) {
            try (InputStream in = loader.getResourceAsStream(sheet.resource())) {
                if (in == null) {
                    throw new IOException("Missing HUD texture " + sheet.resource());
                }
                BufferedImage image = ImageIO.read(in);
                if (image == null || image.getWidth() % sheet.columns != 0 || image.getHeight() != sheet.rows * sheet.height) {
                    throw new IOException("HUD texture " + sheet.resource() + " must hold " + sheet.columns + "x" + sheet.rows
                            + " cells that are " + sheet.height + " pixels high");
                }
                int cellWidth = image.getWidth() / sheet.columns;
                for (int row = 0; row < sheet.rows; row++) {
                    for (int column = 0; column < sheet.columns; column++) {
                        font.widths.put(sheet.at(row * sheet.columns + column),
                                visibleWidth(image, column * cellWidth, row * sheet.height, cellWidth, sheet.height));
                    }
                }
            }
        }
        return font;
    }

    /** Same rule as the client: up to and including the right-most column that is not fully transparent. */
    private static int visibleWidth(BufferedImage image, int left, int top, int width, int height) {
        for (int x = width - 1; x >= 0; x--) {
            for (int y = 0; y < height; y++) {
                if ((image.getRGB(left + x, top + y) >>> 24) != 0) {
                    return x + 1;
                }
            }
        }
        return 0;
    }

    public static char digit(int value) {
        return Sheet.DIGITS.at(value);
    }

    public static char bar(int level) {
        return Sheet.BAR.at(Math.max(0, Math.min(BAR_LEVELS, level)));
    }

    /** How far the cursor moves after this glyph: the client adds one pixel after every bitmap glyph. */
    public int advance(char glyph) {
        return widths.getOrDefault(glyph, 0) + 1;
    }

    // ------------------------------------------------------------------ plain text in menus

    /** Replaces anything the row fonts cannot draw. */
    public static String printable(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c >= ' ' && c <= '~' ? c : '?');
        }
        return out.toString();
    }

    /** Width in pixels of text drawn with a row font, including the gap after the last letter. */
    public static int textWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                width += SPACE_WIDTH;
            } else if (c > ' ' && c <= '~') {
                width += ASCII_WIDTHS[c - ' '] + 1;
            }
        }
        return width;
    }

    /** Shortens text with ".." until it fits. */
    public static String fit(String text, int maxWidth) {
        String clean = printable(text);
        if (textWidth(clean) <= maxWidth) {
            return clean;
        }
        while (clean.length() > 1 && textWidth(clean + "..") > maxWidth) {
            clean = clean.substring(0, clean.length() - 1).stripTrailing();
        }
        return clean + "..";
    }

    // ------------------------------------------------------------------ font files

    /**
     * Where the game's own letters sit in the strip: capitals share their top and bottom rows
     * with the digits (the DIGITS sheet, 7 high with ascent 6), so a role name lines up with the timer.
     */
    private static final int STRIP_TEXT_ASCENT = 6;

    /** The definition file for {@code speedrunimpostor:hud}. */
    public String json() {
        StringBuilder out = new StringBuilder("{\"providers\":[");
        spaceProvider(out, false);
        for (Sheet sheet : Sheet.values()) {
            if (!sheet.rowOnly) {
                bitmapProvider(out, NAMESPACE + ":font/" + sheet.file + ".png", sheet.height, sheet.ascent, sheetChars(sheet));
            }
        }
        bitmapProvider(out, "minecraft:font/ascii.png", 8, STRIP_TEXT_ASCENT, asciiRows());
        return out.append("]}").toString();
    }

    /** The game's own letters: its ascii.png is a 16x16 grid, of which only the printable ASCII cells are used. */
    private static List<String> asciiRows() {
        List<String> ascii = new ArrayList<>();
        for (int line = 0; line < 16; line++) {
            StringBuilder chars = new StringBuilder();
            for (int column = 0; column < 16; column++) {
                int code = line * 16 + column;
                chars.append(code > ' ' && code <= '~' ? (char) code : '\0');
            }
            ascii.add(chars.toString());
        }
        return ascii;
    }

    /** The definition file for {@code speedrunimpostor:row<n>}: text, plates and bars that land on slot row n. */
    public String rowJson(int row) {
        int top = ROWS_TOP + row * ROW_HEIGHT;
        StringBuilder out = new StringBuilder("{\"providers\":[");
        spaceProvider(out, true);
        bitmapProvider(out, NAMESPACE + ":font/" + Sheet.PLATES.file + ".png", Sheet.PLATES.height,
                ascentFor(top + PLATE_OFFSET), sheetChars(Sheet.PLATES));
        bitmapProvider(out, NAMESPACE + ":font/" + Sheet.BAR.file + ".png", Sheet.BAR.height,
                ascentFor(top + BAR_OFFSET), sheetChars(Sheet.BAR));
        bitmapProvider(out, "minecraft:font/ascii.png", 8, ascentFor(top + TEXT_OFFSET), asciiRows());
        return out.append("]}").toString();
    }

    /** The ascent that puts the top of a glyph this many pixels below the top of the menu. */
    private static int ascentFor(int top) {
        return TITLE_Y + 7 - top;
    }

    private static List<String> sheetChars(Sheet sheet) {
        List<String> rows = new ArrayList<>();
        for (int row = 0; row < sheet.rows; row++) {
            StringBuilder chars = new StringBuilder();
            for (int column = 0; column < sheet.columns; column++) {
                chars.append(sheet.at(row * sheet.columns + column));
            }
            rows.add(chars.toString());
        }
        return rows;
    }

    private static void spaceProvider(StringBuilder out, boolean withBlank) {
        out.append("{\"type\":\"space\",\"advances\":{");
        if (withBlank) {
            out.append("\" \":").append(SPACE_WIDTH).append(',');
        }
        for (int bit = 0; bit < SPACE_BITS; bit++) {
            out.append(bit == 0 ? "" : ",");
            out.append('"').append(escape((char) (SPACE_RIGHT + bit))).append("\":").append(1 << bit);
            out.append(",\"").append(escape((char) (SPACE_LEFT + bit))).append("\":").append(-(1 << bit));
        }
        out.append("}}");
    }

    private static void bitmapProvider(StringBuilder out, String file, int height, int ascent, List<String> chars) {
        out.append(",{\"type\":\"bitmap\",\"file\":\"").append(file).append('"');
        out.append(",\"height\":").append(height).append(",\"ascent\":").append(ascent).append(",\"chars\":[");
        for (int row = 0; row < chars.size(); row++) {
            out.append(row == 0 ? "\"" : ",\"");
            for (char c : chars.get(row).toCharArray()) {
                out.append(escape(c));
            }
            out.append('"');
        }
        out.append("]}");
    }

    private static String escape(char c) {
        return String.format("\\u%04X", (int) c);
    }

    // ------------------------------------------------------------------ the strip

    public Line line() {
        return new Line();
    }

    /** A stretch of glyphs in one colour. */
    public record Run(int color, String text) {
    }

    /** Builds one HUD line and keeps track of exactly how wide it is. */
    public final class Line {

        private final List<Run> runs = new ArrayList<>();
        private StringBuilder current = new StringBuilder();
        private int color = WHITE;
        private int width;

        private Line() {
        }

        public Line color(int rgb) {
            if (rgb != color) {
                flush();
                color = rgb;
            }
            return this;
        }

        public Line glyph(char glyph) {
            current.append(glyph);
            width += advance(glyph);
            return this;
        }

        /** Moves the cursor: right for positive values, left for negative ones. */
        public Line space(int pixels) {
            current.append(spaces(pixels));
            width += pixels;
            return this;
        }

        /** Digits and colons, e.g. "12:05". Other characters are skipped. */
        public Line number(String text) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= '0' && c <= '9') {
                    char glyph = digit(c - '0');
                    glyph(glyph);
                    space(DIGIT_WIDTH + 1 - advance(glyph));
                } else if (c == ':') {
                    glyph(COLON);
                }
            }
            return this;
        }

        /** Letters in the game's own font, e.g. a role name. A space moves on as the game's does. */
        public Line text(String text) {
            String clean = printable(text);
            for (int i = 0; i < clean.length(); i++) {
                char c = clean.charAt(i);
                if (c == ' ') {
                    space(SPACE_WIDTH);
                } else {
                    current.append(c);
                    width += ASCII_WIDTHS[c - ' '] + 1;
                }
            }
            return this;
        }

        public int width() {
            return width;
        }

        /** The finished line: a background panel with the content laid over it. */
        public List<Run> build() {
            flush();
            // Every glyph leaves a one pixel gap behind it; the last one counts towards the right padding.
            int panelWidth = Math.max(8, PADDING + width - 1 + PADDING);
            StringBuilder panel = new StringBuilder();
            panel.append(PANEL_LEFT).append(spaces(-1));
            int fill = panelWidth - widths.getOrDefault(PANEL_LEFT, 0) - widths.getOrDefault(PANEL_RIGHT, 0);
            for (int bit = PANEL_FILLS - 1; bit >= 0; bit--) {
                while (fill >= (1 << bit)) {
                    panel.append(Sheet.PANEL.at(2 + bit)).append(spaces(-1));
                    fill -= 1 << bit;
                }
            }
            panel.append(PANEL_RIGHT).append(spaces(-1));
            // Back to the left edge, then in by the padding.
            panel.append(spaces(-panelWidth + PADDING));

            List<Run> out = new ArrayList<>();
            out.add(new Run(WHITE, panel.toString()));
            out.addAll(runs);
            out.add(new Run(WHITE, spaces(panelWidth - PADDING - width)));
            return out;
        }

        private void flush() {
            if (current.length() > 0) {
                runs.add(new Run(color, current.toString()));
                current = new StringBuilder();
            }
        }
    }

    /** Glyphs that move the cursor by this many pixels. They exist in every font this class defines. */
    public static String spaces(int pixels) {
        StringBuilder out = new StringBuilder();
        char base = pixels < 0 ? SPACE_LEFT : SPACE_RIGHT;
        int left = Math.abs(pixels);
        int top = 1 << (SPACE_BITS - 1);
        while (left >= top) {
            out.append((char) (base + SPACE_BITS - 1));
            left -= top;
        }
        for (int bit = SPACE_BITS - 2; bit >= 0; bit--) {
            if ((left & (1 << bit)) != 0) {
                out.append((char) (base + bit));
            }
        }
        return out.toString();
    }
}
