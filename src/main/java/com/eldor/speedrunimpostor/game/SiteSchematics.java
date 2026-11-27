package com.eldor.speedrunimpostor.game;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.hooks.WorldEditHook;
import com.eldor.speedrunimpostor.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The owner's own builds for the Depot, the Signal Fire, the Dig Site and the Bounty Den: WorldEdit
 * schematics in {@code plugins/SpeedrunImpostor/sites/<kind>}. A site of a kind whose folder has
 * one that can be used is pasted from it, picked at random; otherwise the plugin builds its own.
 *
 * <p>The block that does the work is found in the build: a barrel for the Depot, a campfire for
 * the Signal Fire, a barrel under the ground for the cache of the Dig Site. The layer the player
 * stood on when they copied it is laid level with the ground.
 */
final class SiteSchematics {

    /** The blocks a build is searched for. */
    static final List<Material> LOOK = List.of(Material.BARREL, Material.CAMPFIRE, Material.SOUL_CAMPFIRE);
    /** A build bigger than this across or higher than this is not used. */
    static final int WIDEST = 32;
    static final int HIGHEST = 40;

    /** What is put up: how big it is, where its blocks are, and how. */
    interface Paster {
        void paste(World world, int x, int y, int z) throws Exception;
    }

    static final class Plan {
        final String name;
        final int width;
        final int height;
        final int length;
        final int ground;
        final List<int[]> barrels;
        final List<int[]> fires;
        final Paster paster;

        private Plan(String name, int width, int height, int length, int ground, List<int[]> barrels, List<int[]> fires, Paster paster) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.length = length;
            this.ground = ground;
            this.barrels = barrels;
            this.fires = fires;
            this.paster = paster;
        }

