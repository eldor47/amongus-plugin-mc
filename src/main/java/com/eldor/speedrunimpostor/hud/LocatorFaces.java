package com.eldor.speedrunimpostor.hud;

import com.eldor.speedrunimpostor.SpeedrunImpostorPlugin;
import com.eldor.speedrunimpostor.game.PlayerData;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.scheduler.BukkitTask;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The players' faces on the locator bar, in place of its coloured dots.
 *
 * <p>The bar draws each player with a "waypoint style", a picture from a resource pack, tinted
 * with a colour. A pack cannot look a skin up, so the faces are put into a pack of their own:
 * the server fetches a player's skin when they first join, cuts the face out of it and keeps it
 * in {@code plugins/SpeedrunImpostor/faces}. That pack changes when a face is new, and everyone
 * has to load it again then, which takes a moment: so it is only sent out between matches, and
 * once for all the faces that are new within a few seconds of each other.
 *
 * <p>Which face a player shows is decided by the look they carry at that moment, not by who
 * they are. A Morphling in someone's shape shows that player's face, and Identity Scramble
 * swaps the faces with the skins. While nobody's name tag can be seen, the bar goes back to
 * dots, all of one colour. A ghost is not on the bar at all, and neither is a Wraith who is out
 * of their body: the body they left is.
 */
public final class LocatorFaces {
    private static final String NAMESPACE = "sri_faces";
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("speedrunimpostor:faces".getBytes(StandardCharsets.UTF_8));
    private static final String FOLDER = "faces";
    private static final String FILE_NAME = "faces-pack.zip";
    /** The resource pack format of Minecraft 26.3, as in the HUD pack. */
    private static final int PACK_FORMAT = 97;
    /** The only place a skin is fetched from: where the game itself gets them. */
    private static final String SKIN_HOST = "textures.minecraft.net";
    /** How far a player's place on the bar reaches, in blocks: the game's own value for a player. */
    private static final double SHOWN = 6.0E7;
    /** The bar's picture is nine pixels square. A face is eight: drawn at 9, 7 and 5 for near, further, far. */
    private static final int[] SIZES = {9, 7, 5};
    private static final int ICON = 9;
    /** No more faces than this are kept: the newest ones, should a server ever see that many players. */
    private static final int KEPT = 300;
    /** The pack goes out when no new face has come for this long, and at the latest this long after the first, in ticks. */
    private static final int GATHER = 20 * 10;
    private static final int GATHER_AT_MOST = 20 * 30;

    private final SpeedrunImpostorPlugin plugin;
    /** Every face there is a picture for: key -> the picture at each of the SIZES, as the pack carries it. */
    private final Map<String, byte[][]> faces = new TreeMap<>();
    /** Skins that are being fetched right now. */
    private final Set<String> fetching = ConcurrentHashMap.newKeySet();
    private final CommandSender quiet = Bukkit.createCommandSender(feedback -> { });
    /** Read by the pack server's threads. */
    private volatile byte[] zip;
    private String sha1 = "";
    /** True when there is something new for the pack and it has not been sent out yet. */
    private boolean unsent;
    /** Sends the pack out once the new faces are gathered; null when nothing is waiting for it. */
    private BukkitTask gathering;
    /** The tick by which the faces being gathered go out, whoever else joins. */
    private int gatherUntil;
    private boolean warnedNoServer;
    /** The textures the pack names for the sites of the tasks, as it was last built: kind -> texture. */
    private Map<String, String> builtIcons = Map.of();
    /** The faces in the pack as it was last built. One that is not in it yet is still a dot. */
    private Set<String> builtFaces = Set.of();

    public LocatorFaces(SpeedrunImpostorPlugin plugin) {
        this.plugin = plugin;
    }

    /** Reads the faces kept from earlier and builds the pack. */
    public void enable() {
        Path folder = plugin.getDataFolder().toPath().resolve(FOLDER);
        try {
            Files.createDirectories(folder);
            try (Stream<Path> files = Files.list(folder)) {
                files.filter(file -> file.getFileName().toString().endsWith(".png"))
                        .sorted((a, b) -> Long.compare(b.toFile().lastModified(), a.toFile().lastModified()))
                        .limit(KEPT)
                        .forEach(file -> {
                            try {
                                BufferedImage face = ImageIO.read(file.toFile());
                                String name = file.getFileName().toString();
                                if (face != null && face.getWidth() == 8 && face.getHeight() == 8 && name.matches("[a-z0-9]{2,40}\\.png")) {
                                    faces.put(name.substring(0, name.length() - 4), sprites(face));
                                }
                            } catch (IOException e) {
                                plugin.getLogger().warning("Locator bar faces: could not read " + file + " (" + e + ").");
                            }
                        });
            }
            rebuild();
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Locator bar faces could not be set up. The bar keeps its coloured dots.", e);
            zip = null;
        }
    }

