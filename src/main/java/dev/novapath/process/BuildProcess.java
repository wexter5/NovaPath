package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.goals.Goals;
import dev.novapath.mc.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Places a precomputed set of blocks (fill, walls, bridges, towers). */
public final class BuildProcess extends Process {
    private final List<BlockPos> targets;
    private int placed;
    private int cooldown;
    private int idle;
    private BlockPos failedGoal;

    public BuildProcess(ClientRuntime rt, List<BlockPos> targets) {
        super(rt);
        List<BlockPos> sorted = new ArrayList<>(targets);
        sorted.sort(Comparator.comparingInt((BlockPos p) -> p.getY())
                .thenComparingDouble(p -> p.distSqr(rt.mc().player == null
                        ? BlockPos.ZERO : rt.mc().player.blockPosition())));
        this.targets = sorted;
    }

    @Override
    public String name() {
        return "build (" + targets.size() + ")";
    }

    @Override
    public void tick() {
        var p = mc().player;
        if (p == null || mc().level == null || mc().gameMode == null) {
            finish();
            return;
        }
        if (Placement.findBlockSlot(p) < 0) {
            notify("no placeable block in the hotbar");
            finish();
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }

        BlockPos reachable = null;
        double best = Double.MAX_VALUE;
        int remaining = 0;
        for (BlockPos target : targets) {
            BlockState state = mc().level.getBlockState(target);
            if (!state.getCollisionShape(mc().level, target).isEmpty()) {
                continue;
            }
            remaining++;
            double dist = p.getEyePosition().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(target));
            if (dist <= 4.4 && hasNeighbour(target) && dist < best) {
                best = dist;
                reachable = target;
            }
        }
        if (remaining == 0) {
            notify("build complete: placed " + placed + " blocks");
            finish();
            return;
        }
        if (reachable != null) {
            if (Placement.place(mc().level, p, mc().gameMode, reachable)) {
                placed++;
                idle = 0;
                cooldown = 2;
                return;
            }
        }

        // Move closer to the nearest unsolid target.
        BlockPos nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (BlockPos target : targets) {
            if (failedGoal != null && failedGoal.equals(target)) {
                continue;
            }
            if (!mc().level.getBlockState(target).getCollisionShape(mc().level, target).isEmpty()) {
                continue;
            }
            double d = p.blockPosition().distSqr(target);
            if (d < nearestDist) {
                nearestDist = d;
                nearest = target;
            }
        }
        if (nearest == null) {
            notify("build stuck: no reachable target");
            finish();
            return;
        }
        if (pathing().hasFailed()) {
            failedGoal = nearest;
            pathing().stop();
            idle++;
            if (idle > 6) {
                notify("build stuck near " + nearest.toShortString());
                finish();
            }
            return;
        }
        if (!pathing().isActive()) {
            pathing().setGoal(Goals.near(nearest.getX(), nearest.getY(), nearest.getZ(), 2.5));
        }
    }

    private boolean hasNeighbour(BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!mc().level.getBlockState(n).getCollisionShape(mc().level, n).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onStop() {
        pathing().stop();
    }
}