        /** Half the wider side: how far the build reaches from its middle. */
        int extent() {
            return (Math.max(width, length) + 1) / 2;
        }
    }

    private record Read(long modified, Plan plan, String problem) {
    }

    private final SpeedrunImpostorPlugin plugin;
    private final File root;
    private final Map<String, Read> cache = new HashMap<>();
    private final Set<String> warned = new HashSet<>();
    private boolean enabled;

    SiteSchematics(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
        this.root = new File(plugin.getDataFolder(), "sites");
    }

    void load(YamlConfiguration file) {
        enabled = file.getBoolean("sites.schematics", true);
        warned.clear();
        cache.clear();
        if (!enabled) {
            return;
        }
        for (Sites.Kind kind : Sites.Kind.values()) {
            if (kind != Sites.Kind.PARKOUR) {
                new File(root, kind.configKey()).mkdirs();
            }
        }
        File note = new File(root, "how-to.txt");
        if (!note.exists()) {
            try {
                Files.writeString(note.toPath(), String.join(System.lineSeparator(),
                        "Your own sites for SpeedrunImpostor",
                        "",
                        "Put WorldEdit schematics (.schem) in the folder of a kind of site: depot, fire,",
                        "dig or den. A site of that kind is then pasted from one of them, picked at",
                        "random; with none there, the plugin builds its own. WorldEdit has to be on the",
                        "server for a schematic to be used. The Parkour House has its own folder,",
                        "plugins/SpeedrunImpostor/parkour.",
                        "",
                        "Build it, select all of it with the wand, stand on the ground the site stands on",
                        "and //copy: the layer you stood on is laid level with the ground, and anything",
                        "under it goes into the ground. Then //schem save <name>, and copy the file from",
                        "plugins/WorldEdit/schematics to the folder.",
                        "",
                        "  depot  needs a barrel. It is what players right-click to hand things in.",
                        "  fire   needs a campfire (or a soul campfire). It is put out when it is pasted.",
                        "  dig    needs a barrel under the ground: the cache. The blocks over it, three",
                        "         across, are what players dig through, and they come back afterwards.",
                        "  den    needs nothing. The bounty's mob appears near the middle, so leave",
                        "         room to stand there.",
                        "",
                        "At most " + WIDEST + " blocks across and " + HIGHEST + " high. /impostor schematics lists",
                        "the files and says which of them can be used.",
                        ""), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // The folders are what matters.
            }
        }
    }

    private static boolean worldEdit() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldEdit") || Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit");
    }

    private File[] files(Sites.Kind kind) {
        File[] files = new File(root, kind.configKey()).listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".schem") || lower.endsWith(".schematic");
        });
        if (files == null) {
            return new File[0];
        }
        Arrays.sort(files);
        return files;
    }

    /** Reads a file once for as long as it is not changed. */
    private Read read(Sites.Kind kind, File file) {
        String key = file.getAbsolutePath();
        Read known = cache.get(key);
        if (known != null && known.modified() == file.lastModified()) {
            return known;
        }
        Read result;
        try {
            WorldEditHook.Schematic schematic = WorldEditHook.read(file, LOOK);
            List<int[]> fires = new ArrayList<>(schematic.where(Material.CAMPFIRE));
            fires.addAll(schematic.where(Material.SOUL_CAMPFIRE));
            Plan plan = new Plan(schematic.name, schematic.width, schematic.height, schematic.length, schematic.ground,
                    List.copyOf(schematic.where(Material.BARREL)), List.copyOf(fires), schematic::paste);
            String problem = problem(kind, plan);
            result = new Read(file.lastModified(), problem == null ? plan : null, problem);
        } catch (Throwable problem) {
            result = new Read(file.lastModified(), null, "it could not be read: " + problem.getMessage());
        }
        cache.put(key, result);
        return result;
    }

    /** Why a build cannot be a site of this kind, or null when it can. */
    private static String problem(Sites.Kind kind, Plan plan) {
        if (plan.width > WIDEST || plan.length > WIDEST || plan.height > HIGHEST) {
            return "it is " + plan.width + " x " + plan.height + " x " + plan.length + " blocks; the most is " + WIDEST + " x " + HIGHEST + " x " + WIDEST + ".";
        }
        return switch (kind) {
            case DEPOT -> plan.barrels.stream().anyMatch(at -> at[1] >= plan.ground) ? null
                    : "it has no barrel on or over the ground, which is what players hand things in at.";
            case FIRE -> plan.fires.stream().anyMatch(at -> at[1] >= plan.ground) ? null
                    : "it has no campfire on or over the ground, which is what players light.";
            case DIG -> plan.barrels.stream().anyMatch(at -> at[1] < plan.ground) ? null
                    : "it has no barrel under the ground for the cache. Stand on the ground of the build when you //copy, so that"
                    + " the layers under your feet go into the ground, and bury a barrel there.";
            default -> null;
        };
    }

    /** A build for a site of this kind, picked at random from its folder; null for the plugin's own. */
    Plan pick(Sites.Kind kind) {
        if (!enabled || kind == Sites.Kind.PARKOUR) {
            return null;
        }
        File[] files = files(kind);
        if (files.length == 0) {
            return null;
        }
        if (!worldEdit()) {
            once("no-worldedit", "Sites: there are schematics in " + root.getPath() + ", but WorldEdit is not on the server, so they are not used.");
            return null;
        }
        List<Plan> usable = new ArrayList<>();
        for (File file : files) {
            Read read = read(kind, file);
            if (read.plan() != null) {
                usable.add(read.plan());
            } else {
                once(file.getAbsolutePath() + file.lastModified(), "Sites: " + kind.configKey() + "/" + file.getName() + " is not used: " + read.problem());
            }
        }
        return usable.isEmpty() ? null : usable.get(ThreadLocalRandom.current().nextInt(usable.size()));
    }

    void once(String key, String message) {
        if (warned.add(key)) {
            plugin.getLogger().warning(message);
        }
    }

    /** /impostor schematics: what each folder holds and what can be used. */
    void report(CommandSender sender) {
        if (!enabled) {
            sender.sendMessage(Text.prefixed("<gray>Sites from schematics are switched off (tasks.yml, sites.schematics)."));
            return;
        }
        boolean edit = worldEdit();
        sender.sendMessage(Text.prefixed("<gray>WorldEdit: " + (edit ? "<green>found" : "<red>not on the server") + "<gray>. Folders in <white><folder></white>:",
                "folder", root.getPath()));
        for (Sites.Kind kind : Sites.Kind.values()) {
            if (kind == Sites.Kind.PARKOUR) {
                continue;
            }
            File[] files = files(kind);
            if (files.length == 0) {
                sender.sendMessage(Text.mm("<gray>  " + kind.color + "<kind></white> <dark_gray>(" + kind.configKey() + ")<gray>: none, the plugin builds its own.",
                        "kind", kind.title));
                continue;
            }
            sender.sendMessage(Text.mm("<gray>  " + kind.color + "<kind> <dark_gray>(" + kind.configKey() + ")", "kind", kind.title));
            for (File file : files) {
                String state;
                if (!edit) {
                    state = "<yellow>not used: WorldEdit is not on the server";
                } else {
                    Read read = read(kind, file);
                    Plan plan = read.plan();
                    state = plan == null ? "<red>not used: " + read.problem()
                            : "<green>usable<gray>, " + plan.width + " x " + plan.height + " x " + plan.length + ", "
                            + (plan.ground == 0 ? "the lowest layer on the ground" : plan.ground + " layers in the ground");
                }
                sender.sendMessage(Text.mm("<gray>    <white><file></white> " + state, "file", file.getName()));
            }
        }
    }
}
