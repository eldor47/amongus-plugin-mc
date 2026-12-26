package com.eldor.speedrunimpostor.hud;

import com.eldor.speedrunimpostor.Settings;
import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.gui.Icons;
import com.eldor.speedrunimpostor.gui.Tablet;
import com.eldor.speedrunimpostor.util.Text;
import com.sun.net.httpserver.HttpServer;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the HUD resource pack, hands it to players and remembers who has it loaded.
 *
 * <p>The pack is assembled from the textures inside the plugin jar every time the plugin
 * starts and is also written to {@code plugins/SpeedrunImpostor/hud-pack.zip}. By default
 * the plugin serves it from a small built-in web server; set {@code resource-pack.url}
 * to host that file somewhere else instead.
 */
public final class HudPack implements Listener {

    /** The resource pack format of Minecraft 26.3. */
    private static final int PACK_FORMAT = 97;
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("speedrunimpostor:hud".getBytes(StandardCharsets.UTF_8));
    private static final String FILE_NAME = "hud-pack.zip";
    /** Folder beside the config where the server owner can put sound files of their own. */
    private static final String SOUND_FOLDER = "sounds";
    /** Folder beside the config for resource packs of the owner's own, handed out along with the plugin's. */
    private static final String EXTRA_FOLDER = "packs";
    /** The game takes no server pack larger than this. */
    private static final long EXTRA_LIMIT = 250L * 1024 * 1024;

    /** A resource pack of the owner's: the name it is asked for by, what it holds, and its checksum. */
    private record Extra(String name, byte[] zip, String sha1) {
        /** What the game knows the pack by. The checksum is part of it, so a changed pack is a new one. */
        UUID id() {
            return UUID.nameUUIDFromBytes(("speedrunimpostor:extra:" + name + ":" + sha1).getBytes(StandardCharsets.UTF_8));
        }
    }
    /** The HUD text rides on a blue boss bar, so the pack makes that bar invisible. */
    private static final String HIDDEN_BAR = "blue";

    private final SpeedrunImpostorPlugin plugin;
    private final Set<UUID> loaded = ConcurrentHashMap.newKeySet();
    private HudFont font;
    /** The sound effects the pack that was built carries, by file name. */
    private Set<String> sounds = Set.of();
    private byte[] zip;
    private String sha1;
    /** The owner's packs from the packs folder, by the name they are asked for by. */
    private final Map<String, Extra> extras = new TreeMap<>();
    private HttpServer server;
    /** A thread for each download: without it they are served one after another, and one slow player holds up the rest. */
    private ExecutorService downloads;
    private boolean warnedNoHost;

