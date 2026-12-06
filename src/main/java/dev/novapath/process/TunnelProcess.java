package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.mc.BlockAccess;
import dev.novapath.mc.BlockBreaking;
import dev.novapath.mc.FluidSafety;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Digs a straight tunnel using manual control. */
public final class TunnelProcess extends Process {
    private final int width;
    private final int height;
    private final int length;
    private Direction dir;
    private float yaw;
    private double startX;
    private double startZ;
    private BlockPos digging;
    private boolean breakingStarted;
    private int guard;

    public TunnelProcess(ClientRuntime rt, int height, int width, int length) {
        super(rt);
        this.height = Math.max(2, Math.min(5, height));
        int w = Math.max(1, width);
        this.width = w % 2 == 0 ? w + 1 : w;
        this.length = Math.max(0, length);
    }

    public boolean isBreaking() {
        return breakingStarted;
    }

    @Override
    public String name() {
        return "tunnel " + width + "x" + height;
    }

    @Override
    public void onStart() {
        var p = mc().player;
        if (p == null) {
            finish();
            return;
        }
        yaw = p.getYRot();
        dir = Direction.fromYRot(yaw);
        startX = p.getX();
        startZ = p.getZ();
        pathing().manualStart(yaw);
    }

    @Override
    public void tick() {
        var p = mc().player;
        if (p == null || mc().level == null || mc().gameMode == null) {
            finish();
            return;
        }
        if (++guard > 20 * 60 * 10) {
            notify("tunnel timed out");
            pathing().manualStop();
            finish();
            return;
        }

        if (digging != null) {
            BlockState state = mc().level.getBlockState(digging);
            if (state.isAir() || state.getCollisionShape(mc().level, digging).isEmpty()) {
                mc().gameMode.stopDestroyBlock();
                digging = null;
                breakingStarted = false;
            } else {
                if (state.getDestroySpeed(mc().level, digging) < 0) {
                    notify("blocked by unbreakable " + state.getBlock().getName().getString());
                    pathing().manualStop();
                    finish();
                    return;
                }
                Direction face = BlockAccess.visibleFace(p, digging);
                if (face == null || !FluidSafety.canBreak(mc().level, digging) || BlockBreaking.supportsPlayer(p, digging)) {
                    notify("tunnel stopped: unsafe or obstructed face at " + digging.toShortString());
                    finish();
                    return;
                }
                if (!breakingStarted && settings().autoTool) {
                    BlockBreaking.selectTool(p, state);
                }
                breakingStarted |= BlockBreaking.hold(mc().gameMode, p, digging, face);
                pathing().manualMove(yaw, false, false, false, false);
                return;
            }
        }

        BlockPos base = p.blockPosition().relative(dir);
        Direction side = dir.getClockWise();
        int half = width / 2;
        for (int w = -half; w <= half; w++) {
            BlockPos column = base.relative(side, w);
            for (int dy = 0; dy < height; dy++) {
                BlockPos pos = column.above(dy);
                if (!mc().level.hasChunkAt(pos) || !mc().level.getFluidState(pos).isEmpty()) {
                    notify("tunnel stopped at liquid or unloaded terrain");
                    finish();
                    return;
                }
                if (blocking(pos)) {
                    digging = pos;
                    breakingStarted = false;
                    pathing().manualMove(yaw, false, false, false, false);
                    return;
                }
            }
        }

        double traveled = Math.sqrt((p.getX() - startX) * (p.getX() - startX)
                + (p.getZ() - startZ) * (p.getZ() - startZ));
        if (traveled >= length) {
            notify("tunnel complete (" + (int) traveled + " blocks)");
            pathing().manualStop();
            finish();
            return;
        }
        BlockPos floor = base.below();
        if (settings().safeFall && mc().level.getBlockState(floor).getCollisionShape(mc().level, floor).isEmpty()) {
            notify("tunnel stopped: no ground ahead");
            finish();
            return;
        }
        pathing().manualMove(yaw, true, false, settings().allowSprint, false);
    }

    private boolean blocking(BlockPos pos) {
        BlockState state = mc().level.getBlockState(pos);
        if (state.isAir() || state.is(BlockTags.CLIMBABLE)) {
            return false;
        }
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(mc().level, pos);
        return !shape.isEmpty();
    }

    @Override
    public void onStop() {
        if (mc().gameMode != null) {
            mc().gameMode.stopDestroyBlock();
        }
        pathing().manualStop();
    }
}
