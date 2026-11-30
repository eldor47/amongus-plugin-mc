package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.gui.MenuCanvas.Segment;
import com.eldor.speedrunimpostor.hud.HudFont;

import java.util.List;

/**
 * Where everything goes in each menu. This class only knows about plain data, so the same
 * code places the artwork (here) and the clickable items (in the menu classes).
 */
public final class MenuLayouts {

    public static final int WHITE = 0xFFFFFF;
    public static final int SOFT = 0xC8CCDC;
    public static final int DIM = 0x8C8C9A;
    public static final int FAINT = 0x5A5E74;
    public static final int YELLOW = 0xFFD75E;
    public static final int RED = 0xFF5C5C;
    public static final int GREEN = 0x66E07A;
    public static final int AQUA = 0x5CD6FF;

    // ---- tasks menu: 6 rows ----
    public static final int TASK_ROWS = 3;
    public static final int CREW_ROW = 3;
    public static final int OBJECTIVE_ROW = 4;
    public static final int BUTTON_ROW = 5;
    /** Objectives are shown as single slots on the right of their row. */
    public static final int MAX_OBJECTIVES = 4;
    /** The two buttons on the last row each cover four slots. */
    public static final int LEFT_BUTTON_COL = 0;
    public static final int RIGHT_BUTTON_COL = 5;
    public static final int BUTTON_WIDTH = 4;

    /** A single slot between the two buttons: the emergency meeting bell. */
    public static final int MEETING_COL = 4;
    /** A single slot left of the objectives: the trip to the checkpoint. */
    public static final int CHECKPOINT_COL = 4;

    /** A single slot left of the checkpoint: the impostor's Morph ability. */
    public static final int MORPH_COL = 3;
    /** A single slot left of that: the button of a special role that has something to press. */
    public static final int ABILITY_COL = 2;
    /** The first slot of the objectives row: everyone's numbers for the match. */
    public static final int STATS_COL = 0;
    /** Beside it: the sites, where tasks are done. */
    public static final int SITES_COL = 1;

    // ---- sabotage menu: narrow cards, three to a row over the first five rows, a status line on the last ----
    public static final int SABOTAGE_CARDS = 18;
    public static final int SABOTAGE_STATUS_ROW = 5;

    // ---- confirmation screen: 4 rows ----
    public static final int CONFIRM_YES_ROW = 1;
    public static final int CONFIRM_NO_ROW = 2;

    // ---- compass screen: 4 rows. A question, one or two rows of tiles, and what it points to now ----
    public static final int COMPASS_TILE_ROW = 1;
    public static final int COMPASS_NOW_ROW = 3;
    /** With more kinds than this the screen is the plain grid of items. */
    public static final int COMPASS_MAX = 18;

    // ---- vote menu: 6 rows. Two columns of cards hold 12 names, three columns of narrower ones 15 ----
    public static final int VOTE_CARDS = 12;
    /** With more candidates than this the ballot is the plain grid of heads. */
    public static final int VOTE_MAX = 15;
    /** Slots a narrow card covers. Three of them fill a row. */
    public static final int VOTE_THIRD_WIDTH = 3;
    public static final int VOTE_SKIP_ROW = 5;
    public static final int VOTE_SKIP_COL = 4;

    private MenuLayouts() {
    }

    public static int slot(int row, int col) {
        return row * 9 + col;
    }

    /** One line of the personal task list. */
    public record TaskRow(String name, String progress, boolean done) {
    }

    /**
     * meetingColor, checkpointColor, morphColor, abilityColor, statsColor, sitesColor and seedColor
     * are the colours of those slots, or -1 when the menu has no such button. The vote for a new
     * seed has no column of its own: seedCol is the first that the role buttons leave free.
     */
    public record Tasks(boolean fake, List<TaskRow> rows, int crewDone, int crewTotal, boolean jammed,
                        int objectivesDone, int objectivesTotal, String leftButton, String rightButton, boolean rightDanger,
                        int meetingColor, int checkpointColor, int morphColor, int abilityColor, int statsColor,
                        int sitesColor, int seedColor, int seedCol) {
    }

