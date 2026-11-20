package com.eldor.speedrunimpostor.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    public static final String PREFIX = "<dark_gray>[<red>Impostor</red>]</dark_gray> ";

    private Text() {
    }

    /**
     * Parses MiniMessage. Extra arguments are name/value pairs inserted as plain text,
     * so player names and other dynamic values can never inject formatting.
     */
    public static Component mm(String message, String... placeholders) {
        if (placeholders.length == 0) {
            return MM.deserialize(message);
        }
        TagResolver.Builder builder = TagResolver.builder();
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            builder.resolver(Placeholder.unparsed(placeholders[i], placeholders[i + 1]));
        }
        return MM.deserialize(message, builder.build());
    }

    public static Component prefixed(String message, String... placeholders) {
        return mm(PREFIX + message, placeholders);
    }

    /** Formats seconds as m:ss. */
    public static String time(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    /** Rough human duration for body reports, so the exact kill time is not exposed. */
    public static String roughAgo(int seconds) {
        if (seconds < 45) {
            return "less than a minute ago";
        }
        int minutes = Math.max(1, Math.round(seconds / 60f));
        return "about " + minutes + (minutes == 1 ? " minute ago" : " minutes ago");
    }

    /** "dark_forest" -> "Dark Forest". */
    public static String pretty(String key) {
        StringBuilder out = new StringBuilder();
        for (String part : key.toLowerCase().split("[_ ]")) {
            if (part.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return out.toString();
    }
}
