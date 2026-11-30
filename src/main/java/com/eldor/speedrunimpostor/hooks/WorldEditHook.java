package com.eldor.speedrunimpostor.hooks;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.session.ClipboardHolder;
import org.bukkit.Material;
import org.bukkit.World;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything that touches WorldEdit: reading a schematic and pasting it. Nothing else in the
 * plugin names a class of WorldEdit, and this class is only touched once the caller has seen
 * that WorldEdit is on the server: loading it without WorldEdit fails.
 */
public final class WorldEditHook {
    private WorldEditHook() {
    }

    /**
     * What this player has selected in the world they stand in, as the box round it: min x, y, z
     * and max x, y, z. Null when they have selected nothing there.
     */
    public static int[] selection(org.bukkit.entity.Player player) {
        try {
            com.sk89q.worldedit.regions.Region region = WorldEdit.getInstance().getSessionManager().get(BukkitAdapter.adapt(player))
                    .getSelection(BukkitAdapter.adapt(player.getWorld()));
            BlockVector3 min = region.getMinimumPoint();
            BlockVector3 max = region.getMaximumPoint();
            return new int[] {min.x(), min.y(), min.z(), max.x(), max.y(), max.z()};
        } catch (com.sk89q.worldedit.IncompleteRegionException e) {
            return null;
        }
    }

    /** A schematic that was read: how big it is, which layer is the ground, and where certain blocks are in it. */
    public static final class Schematic {
        private final Clipboard clipboard;
        public final String name;
        public final int width;
        public final int height;
        public final int length;
        /**
         * The layer, counted from the bottom, that the player stood on when they copied it: what
         * is laid level with the ground. 0 when they stood outside the build's height.
         */
        public final int ground;
        /** Where each block that was asked about is, from the lowest corner: {x, y, z}. */
        private final Map<Material, List<int[]>> found;

        private Schematic(Clipboard clipboard, String name, Map<Material, List<int[]>> found) {
            this.clipboard = clipboard;
            this.name = name;
            BlockVector3 size = clipboard.getDimensions();
            this.width = size.x();
            this.height = size.y();
            this.length = size.z();
            int stood = clipboard.getOrigin().y() - 1 - clipboard.getRegion().getMinimumPoint().y();
            this.ground = stood >= 0 && stood < height ? stood : 0;
            this.found = found;
        }

        /** How many of this block it has. */
        public int count(Material material) {
            return found.getOrDefault(material, List.of()).size();
        }

        /** Where this block is in it, from the lowest corner. */
        public List<int[]> where(Material material) {
            return found.getOrDefault(material, List.of());
        }

        /**
         * Puts the schematic into the world with the lowest corner of what was copied at this
         * block, air included.
         */
        public void paste(World world, int x, int y, int z) throws Exception {
            try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder().world(BukkitAdapter.adapt(world)).maxBlocks(-1).build()) {
                BlockVector3 to = clipboard.getOrigin().subtract(clipboard.getRegion().getMinimumPoint()).add(x, y, z);
                Operation paste = new ClipboardHolder(clipboard).createPaste(session).to(to).ignoreAirBlocks(false).copyEntities(false).build();
                Operations.complete(paste);
            }
        }
    }

    /** Reads a schematic file and notes where the blocks asked about are in it. */
    public static Schematic read(File file, Collection<Material> look) throws IOException {
        ClipboardFormat format = ClipboardFormats.findByFile(file);
        if (format == null) {
            throw new IOException("WorldEdit does not know this kind of file");
        }
        Clipboard clipboard;
        try (InputStream in = new FileInputStream(file); ClipboardReader reader = format.getReader(in)) {
            clipboard = reader.read();
        }
        Map<String, Material> ids = new HashMap<>();
        for (Material material : look) {
            ids.put(material.getKey().toString().toLowerCase(Locale.ROOT), material);
        }
        Map<Material, List<int[]>> found = new HashMap<>();
        BlockVector3 min = clipboard.getRegion().getMinimumPoint();
        for (BlockVector3 at : clipboard.getRegion()) {
            Material material = ids.get(clipboard.getBlock(at).getBlockType().id());
            if (material != null) {
                found.computeIfAbsent(material, key -> new ArrayList<>()).add(new int[] {at.x() - min.x(), at.y() - min.y(), at.z() - min.z()});
            }
        }
        return new Schematic(clipboard, file.getName(), found);
    }
}
