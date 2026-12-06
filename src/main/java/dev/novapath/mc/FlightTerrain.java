package dev.novapath.mc;

import dev.novapath.core.BlockFlags;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Local terrain checks for flight. Unloaded terrain cannot be marked clear. */
public final class FlightTerrain {
    private static final int LANDING_RADIUS = 12;

    private FlightTerrain() {
    }

    public static boolean clear(LocalPlayer player, Vec3 offset) {
        Level level = player.level();
        var body = player.getBoundingBox().inflate(0.13, 0.06, 0.13);
        int steps = Math.max(1, (int) Math.ceil(offset.length()));
        Vec3 step = offset.scale(1.0 / steps);
        for (int i = 1; i <= steps; i++) {
            Vec3 delta = step.scale(i);
            BlockPos point = BlockPos.containing(player.position().add(delta));
            if (!level.hasChunkAt(point) || !level.getWorldBorder().isWithinBounds(point)
                    || !level.noBlockCollision(player, body.move(delta))) {
                return false;
            }
        }
        return true;
    }

    public static int terrainHeight(Level level, double x, double z, int fallback) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        return level.hasChunkAt(new BlockPos(bx, fallback, bz))
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz) : fallback;
    }

    public static BlockPos landingNear(LocalPlayer player, int x, int z, boolean reachableNow) {
        Level level = player.level();
        BlockPos best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (int dz = -LANDING_RADIUS; dz <= LANDING_RADIUS; dz += 3) {
            for (int dx = -LANDING_RADIUS; dx <= LANDING_RADIUS; dx += 3) {
                int spotX = x + dx;
                int spotZ = z + dz;
                if (!level.hasChunkAt(new BlockPos(spotX, player.getBlockY(), spotZ))) {
                    continue;
                }
                int y = terrainHeight(level, spotX, spotZ, player.getBlockY());
                if (level.dimensionType().hasCeiling()) {
                    int top = Math.min(player.getBlockY() + 1, level.getMaxY());
                    int bottom = Math.max(level.getMinY() + 1, top - 28);
                    for (y = top; y >= bottom && !landingColumn(level, new BlockPos(spotX, y, spotZ)); y--) {
                        // Find a local ledge below the ceiling.
                    }
                    if (y < bottom) {
                        continue;
                    }
                }
                BlockPos spot = new BlockPos(spotX, y, spotZ);
                if (!level.getWorldBorder().isWithinBounds(spot) || !landingColumn(level, spot)
                        || !landingColumn(level, spot.north()) || !landingColumn(level, spot.south())
                        || !landingColumn(level, spot.east()) || !landingColumn(level, spot.west())) {
                    continue;
                }
                double height = player.getY() - y;
                double travel = Math.hypot(spotX + 0.5 - player.getX(), spotZ + 0.5 - player.getZ());
                if (reachableNow && (height < -1.0 || travel > 10 + Math.max(0, height) * 4)) {
                    continue;
                }
                double score = dx * dx + dz * dz + (reachableNow ? travel * 0.65 : 0.0);
                if (score < bestScore) {
                    bestScore = score;
                    best = spot;
                }
            }
        }
        return best;
    }

    private static boolean landingColumn(Level level, BlockPos feet) {
        BlockPos floor = feet.below();
        if (!level.hasChunkAt(floor)) {
            return false;
        }
        var ground = level.getBlockState(floor);
        if (!ground.isFaceSturdy(level, floor, Direction.UP)
                || BlockFlags.isDanger(BlockClassifier.classify(level, floor, ground).flags())
                || !ground.getFluidState().isEmpty()) {
            return false;
        }
        return level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above()) && level.isEmptyBlock(feet.above(2));
    }
}
