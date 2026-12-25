package org.jestron.arena1v1.backup;

import org.bukkit.ChunkSnapshot;
import org.bukkit.World;
import org.jestron.arena1v1.model.Cuboid;

/**
 * Bir alanin chunk goruntuleri. Goruntu almak ana thread'de cok ucuzdur ve tiklere yayilir;
 * bloklarin okunmasi baska thread'de yapilir.
 */
final class Capture {

    final Cuboid area;
    private final int firstX;
    private final int firstZ;
    private final int depth;
    private final ChunkSnapshot[] chunks;
    private int next;

    Capture(Cuboid area) {
        this.area = area;
        this.firstX = area.getMinX() >> 4;
        this.firstZ = area.getMinZ() >> 4;
        this.depth = (area.getMaxZ() >> 4) - firstZ + 1;
        this.chunks = new ChunkSnapshot[((area.getMaxX() >> 4) - firstX + 1) * depth];
    }

    boolean isComplete() {
        return next >= chunks.length;
    }

    /** En fazla {@code count} chunk daha alir (ana thread). */
    void step(World world, int count) {
        for (int i = 0; i < count && next < chunks.length; i++, next++) {
            chunks[next] = world.getChunkAt(firstX + next / depth, firstZ + next % depth)
                    .getChunkSnapshot(false, false, false);
        }
    }

    void finish(World world) {
        step(world, chunks.length);
    }

    ChunkSnapshot chunk(int blockX, int blockZ) {
        return chunks[((blockX >> 4) - firstX) * depth + (blockZ >> 4) - firstZ];
    }
}
