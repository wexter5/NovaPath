package dev.novapath.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/** Small brute-force block search used by {@code #find}, {@code #mine} and friends. */
public final class WorldScanner {
    private WorldScanner() {
    }

    public record Found(BlockPos pos, double distSq) {
    }

    /**
     * Scans loaded chunks in a horizontal radius. Stops after {@code max} hits
     * or when {@code budgetMs} is exhausted.
     */
    public static List<Found> scan(Level level, BlockPos center, int radius, int max,
                                   long budgetMs, Predicate<BlockState> predicate) {
        List<Found> out = new ArrayList<>();
        long deadline = System.currentTimeMillis() + budgetMs;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int cx0 = center.getX() >> 4;
        int cz0 = center.getZ() >> 4;
        int chunkRadius = (radius >> 4) + 1;
        int minY = level.getMinY();
        int maxY = level.getMaxY();

        for (int dcz = -chunkRadius; dcz <= chunkRadius; dcz++) {
            for (int dcx = -chunkRadius; dcx <= chunkRadius; dcx++) {
                ChunkAccess access = level.getChunk(cx0 + dcx, cz0 + dcz, ChunkStatus.FULL, false);
                if (!(access instanceof LevelChunk chunk)) {
                    continue;
                }
                int baseX = chunk.getPos().getMinBlockX();
                int baseZ = chunk.getPos().getMinBlockZ();
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        int x = baseX + lx;
                        int z = baseZ + lz;
                        if (Math.abs(x - center.getX()) > radius || Math.abs(z - center.getZ()) > radius) {
                            continue;
                        }
                        for (int y = Math.max(minY, center.getY() - 48); y <= Math.min(maxY, center.getY() + 48); y++) {
                            pos.set(x, y, z);
                            BlockState state = chunk.getBlockState(pos);
                            if (predicate.test(state)) {
                                int dx = x - center.getX();
                                int dy = y - center.getY();
                                int dz = z - center.getZ();
                                out.add(new Found(new BlockPos(x, y, z), dx * dx + dy * dy + dz * dz));
                                if (out.size() >= max) {
                                    return sort(out);
                                }
                            }
                        }
                    }
                }
                if (System.currentTimeMillis() > deadline) {
                    return sort(out);
                }
            }
        }
        return sort(out);
    }

    /** Scans one loaded chunk per tick, nearest chunks first. */
    public static final class MiningScan {
        private record Column(int x, int z, long distance) {
        }

        private final Level level;
        private final BlockPos center;
        private final int radius;
        private final int low;
        private final int high;
        private final List<Column> columns = new ArrayList<>();
        private final java.util.PriorityQueue<Found> found =
                new java.util.PriorityQueue<>(Comparator.comparingDouble(Found::distSq).reversed());
        private int cursor;

        public MiningScan(Level level, BlockPos center, int radius, int minY, int maxY) {
            this.level = level;
            this.center = center;
            this.radius = radius;
            low = Math.max(level.getMinY(), minY);
            high = Math.min(level.getMaxY(), maxY);
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++) {
                for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++) {
                    long dx = (x << 4) + 8L - center.getX();
                    long dz = (z << 4) + 8L - center.getZ();
                    columns.add(new Column(x, z, dx * dx + dz * dz));
                }
            }
            columns.sort(Comparator.comparingLong(Column::distance));
        }

        public boolean tick(Predicate<BlockState> predicate, java.util.Set<BlockPos> excluded) {
            if (cursor >= columns.size() || low > high) {
                return true;
            }
            Column column = columns.get(cursor++);
            ChunkAccess access = level.getChunk(column.x, column.z, ChunkStatus.FULL, false);
            if (access instanceof LevelChunk chunk) {
                scanChunk(chunk, predicate, excluded);
            }
            return cursor >= columns.size();
        }

        private void scanChunk(LevelChunk chunk, Predicate<BlockState> predicate, java.util.Set<BlockPos> excluded) {
            int baseX = chunk.getPos().getMinBlockX();
            int baseZ = chunk.getPos().getMinBlockZ();
            for (int sectionY = low >> 4; sectionY <= high >> 4; sectionY++) {
                var section = chunk.getSection(chunk.getSectionIndexFromSectionY(sectionY));
                if (!section.maybeHas(predicate)) {
                    continue;
                }
                int baseY = sectionY << 4;
                for (int z = 0; z < 16; z++) {
                    int dz = baseZ + z - center.getZ();
                    for (int x = 0; x < 16; x++) {
                        int dx = baseX + x - center.getX();
                        int horizontal = dx * dx + dz * dz;
                        if (horizontal > radius * radius) {
                            continue;
                        }
                        for (int y = Math.max(low - baseY, 0); y <= Math.min(high - baseY, 15); y++) {
                            if (predicate.test(section.getBlockState(x, y, z))) {
                                int dy = baseY + y - center.getY();
                                double distance = horizontal + dy * dy;
                                if (found.size() == 512 && distance >= found.peek().distSq()) {
                                    continue;
                                }
                                BlockPos pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
                                if (!excluded.contains(pos)) {
                                    if (found.size() == 512) {
                                        found.poll();
                                    }
                                    found.add(new Found(pos, distance));
                                }
                            }
                        }
                    }
                }
            }
        }

        public List<Found> drainResults() {
            if (found.isEmpty()) {
                return List.of();
            }
            List<Found> hits = sort(new ArrayList<>(found));
            found.clear();
            return hits;
        }
    }

    public static List<Found> sort(List<Found> list) {
        list.sort(Comparator.comparingDouble(Found::distSq));
        return list;
    }
}
