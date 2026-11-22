package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.TaskManager.Intel;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The tablet's log of what the crew has learned this match: the clues that tasks earned, the
 * players who were cleared and the pointers to the next structure. It opens as a book, newest
 * entry first, so nothing has to be looked up in chat.
 */
public final class IntelBook {

    /** Roughly what fits on a page of a book without running off it. */
    private static final int PAGE_LETTERS = 170;

    private IntelBook() {
    }

    public static void open(SpeedrunImpostorPlugin plugin, Player player) {
        List<Intel> entries = plugin.tasks().intel();
        if (entries.isEmpty() && !plugin.game().isActive()) {
            player.sendMessage(Text.prefixed("<gray>There is no match in progress."));
            return;
        }
        List<Component> pages = new ArrayList<>();
        if (entries.isEmpty()) {
            pages.add(Component.text("No intel yet.\n\n", NamedTextColor.DARK_RED)
                    .append(Component.text("The crew earns it by finishing tasks and by completing the crew objectives. "
                            + "Everything it learns is kept here.", NamedTextColor.BLACK)));
        }
        Component page = Component.empty();
        int letters = 0;
        int now = plugin.game().elapsed();
        for (int i = entries.size() - 1; i >= 0; i--) {
            Intel entry = entries.get(i);
            String when = Text.roughAgo(Math.max(0, now - entry.at()));
            int size = when.length() + entry.text().length() + 3;
            if (letters > 0 && letters + size > PAGE_LETTERS) {
                pages.add(page);
                page = Component.empty();
                letters = 0;
            }
            page = page.append(Component.text(when + "\n", NamedTextColor.DARK_RED))
                    .append(Component.text(entry.text() + "\n\n", NamedTextColor.BLACK));
            letters += size;
        }
        if (letters > 0) {
            pages.add(page);
        }
        player.openBook(Book.book(Component.text("Intel"), Component.text(plugin.settings().tabletName), pages));
    }
}