    /** A button of the tablet: what it is (for the menu to find it again), its word and its colour. */
    public record Card(String key, String label, int color) {
    }

    /**
     * Where a card is: width slots from col, its icon in the first of them and label after it.
     * One slot wide it is the icon alone, which is what a card comes to when the room runs out.
     */
    public record Placed(Card card, int row, int col, int width, String label) {
        public boolean word() {
            return width > 1;
        }
    }

    /** From the left edge of the slot after a card's icon to its word. */
    private static final int WORD_GAP = 1;
    /** Kept clear between a word and the right edge of its card. */
    private static final int WORD_MARGIN = 3;

    /** The slots a card needs for its icon and this word: three, or four for a long one such as "Sabotage". */
    public static int cardSlots(String label) {
        int width = HudFont.textWidth(HudFont.printable(label)) - 1;
        return width <= (VOTE_THIRD_WIDTH - 1) * MenuCanvas.SLOT - WORD_GAP - WORD_MARGIN ? VOTE_THIRD_WIDTH : BUTTON_WIDTH;
    }

    /**
     * What is given up, in this order, while the cards do not fit their two rows: whose word goes
     * (the card is then its icon alone), then "My role" for "Role", then the vote for a new seed
     * altogether. The screens to look things up on go first, what a player acts with last.
     */
    private static final List<String[]> GIVEN_UP = List.of(
            new String[] {"seed", "icon"}, new String[] {"stats", "icon"}, new String[] {"sites", "icon"},
            new String[] {"travel", "icon"}, new String[] {"morph", "icon"}, new String[] {"role", "Role"},
            new String[] {"seed", "gone"}, new String[] {"ability", "icon"}, new String[] {"meeting", "icon"},
            new String[] {"right", "icon"}, new String[] {"role", "icon"});

    /** The row a card is on when there is the choice: the bottom one for these, as it always was, and the one above for the rest. */
    private static int bottomPull(String key) {
        return switch (key) {
            case "role" -> 8;
            case "right" -> 4;
            case "meeting" -> 2;
            default -> 0;
        };
    }

    /**
     * Places the tablet's buttons on its last two rows: each is its icon and its word, three
     * slots wide or four for a long word. A crewmate's five fit as they are. Somebody with more
     * (a role with a button, an impostor) keeps the words of what they act with, and the screens
     * to look things up on stand as their icons alone, as on the tablet of before.
     */
    public static List<Placed> place(List<Card> cards) {
        List<Card> left = new java.util.ArrayList<>(cards);
        java.util.Map<String, String> labels = new java.util.HashMap<>();
        for (Card card : cards) {
            labels.put(card.key(), card.label());
        }
        int step = 0;
        while (true) {
            int[] widths = new int[left.size()];
            for (int i = 0; i < widths.length; i++) {
                String label = labels.get(left.get(i).key());
                widths[i] = label == null ? 1 : cardSlots(label);
            }
            int bottom = rows(left, widths);
            if (bottom >= 0) {
                List<Placed> placed = new java.util.ArrayList<>();
                line(placed, left, widths, labels, bottom);
                return placed;
            }
            if (step >= GIVEN_UP.size()) {
                // Nine icons fit two rows, so this is never reached; an empty tablet is better than a loop.
                return List.of();
            }
            String[] next = GIVEN_UP.get(step++);
            switch (next[1]) {
                case "icon" -> labels.put(next[0], null);
                case "gone" -> left.removeIf(card -> card.key().equals(next[0]));
                default -> labels.computeIfPresent(next[0], (key, label) -> next[1]);
            }
        }
    }

