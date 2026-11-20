package com.eldor.speedrunimpostor.gui;

import com.eldor.speedrunimpostor.gui.MenuCanvas.Segment;
import com.eldor.speedrunimpostor.hud.HudFont;
import com.eldor.speedrunimpostor.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** Builds the items shown in menus, and turns a drawn menu into a title the client can show. */
public final class Icons {

    /** Item models that exist only in the resource pack. Each has a texture in pack/items. */
    public static final String BLANK = "blank";
    public static final String BOX_DONE = "box_done";
    public static final String CLIPBOARD = "clipboard";
    public static final String SKIP = "skip";
    public static final List<String> MODELS = List.of(BLANK, BOX_DONE, CLIPBOARD, SKIP);

    private Icons() {
    }

    /** A menu line: MiniMessage text without the italics item names and lore get by default. */
    public static Component line(String message, String... placeholders) {
        return Text.mm(message, placeholders).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> lines(String... messages) {
        List<Component> out = new ArrayList<>();
        for (String message : messages) {
            out.add(line(message));
        }
        return out;
    }

    /** An ordinary item with a name and description. */
    public static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.customName(name);
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    /**
     * An item drawn with one of the pack's own models. Players without the pack get
     * {@code fallback} instead, or nothing when it is null.
     */
    public static ItemStack custom(boolean hasPack, String model, Material fallback, Component name, List<Component> lore) {
        if (!hasPack) {
            return fallback == null ? null : item(fallback, name, lore);
        }
        ItemStack item = item(Material.PAPER, name, lore);
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(new NamespacedKey(HudFont.NAMESPACE, model));
        item.setItemMeta(meta);
        return item;
    }

    /** An invisible item, so a whole menu row shows the same tooltip and reacts to clicks. */
    public static ItemStack filler(boolean hasPack, Component name, List<Component> lore) {
        return custom(hasPack, BLANK, null, name, lore);
    }

    public static ItemStack glint(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    /** The menu title that paints a drawn menu on the client. */
    public static Component title(List<Segment> segments) {
        TextComponent.Builder out = Component.text();
        for (Segment segment : segments) {
            Key font = segment.font().equals(MenuCanvas.DEFAULT_FONT) ? Style.DEFAULT_FONT : Key.key(HudFont.NAMESPACE, segment.font());
            out.append(Component.text(segment.text(), Style.style(TextColor.color(segment.color())).font(font)));
        }
        return out.build();
    }
}
