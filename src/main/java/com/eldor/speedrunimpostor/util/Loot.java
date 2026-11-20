package com.eldor.speedrunimpostor.util;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;

/**
 * One line of an item table in config.yml: {@code {item: ENDER_PEARL, min: 4, max: 8, weight: 20}}.
 * Optional extras: {@code potion: FIRE_RESISTANCE} for potion items, and {@code enchant: SOUL_SPEED}
 * for an enchantment at a random level, as the game's own piglin trades give it (on an enchanted
 * book it is stored in the book).
 */
public record Loot(Material material, PotionType potion, Enchantment enchant, int min, int max, int weight) {

    public ItemStack roll() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        ItemStack item = new ItemStack(material, min + random.nextInt(max - min + 1));
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        if (potion != null && meta instanceof PotionMeta potionMeta) {
            potionMeta.setBasePotionType(potion);
        }
        if (enchant != null) {
            int level = 1 + random.nextInt(Math.max(1, enchant.getMaxLevel()));
            if (meta instanceof EnchantmentStorageMeta book) {
                book.addStoredEnchant(enchant, level, true);
            } else {
                meta.addEnchant(enchant, level, true);
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    /** For lists shown to people: "Ender Pearl x4-8", "Enchanted Book (Soul Speed)". */
    public String label() {
        StringBuilder text = new StringBuilder(words(material.name()));
        if (potion != null) {
            text.append(" (").append(words(potion.name())).append(')');
        }
        if (enchant != null) {
            text.append(" (").append(words(enchant.getKey().getKey())).append(')');
        }
        if (max > 1) {
            text.append(" x").append(min == max ? String.valueOf(min) : min + "-" + max);
        }
        return text.toString();
    }

    private static String words(String name) {
        StringBuilder text = new StringBuilder();
        for (String word : name.toLowerCase(Locale.ROOT).split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            text.append(text.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return text.toString();
    }

    /** Reads one line, or returns null (after a warning that names the section) when it cannot be used. */
    public static Loot parse(Map<?, ?> row, String section, Logger log) {
        String name = String.valueOf(row.get("item")).toUpperCase(Locale.ROOT);
        Material material = Material.matchMaterial(name);
        if (material == null || !material.isItem()) {
            log.warning(section + ": unknown item '" + row.get("item") + "', line skipped.");
            return null;
        }
        PotionType potion = null;
        if (row.get("potion") != null) {
            try {
                potion = PotionType.valueOf(String.valueOf(row.get("potion")).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                log.warning(section + ": unknown potion '" + row.get("potion") + "', line skipped.");
                return null;
            }
        }
        Enchantment enchant = null;
        if (row.get("enchant") != null) {
            String key = String.valueOf(row.get("enchant")).toLowerCase(Locale.ROOT).trim();
            NamespacedKey id = key.matches("[a-z0-9_.-]+") ? NamespacedKey.minecraft(key) : null;
            enchant = id == null ? null : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(id);
            if (enchant == null) {
                log.warning(section + ": unknown enchantment '" + row.get("enchant") + "', line skipped.");
                return null;
            }
        }
        // "amount: 3" is shorthand for min and max both 3.
        int fixed = number(row.get("amount"), 1);
        int min = Math.max(1, number(row.get("min"), fixed));
        int max = Math.max(min, number(row.get("max"), min));
        int weight = number(row.get("weight"), 1);
        if (weight <= 0) {
            return null;
        }
        return new Loot(material, potion, enchant, min, Math.min(max, 64), weight);
    }

    /** Picks one line by weight. The table must not be empty. */
    public static Loot pick(List<Loot> table) {
        int total = 0;
        for (Loot loot : table) {
            total += loot.weight;
        }
        int roll = ThreadLocalRandom.current().nextInt(total);
        for (Loot loot : table) {
            roll -= loot.weight;
            if (roll < 0) {
                return loot;
            }
        }
        return table.get(table.size() - 1);
    }

    private static int number(Object value, int fallback) {
        return value instanceof Number n ? n.intValue() : fallback;
    }
}