    public HudPack(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        Settings settings = plugin.settings();
        try {
            font = HudFont.load(plugin.getClass().getClassLoader());
            zip = build();
            sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
            Files.createDirectories(plugin.getDataFolder().toPath());
            Files.write(plugin.getDataFolder().toPath().resolve(FILE_NAME), zip);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not build the HUD resource pack. The HUD will use plain text instead.", e);
            font = null;
            zip = null;
            return;
        }
        if (!settings.packEnabled) {
            return;
        }
        loadExtras();
        if (!settings.packUrl.isBlank()) {
            plugin.getLogger().info("HUD resource pack: players download it from " + settings.packUrl
                    + " (upload plugins/SpeedrunImpostor/" + FILE_NAME + " there whenever the plugin is updated).");
            if (!extras.isEmpty()) {
                plugin.getLogger().warning("Resource packs in the " + EXTRA_FOLDER + " folder are only handed out by the plugin's own pack server:"
                        + " with resource-pack.url set they are not sent. Host them yourself, or empty resource-pack.url.");
                extras.clear();
            }
            return;
        }
        try {
            server = HttpServer.create(new InetSocketAddress(settings.packPort), 0);
            server.createContext("/", exchange -> {
                try (exchange) {
                    boolean head = exchange.getRequestMethod().equalsIgnoreCase("HEAD");
                    if (!head && !exchange.getRequestMethod().equalsIgnoreCase("GET")) {
                        exchange.sendResponseHeaders(405, -1);
                    } else if (!exchange.getRequestURI().getPath().endsWith(".zip")) {
                        exchange.sendResponseHeaders(404, -1);
                    } else {
                        // From here come the HUD's pack, the one with the players' faces, and the owner's own.
                        String path = exchange.getRequestURI().getPath();
                        Extra extra = path.startsWith("/extra/") ? extras.get(path.substring(path.lastIndexOf('/') + 1)) : null;
                        byte[] pack = path.startsWith("/extra/") ? (extra == null ? null : extra.zip())
                                : path.contains("-faces-") ? plugin.faces().zip() : zip;
                        if (pack == null) {
                            exchange.sendResponseHeaders(404, -1);
                            return;
                        }
                        exchange.getResponseHeaders().set("Content-Type", "application/zip");
                        if (head) {
                            exchange.getResponseHeaders().set("Content-Length", String.valueOf(pack.length));
                            exchange.sendResponseHeaders(200, -1);
                        } else {
                            exchange.sendResponseHeaders(200, pack.length);
                            try (OutputStream body = exchange.getResponseBody()) {
                                body.write(pack);
                            }
                        }
                    }
                }
            });
            downloads = Executors.newVirtualThreadPerTaskExecutor();
            server.setExecutor(downloads);
            server.start();
            plugin.getLogger().info("HUD resource pack: serving it to players on port " + settings.packPort + ".");
        } catch (IOException | LinkageError e) {
            server = null;
            plugin.getLogger().warning("Could not start the resource pack web server on port " + settings.packPort + " (" + e
                    + "). The HUD will use plain text. Change resource-pack.port or set resource-pack.url.");
        }
    }

    public void disable() {
        if (server != null) {
            server.stop(0);
            server = null;
            // Not waited for: whoever is still downloading was cut off by the stop.
            downloads.shutdownNow();
        }
        loaded.clear();
        extras.clear();
    }