    /** True when faces are wanted and there is a way to hand their pack to the players. */
    public boolean active() {
        if (!plugin.settings().locatorHeads || !plugin.settings().packEnabled || zip == null) {
            return false;
        }
        if (!plugin.pack().serving()) {
            if (!warnedNoServer) {
                warnedNoServer = true;
                plugin.getLogger().info("Locator bar faces: they need the plugin's own pack server, and resource-pack.url is set or the"
                        + " server could not start. The bar keeps its coloured dots.");
            }
            return false;
        }
        return true;
    }

    /** The pack as it is now, for the pack server. */
    public byte[] zip() {
        return zip;
    }

    // ------------------------------------------------------------------ whose face

    /**
     * The name of the face for a look: by its skin when it has one, otherwise by its name, as on
     * a server that does not check accounts, where nobody has a skin.
     */
    private static String key(PlayerProfile profile) {
        URL skin = null;
        try {
            skin = profile.getTextures().getSkin();
        } catch (RuntimeException e) {
            // A profile without its textures: the name will do.
        }
        if (skin != null) {
            return "s" + hash(skin.toString());
        }
        String name = profile.getName() == null ? String.valueOf(profile.getUniqueId()) : profile.getName();
        return "n" + hash(name.toLowerCase(Locale.ROOT));
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Someone has joined: their face is fetched when it is not known yet, and their place on the bar set. */
    public void joined(Player player) {
        PlayerProfile profile = plugin.disguises().realProfile(player);
        String key = key(profile);
        if (!faces.containsKey(key) && fetching.add(key)) {
            URL skin = null;
            try {
                skin = profile.getTextures().getSkin();
            } catch (RuntimeException e) {
                // No textures: the drawn face below.
            }
            URL from = skin;
            String name = profile.getName() == null ? key : profile.getName();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                BufferedImage face = from == null ? null : fetch(from, name);
                boolean real = face != null;
                BufferedImage picture = real ? face : drawn(key);
                byte[][] sprites;
                try {
                    sprites = sprites(picture);
                } catch (IOException | RuntimeException e) {
                    fetching.remove(key);
                    plugin.getLogger().warning("Locator bar faces: could not make the pictures of " + name + " (" + e + ").");
                    return;
                }
                Bukkit.getScheduler().runTask(plugin, () -> {
                    fetching.remove(key);
                    faces.put(key, sprites);
                    if (real) {
                        try {
                            ImageIO.write(picture, "png", plugin.getDataFolder().toPath().resolve(FOLDER).resolve(key + ".png").toFile());
                        } catch (IOException e) {
                            plugin.getLogger().warning("Locator bar faces: could not keep the face of " + name + " (" + e + ").");
                        }
                    }
                    changed();
                });
            });
        }
        Bukkit.getScheduler().runTask(plugin, () -> refresh(player));
    }

    /** The face from a skin: its front, with the hat layer over it. Null when it cannot be had. */
    private BufferedImage fetch(URL skin, String name) {
        try {
            if (!SKIN_HOST.equalsIgnoreCase(skin.getHost())) {
                plugin.getLogger().warning("Locator bar faces: the skin of " + name + " is kept at " + skin.getHost() + ", not at " + SKIN_HOST
                        + ", so it is not fetched.");
                return null;
            }
            HttpURLConnection connection = (HttpURLConnection) URI.create("https://" + SKIN_HOST + skin.getPath()).toURL().openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(false);
            byte[] bytes;
            try (InputStream in = connection.getInputStream()) {
                bytes = in.readNBytes(512 * 1024);
            } finally {
                connection.disconnect();
            }
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
                plugin.getLogger().warning("Locator bar faces: the skin of " + name + " is not a picture of the size a skin has.");
                return null;
            }
            BufferedImage face = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            for (int x = 0; x < 8; x++) {
                for (int y = 0; y < 8; y++) {
                    int under = image.getRGB(8 + x, 8 + y) | 0xFF000000;
                    int over = image.getRGB(40 + x, 8 + y);
                    int alpha = over >>> 24;
                    // An old skin without transparency has a solid black hat layer that is not meant to be seen.
                    face.setRGB(x, y, image.getColorModel().hasAlpha() && alpha > 0 ? blend(under, over, alpha) : under);
                }
            }
            return face;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("Locator bar faces: the skin of " + name + " could not be fetched (" + e + "). A drawn face is used.");
            return null;
        }
    }

    private static int blend(int under, int over, int alpha) {
        int result = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (under >> shift) & 0xFF;
            int b = (over >> shift) & 0xFF;
            result |= ((b * alpha + a * (255 - alpha)) / 255) << shift;
        }
        return result;
    }

    /** A face for a look without a skin: a colour of its own for the hair, drawn the same every time. */
    private static BufferedImage drawn(String key) {
        int seed = key.hashCode();
        float hue = ((seed >>> 8) & 0xFF) / 255f;
        int hair = java.awt.Color.HSBtoRGB(hue, 0.75f, 0.75f) | 0xFF000000;
        int skin = 0xFFE0B090;
        BufferedImage face = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 8; x++) {
            for (int y = 0; y < 8; y++) {
                boolean top = y < 2 || (y == 2 && (x == 0 || x == 7));
                boolean eye = y == 4 && (x == 2 || x == 5);
                boolean mouth = y == 6 && x >= 3 && x <= 4;
                face.setRGB(x, y, top ? hair : eye ? 0xFF303050 : mouth ? 0xFF905040 : skin);
            }
        }
        return face;
    }

    // ------------------------------------------------------------------ the pack

    /**
     * Something is new for the pack. During a match it waits for the end of it. Otherwise it waits a
     * few seconds for more, so that a lobby that fills up loads the pack once and not once for every
     * newcomer. While a match is being started there is no waiting: it goes out before the match does.
     */
    private void changed() {
        unsent = true;
        if (plugin.game().isActive()) {
            return;
        }
        if (plugin.game().starting() || plugin.worlds().preparing()) {
            handOut();
            return;
        }
        int now = Bukkit.getCurrentTick();
        if (gathering == null) {
            gatherUntil = now + GATHER_AT_MOST;
        } else {
            gathering.cancel();
        }
        gathering = Bukkit.getScheduler().runTaskLater(plugin, this::handOut, Math.clamp(gatherUntil - now, 1, GATHER));
    }

    /** Builds the pack with everything new in it and sends it to everyone. Never during a match. */
    private void handOut() {
        if (gathering != null) {
            gathering.cancel();
            gathering = null;
        }
        if (plugin.game().isActive()) {
            return;
        }
        try {
            rebuild();
            sendAll();
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Locator bar faces: the pack could not be built again.", e);
        }
        // Whoever carries a new look was a plain dot until now.
        refreshAll();
    }

    /** The task list was read again: the pack is built again when it names other textures for the sites now. */
    public void sitesChanged() {
        if (zip != null && !builtIcons.equals(plugin.tasks().sites().locatorIcons())) {
            changed();
        }
    }

    /** A match has been asked for: faces that are still being gathered go out now, and not into the match. */
    public void matchStarting() {
        if (gathering != null) {
            handOut();
        }
    }

    /** The match is over, or reset: what is new for the pack since then goes out now. */
    public void matchOver() {
        if (unsent) {
            handOut();
        } else {
            refreshAll();
        }
    }

    private void sendAll() {
        unsent = false;
        if (!active()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            ResourcePackInfo info = info(player);
            if (info != null) {
                player.sendResourcePacks(ResourcePackRequest.resourcePackRequest().packs(info).replace(false).required(false).build());
            }
        }
    }

    /** The faces pack for this player to load, or null when faces are off or cannot be delivered. */
    public ResourcePackInfo info(Player player) {
        String address = active() ? plugin.pack().address(player) : null;
        if (address == null) {
            return null;
        }
        try {
            return ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(address + "/speedrunimpostor-faces-" + sha1.substring(0, 12) + ".zip"), sha1);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Sorted entries with a fixed date, so that the same faces always give the same file. */
    private void rebuild() throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        files.put("pack.mcmeta", ("{\"pack\":{\"description\":\"SpeedrunImpostor faces\",\"min_format\":" + PACK_FORMAT
                + ",\"max_format\":" + PACK_FORMAT + "}}").getBytes(StandardCharsets.UTF_8));
        for (Map.Entry<String, byte[][]> face : faces.entrySet()) {
            StringBuilder sprites = new StringBuilder();
            for (int i = 0; i < SIZES.length; i++) {
                String sprite = face.getKey() + "_" + i;
                files.put("assets/" + NAMESPACE + "/textures/gui/sprites/hud/locator_bar_dot/" + sprite + ".png", face.getValue()[i]);
                sprites.append(i > 0 ? "," : "").append('"').append(NAMESPACE).append(':').append(sprite).append('"');
            }
            files.put("assets/" + NAMESPACE + "/waypoint_style/" + face.getKey() + ".json",
                    ("{\"sprites\":[" + sprites + "]}").getBytes(StandardCharsets.UTF_8));
        }
        // The sites of the tasks: no pictures of the plugin's own. The game's own textures are named to the
        // atlas the bar draws from, each under the name a style of ours asks for; the pictures themselves
        // are the ones every player has, or the ones of whatever pack they play with.
        Map<String, String> icons = plugin.tasks() == null ? Map.of() : plugin.tasks().sites().locatorIcons();
        if (!icons.isEmpty()) {
            StringBuilder sources = new StringBuilder();
            for (Map.Entry<String, String> icon : new TreeMap<>(icons).entrySet()) {
                sources.append(sources.length() > 0 ? "," : "").append("{\"type\":\"minecraft:single\",\"resource\":\"").append(icon.getValue())
                        .append("\",\"sprite\":\"").append(NAMESPACE).append(":hud/locator_bar_dot/site_").append(icon.getKey()).append("\"}");
                files.put("assets/" + NAMESPACE + "/waypoint_style/site_" + icon.getKey() + ".json",
                        ("{\"sprites\":[\"" + NAMESPACE + ":site_" + icon.getKey() + "\"]}").getBytes(StandardCharsets.UTF_8));
            }
            files.put("assets/minecraft/atlases/gui.json", ("{\"sources\":[" + sources + "]}").getBytes(StandardCharsets.UTF_8));
        }
        builtIcons = Map.copyOf(icons);
        builtFaces = Set.copyOf(faces.keySet());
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
        zip = bytes.toByteArray();
        try {
            sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        Files.write(plugin.getDataFolder().toPath().resolve(FILE_NAME), zip);
    }

    /** A face at each of the SIZES. They are kept like this, so that a new face does not have all the others drawn again. */
    private static byte[][] sprites(BufferedImage face) throws IOException {
        byte[][] sprites = new byte[SIZES.length][];
        for (int i = 0; i < SIZES.length; i++) {
            sprites[i] = png(icon(face, SIZES[i]));
        }
        return sprites;
    }

    /** The face at this size in the middle of the bar's nine pixels, each pixel taken from the nearest one of the eight. */
    private static BufferedImage icon(BufferedImage face, int size) {
        BufferedImage icon = new BufferedImage(ICON, ICON, BufferedImage.TYPE_INT_ARGB);
        int edge = (ICON - size) / 2;
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                icon.setRGB(edge + x, edge + y, face.getRGB(Math.min(7, x * 8 / size), Math.min(7, y * 8 / size)));
            }
        }
        return icon;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    // ------------------------------------------------------------------ what the bar shows

    public void refreshAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            refresh(player);
        }
    }

    /**
     * Sets how this player appears on everyone's locator bar: not at all as a ghost or out of
     * their body, as a plain dot while name tags are hidden or faces are off, and otherwise
     * with the face of the look they carry.
     */
    public void refresh(Player player) {
        if (!player.isOnline()) {
            return;
        }
        boolean away = plugin.ghosts().isFlagged(player) || plugin.roles().outOfBody(player);
        reach(player, away ? 0 : SHOWN);
        if (!active()) {
            icon(player, null, false);
        } else if (plugin.game().isActive() && plugin.hud().nametagsHidden()) {
            // Nobody is to be told apart: the same dot for all, in one colour.
            PlayerData pd = plugin.game().get(player);
            icon(player, null, pd != null);
        } else {
            icon(player, key(player.getPlayerProfile()), true);
        }
    }

    /** A Wraith has left their body: the body stands on the bar in their place, with the face they showed. */
    public void leftBody(Player player, LivingEntity body) {
        boolean plain = !active() || plugin.hud().nametagsHidden();
        reach(body, SHOWN);
        icon(body, plain ? null : key(player.getPlayerProfile()), active());
        refresh(player);
    }

    /**
     * A site of the tasks on the bar, seen from this many blocks: with the game's own picture for its
     * kind when the faces pack is there to name it, and otherwise as a dot in the colour of its column
     * of light.
     */
    public void site(LivingEntity entity, String kind, int color, double blocks) {
        reach(entity, blocks);
        boolean pictured = active() && builtIcons.containsKey(kind);
        String who = entity.getUniqueId().toString();
        Bukkit.dispatchCommand(quiet, "waypoint modify " + who + (pictured ? " style set " + NAMESPACE + ":site_" + kind : " style reset"));
        Bukkit.dispatchCommand(quiet, "waypoint modify " + who + " color hex " + (pictured ? "FFFFFF" : String.format("%06X", color & 0xFFFFFF)));
    }

    private static void reach(LivingEntity entity, double blocks) {
        AttributeInstance range = entity.getAttribute(Attribute.WAYPOINT_TRANSMIT_RANGE);
        if (range != null && range.getBaseValue() != blocks) {
            range.setBaseValue(blocks);
        }
    }

    /** The picture and the colour: a face (white, so that it is not tinted), a white dot, or the game's own. */
    private void icon(LivingEntity entity, String face, boolean white) {
        String who = entity.getUniqueId().toString();
        Bukkit.dispatchCommand(quiet, "waypoint modify " + who + (face != null && builtFaces.contains(face)
                ? " style set " + NAMESPACE + ":" + face : " style reset"));
        Bukkit.dispatchCommand(quiet, "waypoint modify " + who + (white ? " color hex FFFFFF" : " color reset"));
    }
}
