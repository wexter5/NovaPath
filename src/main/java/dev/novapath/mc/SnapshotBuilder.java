package dev.novapath.mc;

import dev.novapath.core.BlockFlags;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;

/**
 * Builds a {@link WorldSnapshot}. Must be called from the client thread,
 * because chunk access is not thread safe.
 */
public final class SnapshotBuilder {
    private SnapshotBuilder() {
    }

    public static final int DEFAULT_RADIUS = 48;
    public static final int DEFAULT_DOWN = 40;
    public static final int DEFAULT_UP = 56;

    public static WorldSnapshot build(Level level, int centerX, int centerZ, int feetY) {
        return build(level, centerX, centerZ, feetY, DEFAULT_RADIUS, DEFAULT_DOWN, DEFAULT_UP, true);
    }

    public static WorldSnapshot build(Level level, int centerX, int centerZ, int feetY,
                                      int radius, int down, int up, boolean includeCushions) {
        int worldMin = level.getMinY();
        int worldMax = level.getMaxY();
        int minY = Math.max(worldMin, feetY - down);
        int maxY = Math.min(worldMax, feetY + up);
        if (maxY - minY < 8) {
            maxY = Math.min(worldMax, minY + 8);
            minY = Math.max(worldMin, maxY - 8);
        }

        WorldSnapshot snap = new WorldSnapshot(centerX, centerZ, radius, minY, maxY);
        int minX = snap.minX();
        int maxX = snap.maxX();
        int minZ = snap.minZ();
        int maxZ = snap.maxZ();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int chunkMinX = minX >> 4;
        int chunkMaxX = maxX >> 4;
        int chunkMinZ = minZ >> 4;
        int chunkMaxZ = maxZ >> 4;
        for (int cx = chunkMinX; cx <= chunkMaxX; cx++) {
            for (int cz = chunkMinZ; cz <= chunkMaxZ; cz++) {
                ChunkAccess access = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (!(access instanceof LevelChunk chunk)) {
                    continue;
                }
                int x0 = Math.max(minX, cx << 4);
                int x1 = Math.min(maxX, (cx << 4) + 15);
                int z0 = Math.max(minZ, cz << 4);
                int z1 = Math.min(maxZ, (cz << 4) + 15);
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        snap.setColumnLoaded(x, z, true);
                        for (int y = minY; y <= maxY; y++) {
                            pos.set(x, y, z);
                            BlockState state = chunk.getBlockState(pos);
                            if (state.isAir()) {
                                continue;
                            }
                            BlockClassifier.Cell cell = BlockClassifier.classify(chunk, pos, state);
                            snap.set(x, y, z, cell.flags(), cell.id(), cell.hardness());
                        }
                    }
                }
            }
        }

        if (includeCushions) {
            markCushions(level, snap, minX, maxX, minZ, maxZ, minY, maxY);
        }
        return snap;
    }

    private static void markCushions(Level level, WorldSnapshot snap,
                                     int minX, int maxX, int minZ, int maxZ, int minY, int maxY) {
        AABB box = new AABB(minX, minY, minZ, maxX + 1.0, maxY + 1.0, maxZ + 1.0);
        for (Cushion cushion : level.getEntitiesOfClass(Cushion.class, box)) {
            BlockPos base = cushion.blockPosition();
            snap.orFlags(base.getX(), base.getY(), base.getZ(), BlockFlags.CUSHION);
            snap.orFlags(base.getX(), base.getY() + 1, base.getZ(),
                    BlockFlags.CUSHION | BlockFlags.PASSABLE | BlockFlags.STANDABLE);
        }
    }
}
