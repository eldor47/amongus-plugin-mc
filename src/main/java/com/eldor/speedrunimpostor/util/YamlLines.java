package com.eldor.speedrunimpostor.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Changes one value in a YAML file as text, so that everything else in it stays as the owner
 * wrote it: the comments, the order, the blank lines and the short {@code {a: b}} lists.
 * Writing the file back from a parsed copy, as Bukkit does, would lay all of that out anew.
 * <p>
 * Only plain values (a switch, a number, a word) can be set. A key that is not in the file
 * yet is added under its section, and a section that is missing too is added with it.
 */
public final class YamlLines {

    private static final Pattern KEY = Pattern.compile("^( *)([A-Za-z0-9_][A-Za-z0-9_-]*):(?=\\s|$)(.*)$");
    /** Words YAML reads as something other than a word when they stand unquoted. */
    private static final Set<String> RESERVED = Set.of("true", "false", "yes", "no", "on", "off", "y", "n", "null", "~");

    private YamlLines() {
    }

    /** One {@code key:} line of the file and the path it stands for. */
    private record KeyLine(int line, int indent, String path, String rest) {
    }

    /** How a value is written in the file. */
    public static String scalar(Object value) {
        if (value instanceof Boolean || value instanceof Integer || value instanceof Long) {
            return value.toString();
        }
        if (value instanceof Double d) {
            String s = BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
            return s.contains(".") ? s : s + ".0";
        }
        String s = String.valueOf(value);
        if (s.matches("[A-Za-z][A-Za-z0-9_-]*") && !RESERVED.contains(s.toLowerCase(Locale.ROOT))) {
            return s;
        }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * The text with the value at {@code path} set to {@code value}. Throws when the path names
     * a section or a list, or when the result would not read back as that value.
     */
    public static String set(String text, String path, Object value) {
        String newline = text.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>(Arrays.asList(text.replace("\r\n", "\n").split("\n", -1)));
        List<KeyLine> keys = scan(lines);
        String written = scalar(value);

        KeyLine at = find(keys, path);
        if (at != null) {
            if (keys.stream().anyMatch(k -> k.path.startsWith(path + "."))) {
                throw new IllegalStateException(path + " is a section, not a single value");
            }
            String raw = lines.get(at.line);
            int colon = at.indent + path.substring(path.lastIndexOf('.') + 1).length();
            int comment = commentStart(at.rest);
            String old = (comment < 0 ? at.rest : at.rest.substring(0, comment)).trim();
            if ((old.startsWith("{") && !old.equals("{}")) || (old.startsWith("[") && !old.equals("[]")) || old.startsWith("|") || old.startsWith(">")) {
                throw new IllegalStateException(path + " holds a list, not a single value");
            }
            StringBuilder line = new StringBuilder(raw.substring(0, colon + 1)).append(' ').append(written);
            if (comment >= 0) {
                // Keep the comment where it stood, so the column of comments stays straight.
                int column = colon + 1 + comment;
                line.append(" ".repeat(Math.max(1, column - line.length()))).append(at.rest.substring(comment));
            }
            lines.set(at.line, line.toString());
        } else {
            insert(lines, keys, path, written);
        }

        String result = String.join(newline, lines);
        check(result, path, value);
        return result;
    }

    /** Adds the key, and any sections it needs, at the end of the deepest section that is there. */
    private static void insert(List<String> lines, List<KeyLine> keys, String path, String written) {
        String[] parts = path.split("\\.");
        KeyLine parent = null;
        int have = 0;
        for (int n = parts.length - 1; n >= 1; n--) {
            KeyLine k = find(keys, String.join(".", Arrays.copyOf(parts, n)));
            if (k != null) {
                parent = k;
                have = n;
                break;
            }
        }
        int after;
        int indent;
        if (parent == null) {
            after = lines.size() - 1;
            while (after > 0 && lines.get(after).isBlank()) {
                after--;
            }
            indent = 0;
        } else {
            int comment = commentStart(parent.rest);
            String old = (comment < 0 ? parent.rest : parent.rest.substring(0, comment)).trim();
            if (old.equals("{}")) {
                // An empty section written as {}: it becomes a section with the key in it.
                String raw = lines.get(parent.line);
                int colon = parent.indent + parts[have - 1].length();
                lines.set(parent.line, raw.substring(0, colon + 1) + (comment < 0 ? "" : " " + parent.rest.substring(comment)));
            } else if (!old.isEmpty()) {
                throw new IllegalStateException(parent.path + " is a single value, not a section");
            }
            after = parent.line;
            for (int i = parent.line + 1; i < lines.size(); i++) {
                String raw = lines.get(i);
                String trimmed = raw.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (indentOf(raw) <= parent.indent) {
                    break;
                }
                after = i;
            }
            String prefix = parent.path + ".";
            indent = keys.stream()
                    .filter(k -> k.path.startsWith(prefix) && k.path.indexOf('.', prefix.length()) < 0)
                    .mapToInt(KeyLine::indent).findFirst().orElse(parent.indent + 2);
        }
        List<String> added = new ArrayList<>();
        for (int i = have; i < parts.length; i++) {
            String pad = " ".repeat(indent + 2 * (i - have));
            added.add(pad + parts[i] + ":" + (i == parts.length - 1 ? " " + written : ""));
        }
        lines.addAll(after + 1, added);
    }

    /** Reads the result back and makes sure the value came out as meant, before anything is saved. */
    private static void check(String text, String path, Object value) {
        YamlConfiguration read = new YamlConfiguration();
        try {
            read.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new IllegalStateException("the file would not read any more: " + e.getMessage());
        }
        Object got = read.get(path);
        boolean same = value instanceof Number n && got instanceof Number g
                ? n.doubleValue() == g.doubleValue()
                : Objects.equals(String.valueOf(value), String.valueOf(got));
        if (!same) {
            throw new IllegalStateException(path + " would read back as " + got + ", not " + value);
        }
    }

    private static KeyLine find(List<KeyLine> keys, String path) {
        for (KeyLine k : keys) {
            if (k.path.equals(path)) {
                return k;
            }
        }
        return null;
    }

    /** Every key of a mapping in the file, with its path. Lines inside lists and text blocks are left out. */
    private static List<KeyLine> scan(List<String> lines) {
        List<KeyLine> keys = new ArrayList<>();
        List<KeyLine> stack = new ArrayList<>();
        int listIndent = -1;
        int blockIndent = -1;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String trimmed = raw.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || raw.startsWith("\t")) {
                continue;
            }
            int indent = indentOf(raw);
            if (blockIndent >= 0) {
                if (indent > blockIndent) {
                    continue;
                }
                blockIndent = -1;
            }
            if (trimmed.startsWith("-")) {
                if (listIndent < 0 || indent < listIndent) {
                    listIndent = indent;
                }
                continue;
            }
            if (listIndent >= 0) {
                if (indent > listIndent) {
                    continue;
                }
                listIndent = -1;
            }
            Matcher m = KEY.matcher(raw);
            if (!m.matches()) {
                continue;
            }
            while (!stack.isEmpty() && stack.get(stack.size() - 1).indent >= indent) {
                stack.remove(stack.size() - 1);
            }
            String path = (stack.isEmpty() ? "" : stack.get(stack.size() - 1).path + ".") + m.group(2);
            KeyLine k = new KeyLine(i, indent, path, m.group(3));
            keys.add(k);
            stack.add(k);
            String value = m.group(3).strip();
            if (value.startsWith("|") || value.startsWith(">")) {
                blockIndent = indent;
            }
        }
        return keys;
    }

    /** Where a comment begins in the text after a colon, or -1: a # after a space and outside quotes. */
    private static int commentStart(String rest) {
        boolean single = false;
        boolean dbl = false;
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '\\' && dbl) {
                i++;
            } else if (c == '"' && !single) {
                dbl = !dbl;
            } else if (c == '\'' && !dbl) {
                single = !single;
            } else if (c == '#' && !single && !dbl && (i == 0 || Character.isWhitespace(rest.charAt(i - 1)))) {
                return i;
            }
        }
        return -1;
    }

    private static int indentOf(String raw) {
        int n = 0;
        while (n < raw.length() && raw.charAt(n) == ' ') {
            n++;
        }
        return n;
    }
}