    /**
     * Reads the owner's resource packs: every .zip in plugins/SpeedrunImpostor/packs. They are
     * handed out by the plugin's pack server together with its own, so a pack that came with a
     * map needs no place on the internet to be downloaded from.
     */
    private void loadExtras() {
        extras.clear();
        Path folder = plugin.getDataFolder().toPath().resolve(EXTRA_FOLDER);
        try {
            Files.createDirectories(folder);
            Path note = folder.resolve("README.txt");
            if (!Files.exists(note)) {
                Files.writeString(note, "Resource packs put in this folder as .zip files are sent to every player together with\n"
                        + "the plugin's own pack, from the plugin's pack server (resource-pack.port). Nothing has to\n"
                        + "be uploaded anywhere. Restart the server after adding, changing or removing one.\n"
                        + "A pack must have pack.mcmeta at the top of the zip, not inside a folder.\n");
            }
            try (java.util.stream.Stream<Path> files = Files.list(folder)) {
                for (Path file : files.sorted().toList()) {
                    String name = file.getFileName().toString();
                    if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") || !Files.isRegularFile(file)) {
                        continue;
                    }
                    if (Files.size(file) > EXTRA_LIMIT) {
                        plugin.getLogger().warning("Resource pack " + name + " is larger than 250 MB, which the game does not accept. It is left out.");
                        continue;
                    }
                    byte[] bytes = Files.readAllBytes(file);
                    if (!hasPackFile(bytes)) {
                        plugin.getLogger().warning("Resource pack " + name + " has no pack.mcmeta at the top of the zip, so the game would refuse it."
                                + " It is left out. (Zip the contents of the pack's folder, not the folder itself.)");
                        continue;
                    }
                    // The name is part of an address: letters, digits, dots, dashes and underscores only.
                    String safe = name.substring(0, name.length() - 4).replaceAll("[^A-Za-z0-9._-]", "_") + ".zip";
                    extras.put(safe, new Extra(safe, bytes, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes))));
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not read the resource packs in the " + EXTRA_FOLDER + " folder.", e);
        }
        if (!extras.isEmpty()) {
            plugin.getLogger().info("Resource packs from the " + EXTRA_FOLDER + " folder, sent along with the plugin's own: " + String.join(", ", extras.keySet()) + ".");
        }
    }

    private static boolean hasPackFile(byte[] bytes) {
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                if (entry.getName().equals("pack.mcmeta")) {
                    return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    /** Null when the textures could not be read. */
    public HudFont font() {
        return font;
    }

    /** True when this player has the HUD pack loaded, so glyphs will show up for them. */
    public boolean has(Player player) {
        return font != null && loaded.contains(player.getUniqueId());
    }

    /** True when this player has the pack loaded and it carries this sound effect. */
    public boolean hasSound(Player player, String name) {
        return sounds.contains(name) && loaded.contains(player.getUniqueId());
    }

    /** Offers the pack to a player. Does nothing when packs are switched off or cannot be delivered. */
    public void send(Player player) {
        Settings settings = plugin.settings();
        if (zip == null || !settings.packEnabled) {
            return;
        }
        String url = settings.packUrl;
        if (url.isBlank()) {
            if (server == null) {
                return;
            }
            String host = hostFor(player);
            if (host == null) {
                if (!warnedNoHost) {
                    warnedNoHost = true;
                    plugin.getLogger().warning("Could not work out which address " + player.getName()
                            + " connected to, so the HUD resource pack was not sent. Set resource-pack.host in config.yml.");
                }
                return;
            }
            url = "http://" + host + ":" + settings.packPort + "/speedrunimpostor-hud.zip";
        }
        try {
            java.util.List<ResourcePackInfo> packs = new java.util.ArrayList<>();
            // The owner's own packs first, so that the plugin's pack has the last word where both
            // have the same file: the game puts a later pack over an earlier one.
            String address = address(player);
            if (address != null) {
                for (Extra extra : extras.values()) {
                    // The checksum is in the address and in the id, so a changed pack is fetched anew.
                    packs.add(ResourcePackInfo.resourcePackInfo(extra.id(),
                            URI.create(address + "/extra/" + extra.sha1().substring(0, 12) + "/" + extra.name()), extra.sha1()));
                }
            }
            packs.add(ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(url), sha1));
            // Together with the faces for the locator bar, so that the game loads its packs once.
            ResourcePackInfo faces = plugin.faces().info(player);
            if (faces != null) {
                packs.add(faces);
            }
            player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(packs)
                    .replace(false)
                    .required(settings.packRequired)
                    .prompt(Text.mm(settings.packPrompt))
                    .build());
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("The HUD resource pack address is not valid: " + url);
        }
    }

    /** True when the plugin hands its packs out itself. */
    public boolean serving() {
        return server != null;
    }

    /** Where this player reaches the plugin's pack server ("http://host:port"), or null. */
    public String address(Player player) {
        String host = server == null ? null : hostFor(player);
        return host == null ? null : "http://" + host + ":" + plugin.settings().packPort;
    }

    /** The address the player typed into their server list, which is also where they can reach the pack. */
    private String hostFor(Player player) {
        String host = plugin.settings().packHost;
        if (host.isBlank()) {
            InetSocketAddress address = player.getVirtualHost();
            host = address != null ? address.getHostString() : "";
            int extra = host.indexOf('\0');
            if (extra >= 0) {
                host = host.substring(0, extra);
            }
            while (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
        }
        if (host.isBlank() || !host.matches("[A-Za-z0-9.:\\[\\]_-]+")) {
            return null;
        }
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return host;
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        for (Extra extra : extras.values()) {
            if (extra.id().equals(event.getID())) {
                ownPackStatus(event.getPlayer(), extra, event.getStatus());
                return;
            }
        }
        if (!PACK_ID.equals(event.getID())) {
            return;
        }
        Player player = event.getPlayer();
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded.add(player.getUniqueId());
            case ACCEPTED, DOWNLOADED -> {
                return;
            }
            case DECLINED -> {
                loaded.remove(player.getUniqueId());
                player.sendMessage(Text.prefixed("<gray>You turned down the HUD resource pack, so the HUD shows as plain text. "
                        + "To get it, set this server's <white>Server Resource Packs<gray> option to <white>Enabled<gray> and rejoin."));
            }
            default -> {
                loaded.remove(player.getUniqueId());
                plugin.getLogger().warning("HUD resource pack for " + player.getName() + ": " + event.getStatus()
                        + ". They will see the plain text HUD.");
            }
        }
        // The event can arrive off the main thread; redraw the HUD from the server thread.
        Bukkit.getScheduler().runTask(plugin, () -> plugin.hud().update());
    }

    /** What a player's game did with one of the owner's packs: the console says it, so that a pack that does not show can be traced. */
    private void ownPackStatus(Player player, Extra extra, PlayerResourcePackStatusEvent.Status status) {
        String what = "Resource pack " + extra.name() + " for " + player.getName() + ": ";
        switch (status) {
            case ACCEPTED, DOWNLOADED -> {
            }
            case SUCCESSFULLY_LOADED -> plugin.getLogger().info(what + "loaded.");
            case DECLINED -> plugin.getLogger().info(what + "turned down by the player (their Server Resource Packs option is on Disabled, or they answered No).");
            case FAILED_DOWNLOAD -> plugin.getLogger().warning(what + "their game could not download it from " + address(player)
                    + ". Is port " + plugin.settings().packPort + " (resource-pack.port) open on this host, and is resource-pack.host right?");
            case FAILED_RELOAD -> plugin.getLogger().warning(what + "downloaded, but their game could not load it. Something in the pack is not valid"
                    + " for this version of the game; the player's own game log (latest.log) names the file.");
            default -> plugin.getLogger().warning(what + status + ".");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
    }

    /** Assembles the pack. Entries are sorted and carry a fixed date so the same jar always gives the same file. */
    private byte[] build() throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        files.put("pack.mcmeta", ("{\"pack\":{\"description\":\"SpeedrunImpostor HUD\",\"min_format\":" + PACK_FORMAT
                + ",\"max_format\":" + PACK_FORMAT + "}}").getBytes(StandardCharsets.UTF_8));
        files.put("assets/" + HudFont.NAMESPACE + "/font/" + HudFont.FONT + ".json", font.json().getBytes(StandardCharsets.UTF_8));
        for (HudFont.Sheet sheet : HudFont.Sheet.values()) {
            files.put("assets/" + HudFont.NAMESPACE + "/textures/font/" + sheet.file + ".png", resource(sheet.resource()));
        }
        for (int row = 0; row < HudFont.MENU_ROWS; row++) {
            files.put("assets/" + HudFont.NAMESPACE + "/font/row" + row + ".json", font.rowJson(row).getBytes(StandardCharsets.UTF_8));
        }

        // Menu icons: items that only exist in this pack, picked with the item_model component.
        for (String model : Icons.MODELS) {
            itemModel(files, model);
            files.put("assets/" + HudFont.NAMESPACE + "/items/" + model + ".json",
                    ("{\"model\":" + modelRef(HudFont.NAMESPACE + ":item/" + model) + "}").getBytes(StandardCharsets.UTF_8));
        }
        // The tablet: the vanilla item it is built on switches to the pack's model when the tablet flag is set.
        String base = Tablet.BASE.getKey().getKey();
        itemModel(files, "tablet");
        files.put("assets/minecraft/items/" + base + ".json", ("{\"model\":{\"type\":\"minecraft:select\","
                + "\"property\":\"minecraft:custom_model_data\",\"cases\":[{\"when\":\"" + Tablet.MODEL_FLAG + "\",\"model\":"
                + modelRef(HudFont.NAMESPACE + ":item/tablet") + "}],\"fallback\":" + modelRef("minecraft:item/" + base) + "}}")
                .getBytes(StandardCharsets.UTF_8));

        // Sound effects: whatever the server owner has put in the plugin's sounds folder.
        Set<String> found = new TreeSet<>();
        if (plugin.settings().packSounds) {
            Path folder = plugin.getDataFolder().toPath().resolve(SOUND_FOLDER);
            describeSoundFolder(folder);
            StringBuilder index = new StringBuilder("{");
            for (String name : Sfx.FILES.keySet()) {
                byte[] sound = sound(folder, name);
                if (sound == null) {
                    continue;
                }
                found.add(name);
                files.put("assets/" + HudFont.NAMESPACE + "/sounds/" + name + ".ogg", sound);
                index.append(index.length() > 1 ? "," : "").append('"').append(name).append("\":{\"sounds\":[\"")
                        .append(HudFont.NAMESPACE).append(':').append(name).append("\"]}");
            }
            if (!found.isEmpty()) {
                files.put("assets/" + HudFont.NAMESPACE + "/sounds.json", index.append('}').toString().getBytes(StandardCharsets.UTF_8));
                plugin.getLogger().info("Sound effects from the " + SOUND_FOLDER + " folder: " + String.join(", ", found) + ".");
            }
        }
        sounds = found;

        byte[] blank = resource("pack/textures/blank_bar.png");
        files.put("assets/minecraft/textures/gui/sprites/boss_bar/" + HIDDEN_BAR + "_background.png", blank);
        files.put("assets/minecraft/textures/gui/sprites/boss_bar/" + HIDDEN_BAR + "_progress.png", blank);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                ZipEntry entry = new ZipEntry(file.getKey());
                entry.setTime(946684800000L); // fixed date: 2000-01-01
                out.putNextEntry(entry);
                out.write(file.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** The owner's file for one sound effect, or null when there is none that can be used. */
    private byte[] sound(Path folder, String name) {
        Path own = folder.resolve(name + ".ogg");
        if (!Files.isRegularFile(own)) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(own);
            // Every Ogg file starts with these four letters; the game cannot play anything else.
            if (bytes.length > 4 && bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S') {
                return bytes;
            }
            plugin.getLogger().warning(SOUND_FOLDER + "/" + name + ".ogg is not an Ogg Vorbis file, so the ordinary Minecraft sound "
                    + "is used. Convert it to .ogg (Vorbis); renaming an mp3 or wav does not work.");
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read " + own + " (" + e + "). The ordinary Minecraft sound is used.");
        }
        return null;
    }

    /** Creates the sounds folder with a note that lists the names it understands. */
    private void describeSoundFolder(Path folder) {
        try {
            Files.createDirectories(folder);
            StringBuilder note = new StringBuilder("Put your own sound effects here. The plugin has none of its own: a moment\n"
                    + "without a file here plays an ordinary Minecraft sound.\n\n"
                    + "Each file must be an Ogg Vorbis file (.ogg) with one of these names:\n\n");
            for (Map.Entry<String, String> sound : Sfx.FILES.entrySet()) {
                note.append(String.format("  %-14s %s%n", sound.getKey() + ".ogg", sound.getValue()));
            }
            note.append("\nRestart the server afterwards. Players get the new pack the next time they join,\n"
                    + "and only players who accept the pack hear these files.\n");
            Files.writeString(folder.resolve("README.txt"), note.toString());
        } catch (IOException e) {
            plugin.getLogger().warning("Could not prepare the " + SOUND_FOLDER + " folder: " + e);
        }
    }

    /** Adds the flat model and texture for one pack item. */
    private void itemModel(Map<String, byte[]> files, String name) throws IOException {
        files.put("assets/" + HudFont.NAMESPACE + "/textures/item/" + name + ".png", resource("pack/items/" + name + ".png"));
        files.put("assets/" + HudFont.NAMESPACE + "/models/item/" + name + ".json", ("{\"parent\":\"minecraft:item/generated\","
                + "\"textures\":{\"layer0\":\"" + HudFont.NAMESPACE + ":item/" + name + "\"}}").getBytes(StandardCharsets.UTF_8));
    }

    private static String modelRef(String model) {
        return "{\"type\":\"minecraft:model\",\"model\":\"" + model + "\"}";
    }

    private byte[] resource(String path) throws IOException {
        try (InputStream in = plugin.getResource(path)) {
            if (in == null) {
                throw new IOException("Missing resource " + path);
            }
            return in.readAllBytes();
        }
    }
}