    /**
     * Which cards go on the bottom row, as a set of bits, so that neither row is over nine
     * slots: of the ways there are, the one that has most cards on the row they belong on.
     * -1 when there is none.
     */
    private static int rows(List<Card> cards, int[] widths) {
        int best = -1;
        int bestScore = -1;
        for (int set = 0; set < 1 << cards.size(); set++) {
            int below = 0;
            int above = 0;
            int score = 0;
            for (int i = 0; i < widths.length; i++) {
                boolean bottom = (set & 1 << i) != 0;
                int pull = widths[i] > 1 ? bottomPull(cards.get(i).key()) : 0;
                if (bottom) {
                    below += widths[i];
                    score += pull;
                } else {
                    above += widths[i];
                    score += pull == 0 ? 1 : 0;
                }
            }
            if (below <= 9 && above <= 9 && score > bestScore) {
                best = set;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * The two rows: the words from the left in the order given, the bare icons at the
     * right. A row of words that leaves a slot over has its last word at the right edge, so
     * "My role" and "Meeting" stand apart as the two buttons of the last row always did.
     */
    private static void line(List<Placed> placed, List<Card> cards, int[] widths, java.util.Map<String, String> labels,
                             int bottom) {
        for (int row = OBJECTIVE_ROW; row <= BUTTON_ROW; row++) {
            List<Integer> here = new java.util.ArrayList<>();
            int used = 0;
            int icons = 0;
            for (int i = 0; i < widths.length; i++) {
                if (((bottom & 1 << i) != 0) == (row == BUTTON_ROW)) {
                    here.add(i);
                    used += widths[i];
                    icons += widths[i] == 1 ? 1 : 0;
                }
            }
            int wordsHere = here.size() - icons;
            int col = 0;
            int word = 0;
            for (int i : here) {
                if (widths[i] == 1) {
                    continue;
                }
                word++;
                if (icons == 0 && wordsHere > 1 && word == wordsHere) {
                    col = 9 - widths[i];
                }
                placed.add(new Placed(cards.get(i), row, col, widths[i], labels.get(cards.get(i).key())));
                col += widths[i];
            }
            col = 9 - icons;
            for (int i : here) {
                if (widths[i] == 1) {
                    placed.add(new Placed(cards.get(i), row, col++, 1, null));
                }
            }
        }
    }

    /**
     * The tablet with a word on every button: the tasks as ever, then one row for how the crew
     * is doing (its tasks and its goals), then the cards, each an icon and its word. Hovering a
     * goal's icon was the only way to learn what the four blocks were; here the row says
     * "Goals 1/4" and its tooltip lists them.
     */
    public static List<Segment> tasksLabelled(HudFont font, Tasks data, List<Placed> placed) {
        MenuCanvas canvas = new MenuCanvas(font, HudFont.MENU_6);
        taskRows(canvas, data);

        canvas.plate(CREW_ROW, 0, HudFont.PLATE_ROW, WHITE);
        int meterColor = data.jammed() ? RED : data.crewTotal() > 0 && data.crewDone() >= data.crewTotal() ? GREEN : AQUA;
        String count = data.jammed() ? "Jammed" : data.crewDone() + "/" + data.crewTotal();
        String goals = data.objectivesTotal() > 0 ? data.objectivesDone() + "/" + data.objectivesTotal() : "";
        int goalsLeft = goals.isEmpty() ? MenuCanvas.ROW_TEXT_RIGHT : MenuCanvas.ROW_TEXT_RIGHT - HudFont.textWidth("Goals " + goals);
        String word = MenuCanvas.TEXT_AFTER_ICON + HudFont.textWidth("Crew tasks " + count) + 6 <= goalsLeft ? "Crew tasks " : "Crew ";
        canvas.text(CREW_ROW, MenuCanvas.TEXT_AFTER_ICON, word, SOFT);
        canvas.text(CREW_ROW, MenuCanvas.TEXT_AFTER_ICON + HudFont.textWidth(word), count, meterColor);
        if (!goals.isEmpty()) {
            canvas.text(CREW_ROW, goalsLeft + 1, "Goals ", SOFT);
            canvas.textRight(CREW_ROW, MenuCanvas.ROW_TEXT_RIGHT, goals, data.objectivesDone() >= data.objectivesTotal() ? GREEN : AQUA);
        }

        for (Placed at : placed) {
            if (!at.word()) {
                canvas.plate(at.row(), at.col(), HudFont.PLATE_SLOT, at.card().color());
                continue;
            }
            canvas.plate(at.row(), at.col(), at.width() == BUTTON_WIDTH ? HudFont.PLATE_CARD : HudFont.PLATE_THIRD, at.card().color());
            canvas.text(at.row(), MenuCanvas.GRID_LEFT + (at.col() + 1) * MenuCanvas.SLOT + WORD_GAP,
                    HudFont.fit(at.label(), (at.width() - 1) * MenuCanvas.SLOT - WORD_GAP - WORD_MARGIN + 1), at.card().color());
        }
        return canvas.finish(data.fake() ? "Fake tasks" : "Tasks", data.fake() ? RED : WHITE);
    }

    public static List<Segment> tasks(HudFont font, Tasks data) {
        MenuCanvas canvas = new MenuCanvas(font, HudFont.MENU_6);
        taskRows(canvas, data);

        // Crew progress: label, bar, count.
        canvas.plate(CREW_ROW, 0, HudFont.PLATE_ROW, WHITE);
        canvas.text(CREW_ROW, MenuCanvas.TEXT_AFTER_ICON, "Crew tasks", SOFT);
        int level = data.crewTotal() <= 0 ? 0 : data.crewDone() * HudFont.BAR_LEVELS / data.crewTotal();
        if (data.crewDone() > 0) {
            level = Math.max(1, level);
        }
        int meterColor = data.jammed() ? RED : data.crewTotal() > 0 && data.crewDone() >= data.crewTotal() ? GREEN : AQUA;
        String count = data.jammed() ? "Jammed" : data.crewDone() + "/" + data.crewTotal();
        canvas.bar(CREW_ROW, MenuCanvas.ROW_TEXT_RIGHT - HudFont.textWidth(count) - 4 - 32, level, meterColor);
        canvas.textRight(CREW_ROW, MenuCanvas.ROW_TEXT_RIGHT, count, meterColor);

        // Crew objectives: label on the left, one slot per objective on the right.
        int shown = Math.min(MAX_OBJECTIVES, data.objectivesTotal());
        if (shown > 0) {
            // The stats slot, the sites slot, the Morph slot and the ability slot take the room the full word needs.
            int tiles = (data.statsColor() >= 0 ? 1 : 0) + (data.sitesColor() >= 0 ? 1 : 0);
            // The vote for a new seed is one more of them when it stands right beside them.
            boolean seedBeside = data.seedColor() >= 0 && data.seedCol() == tiles;
            if (seedBeside) {
                tiles++;
            }
            boolean stats = tiles > 0;
            String heading = stats || data.morphColor() >= 0 || data.abilityColor() >= 0 ? "Goals" : "Objectives";
            int headingLeft = MenuCanvas.GRID_LEFT + 4 + tiles * MenuCanvas.SLOT;
            String tally = data.objectivesDone() + "/" + data.objectivesTotal();
            int countLeft = headingLeft + HudFont.textWidth(heading) + 4;
            int firstSlot = data.abilityColor() >= 0 ? ABILITY_COL : data.morphColor() >= 0 ? MORPH_COL
                    : data.checkpointColor() >= 0 ? CHECKPOINT_COL : 9 - shown;
            if (data.seedColor() >= 0 && !seedBeside) {
                firstSlot = Math.min(firstSlot, data.seedCol());
            }
            int room = MenuCanvas.GRID_LEFT + firstSlot * MenuCanvas.SLOT - 1;
            // Beside the stats slot the word is only written where it does not run into the next slot.
            boolean written = !stats || countLeft - 4 <= room;
            if (written) {
                canvas.text(OBJECTIVE_ROW, headingLeft, heading, SOFT);
            }
            // With the checkpoint slot beside it there is only room for the count if it is short.
            if (written && countLeft + HudFont.textWidth(tally) <= room) {
                canvas.text(OBJECTIVE_ROW, countLeft, tally, data.objectivesDone() >= data.objectivesTotal() ? GREEN : AQUA);
            }
            for (int i = 0; i < shown; i++) {
                canvas.plate(OBJECTIVE_ROW, 9 - shown + i, HudFont.PLATE_SLOT, WHITE);
            }
        }

        if (data.statsColor() >= 0) {
            canvas.plate(OBJECTIVE_ROW, STATS_COL, HudFont.PLATE_SLOT, data.statsColor());
        }
        if (data.sitesColor() >= 0) {
            canvas.plate(OBJECTIVE_ROW, SITES_COL, HudFont.PLATE_SLOT, data.sitesColor());
        }
        if (data.seedColor() >= 0) {
            canvas.plate(OBJECTIVE_ROW, data.seedCol(), HudFont.PLATE_SLOT, data.seedColor());
        }
        if (data.checkpointColor() >= 0) {
            canvas.plate(OBJECTIVE_ROW, CHECKPOINT_COL, HudFont.PLATE_SLOT, data.checkpointColor());
        }
        if (data.morphColor() >= 0) {
            canvas.plate(OBJECTIVE_ROW, MORPH_COL, HudFont.PLATE_SLOT, data.morphColor());
        }
        if (data.abilityColor() >= 0) {
            canvas.plate(OBJECTIVE_ROW, ABILITY_COL, HudFont.PLATE_SLOT, data.abilityColor());
        }
        button(canvas, LEFT_BUTTON_COL, data.leftButton(), WHITE);
        if (data.meetingColor() >= 0) {
            canvas.plate(BUTTON_ROW, MEETING_COL, HudFont.PLATE_SLOT, data.meetingColor());
        }
        button(canvas, RIGHT_BUTTON_COL, data.rightButton(), data.rightDanger() ? RED : WHITE);
        return canvas.finish(data.fake() ? "Fake tasks" : "Tasks", data.fake() ? RED : WHITE);
    }

    /** The player's own tasks, one to a row. */
    private static void taskRows(MenuCanvas canvas, Tasks data) {
        for (int row = 0; row < TASK_ROWS; row++) {
            if (row >= data.rows().size()) {
                if (row == 0) {
                    canvas.text(row, MenuCanvas.GRID_LEFT + 4, "No task for you right now.", DIM);
                }
                continue;
            }
            TaskRow task = data.rows().get(row);
            canvas.plate(row, 0, HudFont.PLATE_ROW, task.done() ? GREEN : WHITE);
            // A finished task is marked by its green plate and tick, which leaves the whole row for its name.
            String progress = task.done() || task.progress() == null ? "" : task.progress();
            int room = MenuCanvas.ROW_TEXT_RIGHT - MenuCanvas.TEXT_AFTER_ICON - HudFont.textWidth(progress) - 3;
            canvas.text(row, MenuCanvas.TEXT_AFTER_ICON, HudFont.fit(task.name(), room), task.done() ? DIM : WHITE);
            if (!progress.isEmpty()) {
                canvas.textRight(row, MenuCanvas.ROW_TEXT_RIGHT, progress, AQUA);
            }
        }
    }

    private static void button(MenuCanvas canvas, int col, String label, int color) {
        if (label == null) {
            return;
        }
        canvas.plate(BUTTON_ROW, col, HudFont.PLATE_CARD, color);
        canvas.text(BUTTON_ROW, MenuCanvas.GRID_LEFT + (col + 1) * MenuCanvas.SLOT + 3,
                HudFont.fit(label, (BUTTON_WIDTH - 1) * MenuCanvas.SLOT - 7), color);
    }

    /** Vote cards fill left to right, top to bottom: card i sits on row i / 2, left half when i is even. */
    public static int voteRow(int card) {
        return card / 2;
    }

    public static int voteCol(int card) {
        return card % 2 == 0 ? 0 : 5;
    }

    /** With this few candidates each one gets a full row, so names are never cut short. */
    public static boolean voteAsList(int candidates) {
        return candidates <= VOTE_SKIP_ROW;
    }

    /** With more candidates than two columns hold, the cards are three to a row and show the name only. */
    public static boolean voteInThirds(int candidates) {
        return candidates > VOTE_CARDS;
    }

    /** Narrow cards fill left to right, top to bottom: card i sits on row i / 3. */
    public static int thirdRow(int card) {
        return card / 3;
    }

    public static int thirdCol(int card) {
        return card % 3 * VOTE_THIRD_WIDTH;
    }

    public static List<Segment> vote(HudFont font, List<String> names) {
        MenuCanvas canvas = new MenuCanvas(font, HudFont.MENU_6);
        if (voteInThirds(names.size())) {
            for (int card = 0; card < names.size() && card < VOTE_MAX; card++) {
                int row = thirdRow(card);
                int col = thirdCol(card);
                canvas.plate(row, col, HudFont.PLATE_THIRD, WHITE);
                canvas.text(row, MenuCanvas.GRID_LEFT + col * MenuCanvas.SLOT + 4,
                        HudFont.fit(names.get(card), VOTE_THIRD_WIDTH * MenuCanvas.SLOT - 7), WHITE);
            }
            canvas.plate(VOTE_SKIP_ROW, 0, HudFont.PLATE_ROW, WHITE);
            canvas.text(VOTE_SKIP_ROW, MenuCanvas.TEXT_AFTER_ICON, "Skip vote", SOFT);
            return canvas.finish("Who is the impostor?", RED);
        }
        if (voteAsList(names.size())) {
            for (int row = 0; row < names.size(); row++) {
                canvas.plate(row, 0, HudFont.PLATE_ROW, WHITE);
                canvas.text(row, MenuCanvas.TEXT_AFTER_ICON, names.get(row), WHITE);
            }
            canvas.plate(VOTE_SKIP_ROW, 0, HudFont.PLATE_ROW, WHITE);
            canvas.text(VOTE_SKIP_ROW, MenuCanvas.TEXT_AFTER_ICON, "Skip vote", SOFT);
            return canvas.finish("Who is the impostor?", RED);
        }
        for (int card = 0; card < names.size() && card < VOTE_CARDS; card++) {
            int row = voteRow(card);
            int col = voteCol(card);
            canvas.plate(row, col, HudFont.PLATE_CARD, WHITE);
            canvas.text(row, MenuCanvas.GRID_LEFT + (col + 1) * MenuCanvas.SLOT + 3,
                    HudFont.fit(names.get(card), (BUTTON_WIDTH - 1) * MenuCanvas.SLOT - 5), WHITE);
        }
        canvas.plate(VOTE_SKIP_ROW, VOTE_SKIP_COL, HudFont.PLATE_SLOT, WHITE);
        return canvas.finish("Who is the impostor?", RED);
    }

    /** One ability in the sabotage menu. Cards are placed like the narrow vote cards: card i on row i / 3. */
    public record AbilityCard(String label, int color, boolean usable) {
    }

    public static List<Segment> sabotage(HudFont font, List<AbilityCard> cards, String status, int statusColor) {
        MenuCanvas canvas = new MenuCanvas(font, HudFont.MENU_6);
        for (int card = 0; card < cards.size() && card < SABOTAGE_CARDS; card++) {
            AbilityCard ability = cards.get(card);
            int row = thirdRow(card);
            int col = thirdCol(card);
            canvas.plate(row, col, HudFont.PLATE_THIRD, ability.usable() ? RED : WHITE);
            canvas.text(row, MenuCanvas.GRID_LEFT + col * MenuCanvas.SLOT + 4,
                    HudFont.fit(ability.label(), VOTE_THIRD_WIDTH * MenuCanvas.SLOT - 7), ability.color());
        }
        // With more than fifteen the cards take the bottom row too, and what they all share goes in the heading.
        if (cards.size() <= 15) {
            canvas.text(SABOTAGE_STATUS_ROW, MenuCanvas.GRID_LEFT + 4,
                    HudFont.fit(status, MenuCanvas.ROW_TEXT_RIGHT - MenuCanvas.GRID_LEFT - 4), statusColor);
            return canvas.finish("Sabotage", RED);
        }
        return canvas.finish("Sabotage - " + status, statusColor);
    }

    /** One line of the game room's lectern: a preset, or the Jester. note stands at the right ("next match", "on"). */
    public record ModeRow(String label, String note, int noteColor, boolean selected) {
    }

    /** The lectern of the game room: a row for each preset, the chosen one in green, and the Jester's switch. */
    public static List<Segment> modes(HudFont font, List<ModeRow> rows) {
        MenuCanvas canvas = new MenuCanvas(font, rows.size() <= 4 ? HudFont.MENU_4 : HudFont.MENU_6);
        for (int row = 0; row < rows.size() && row < 6; row++) {
            ModeRow mode = rows.get(row);
            canvas.plate(row, 0, HudFont.PLATE_ROW, mode.selected() ? GREEN : WHITE);
            int room = MenuCanvas.ROW_TEXT_RIGHT - MenuCanvas.TEXT_AFTER_ICON - HudFont.textWidth(mode.note()) - 3;
            canvas.text(row, MenuCanvas.TEXT_AFTER_ICON, HudFont.fit(mode.label(), room), mode.selected() ? WHITE : SOFT);
            if (!mode.note().isEmpty()) {
                canvas.textRight(row, MenuCanvas.ROW_TEXT_RIGHT, mode.note(), mode.noteColor());
            }
        }
        return canvas.finish("The next match", AQUA);
    }

    /** Compass tiles fill left to right, nine to a row; this is the row of tile i, counted from the first row of tiles. */
    public static int compassRow(int tile) {
        return tile / 9;
    }

    /** Each row of tiles stands in the middle of the screen. */
    public static int compassCol(int tile, int tiles) {
        int inRow = Math.min(9, tiles - tile / 9 * 9);
        return (9 - inRow) / 2 + tile % 9;
    }

    /**
     * The structure compass: a tile for each kind of structure, in the colour given for it, and
     * under them the kind the compass is on and how far that is (far is null when distances are off).
     */
    public static List<Segment> compass(HudFont font, String heading, int[] colors, String now, String far) {
        MenuCanvas canvas = new MenuCanvas(font, HudFont.MENU_4);
        int room = MenuCanvas.ROW_TEXT_RIGHT - MenuCanvas.GRID_LEFT - 4;
        canvas.text(0, MenuCanvas.GRID_LEFT + 4, HudFont.fit("Point the compass to:", room), SOFT);
        for (int tile = 0; tile < colors.length; tile++) {
            canvas.plate(COMPASS_TILE_ROW + compassRow(tile), compassCol(tile, colors.length), HudFont.PLATE_SLOT, colors[tile]);
        }
        int farWidth = far == null ? 0 : HudFont.textWidth(HudFont.printable(far)) + 6;
        canvas.text(COMPASS_NOW_ROW, MenuCanvas.GRID_LEFT + 4, HudFont.fit("Now: " + now, room - farWidth), AQUA);
        if (far != null) {
            canvas.textRight(COMPASS_NOW_ROW, MenuCanvas.ROW_TEXT_RIGHT, far, WHITE);
        }
        return canvas.finish(heading, AQUA);
    }

    /** A yes / no question: one line of explanation, then a row for each answer and a footnote. */
    public static List<Segment> confirm(HudFont font, String heading, String question, String yes, String no, String note) {
        MenuCanvas canvas = new MenuCanvas(font, HudFont.MENU_4);
        int room = MenuCanvas.ROW_TEXT_RIGHT - MenuCanvas.GRID_LEFT - 4;
        canvas.text(0, MenuCanvas.GRID_LEFT + 4, HudFont.fit(question, room), SOFT);
        canvas.plate(CONFIRM_YES_ROW, 0, HudFont.PLATE_ROW, RED);
        canvas.text(CONFIRM_YES_ROW, MenuCanvas.TEXT_AFTER_ICON, yes, WHITE);
        canvas.plate(CONFIRM_NO_ROW, 0, HudFont.PLATE_ROW, WHITE);
        canvas.text(CONFIRM_NO_ROW, MenuCanvas.TEXT_AFTER_ICON, no, SOFT);
        if (note != null) {
            canvas.text(3, MenuCanvas.GRID_LEFT + 4, HudFont.fit(note, room), DIM);
        }
        return canvas.finish(heading, RED);
    }
}
