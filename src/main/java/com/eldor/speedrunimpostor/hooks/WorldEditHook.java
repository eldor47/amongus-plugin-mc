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
import java.util.Locale;

/**
 * Everything that touches WorldEdit: reading a schematic and pasting it. Nothing else in the
 * plugin names a class of WorldEdit, and this class is only touched once the caller has seen
 * that WorldEdit is on the server: loading it without WorldEdit fails.
 */
public final class WorldEditHook {
    private WorldEditHook() {
    }

    /** A schematic that was read: how big it is and how many of each plate it has. */
    public static final class Schematic {
        private final Clipboard clipboard;
        public final String name;
        public final int width;
        public final int height;
        public final int length;
        public final int starts;
        public final int finishes;

        private Schematic(Clipboard clipboard, String name, int starts, int finishes) {
            this.clipboard = clipboard;
            this.name = name;
            BlockVector3 size = clipboard.getDimensions();
            this.width = size.x();
            this.height = size.y();
            this.length = size.z();
            this.starts = starts;
            this.finishes = finishes;
        }

        /**
         * Puts the schematic into the world with the lowest corner of what was copied at this
         * block, air included. Where the player stood when they copied it makes no difference.
         */
        public void paste(World world, int x, int y, int z) throws Exception {
            try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder().world(BukkitAdapter.adapt(world)).maxBlocks(-1).build()) {
                BlockVector3 to = clipboard.getOrigin().subtract(clipboard.getRegion().getMinimumPoint()).add(x, y, z);
                Operation paste = new ClipboardHolder(clipboard).createPaste(session).to(to).ignoreAirBlocks(false).copyEntities(false).build();
                Operations.complete(paste);
            }
        }
    }

    /** Reads a schematic file and counts the two kinds of plate in it. */
    public static Schematic read(File file, Material start, Material finish) throws IOException {
        ClipboardFormat format = ClipboardFormats.findByFile(file);
        if (format == null) {
            throw new IOException("WorldEdit does not know this kind of file");
        }
        Clipboard clipboard;
        try (InputStream in = new FileInputStream(file); ClipboardReader reader = format.getReader(in)) {
            clipboard = reader.read();
        }
        String startId = start.getKey().toString().toLowerCase(Locale.ROOT);
        String finishId = finish.getKey().toString().toLowerCase(Locale.ROOT);
        int starts = 0;
        int finishes = 0;
        for (BlockVector3 at : clipboard.getRegion()) {
            String id = clipboard.getBlock(at).getBlockType().id();
            if (id.equals(startId)) {
                starts++;
            } else if (id.equals(finishId)) {
                finishes++;
            }
        }
        return new Schematic(clipboard, file.getName(), starts, finishes);
    }
}
