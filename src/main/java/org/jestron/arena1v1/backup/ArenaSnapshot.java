package org.jestron.arena1v1.backup;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.block.data.BlockData;
import org.jestron.arena1v1.model.Cuboid;

/**
 * Bir alandaki tum bloklarin hali: palet + hucre basina 2 bayt. Degismezdir, her thread'den okunabilir.
 */
final class ArenaSnapshot {

    private static final int MAGIC = 0x31763159;

    final Cuboid area;
    /** Bu sunucu surumunde olmayan blok null'dur ve geri yuklemede atlanir. */
    private final BlockData[] palette;
    private final char[] cells;

    private ArenaSnapshot(Cuboid area, BlockData[] palette, char[] cells) {
        this.area = area;
        this.palette = palette;
        this.cells = cells;
    }

    BlockData data(int paletteIndex) {
        return palette[paletteIndex];
    }

    /** Tamamlanmis goruntuden kodlar. Ana thread disinda cagrilir. */
    static ArenaSnapshot encode(Capture capture) {
        Cuboid area = capture.area;
        char[] cells = new char[(int) area.volume()];
        List<BlockData> palette = new ArrayList<>();
        Map<BlockData, Integer> known = new HashMap<>();
        BlockData last = null;
        int lastIndex = 0;
        int i = 0;
        for (int x = area.getMinX(); x <= area.getMaxX(); x++) {
            for (int z = area.getMinZ(); z <= area.getMaxZ(); z++) {
                ChunkSnapshot chunk = capture.chunk(x, z);
                for (int y = area.getMinY(); y <= area.getMaxY(); y++) {
                    BlockData now = chunk.getBlockData(x & 15, y, z & 15);
                    if (!now.equals(last)) {
                        Integer index = known.get(now);
                        if (index == null) {
                            index = palette.size();
                            if (index > Character.MAX_VALUE) {
                                throw new IllegalStateException("cok fazla blok cesidi");
                            }
                            palette.add(now);
                            known.put(now, index);
                        }
                        last = now;
                        lastIndex = index;
                    }
                    cells[i++] = (char) lastIndex;
                }
            }
        }
        return new ArenaSnapshot(area, palette.toArray(new BlockData[0]), cells);
    }

    /** Su anki hal ile fark: {x, y, z, palet sirasi} dortluleri. Ana thread disinda cagrilir. */
    int[] diff(Capture now) {
        int[] out = new int[256];
        int size = 0;
        int i = 0;
        for (int x = area.getMinX(); x <= area.getMaxX(); x++) {
            for (int z = area.getMinZ(); z <= area.getMaxZ(); z++) {
                ChunkSnapshot chunk = now.chunk(x, z);
                for (int y = area.getMinY(); y <= area.getMaxY(); y++) {
                    int index = cells[i++];
                    BlockData wanted = palette[index];
                    if (wanted == null || wanted.equals(chunk.getBlockData(x & 15, y, z & 15))) {
                        continue;
                    }
                    if (size + 4 > out.length) {
                        out = Arrays.copyOf(out, out.length * 2);
                    }
                    out[size++] = x;
                    out[size++] = y;
                    out[size++] = z;
                    out[size++] = index;
                }
            }
        }
        return Arrays.copyOf(out, size);
    }

    // ------------------------------------------------------------------ dosya

    /** Once gecici dosyaya yazar: yarida kesilen yazma eski yedegi bozmaz. */
    void write(File file) throws IOException {
        Path target = file.toPath();
        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling(file.getName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(temp))))) {
            out.writeInt(MAGIC);
            out.writeUTF(area.getWorldName());
            for (int v : new int[]{area.getMinX(), area.getMinY(), area.getMinZ(),
                    area.getMaxX(), area.getMaxY(), area.getMaxZ(), palette.length}) {
                out.writeInt(v);
            }
            for (BlockData data : palette) {
                out.writeUTF(data == null ? "" : data.getAsString());
            }
            for (int i = 0; i < cells.length; ) {
                int end = i + 1;
                while (end < cells.length && cells[end] == cells[i]) {
                    end++;
                }
                out.writeChar(cells[i]);
                out.writeInt(end - i);
                i = end;
            }
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    static ArenaSnapshot read(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(Files.newInputStream(file.toPath()))))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("yedek dosyasi degil");
            }
            Cuboid area = new Cuboid(in.readUTF(), in.readInt(), in.readInt(), in.readInt(),
                    in.readInt(), in.readInt(), in.readInt());
            int kinds = in.readInt();
            if (kinds < 1 || kinds > Character.MAX_VALUE + 1 || area.volume() > BackupManager.HARD_LIMIT) {
                throw new IOException("yedek dosyasi bozuk");
            }
            BlockData[] palette = new BlockData[kinds];
            for (int i = 0; i < kinds; i++) {
                String text = in.readUTF();
                try {
                    palette[i] = text.isEmpty() ? null : Bukkit.createBlockData(text);
                } catch (IllegalArgumentException unknownHere) {
                    palette[i] = null;
                }
            }
            char[] cells = new char[(int) area.volume()];
            for (int i = 0; i < cells.length; ) {
                char index = in.readChar();
                int run = in.readInt();
                if (index >= kinds || run < 1 || run > cells.length - i) {
                    throw new IOException("yedek dosyasi bozuk");
                }
                Arrays.fill(cells, i, i + run, index);
                i += run;
            }
            return new ArenaSnapshot(area, palette, cells);
        }
    }
}
