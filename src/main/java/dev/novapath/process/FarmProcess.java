package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.goals.Goals;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Random;

/** Harvests mature vanilla crops and moves on when an area is empty. */
public final class FarmProcess extends Process {
    private final Random random = new Random();
    private MineProcess inner;
    private boolean roaming;

    public FarmProcess(ClientRuntime rt) {
        super(rt);
        this.inner = newProcess();
    }

    private MineProcess newProcess() {
        return new MineProcess(rt, FarmProcess::isMature, "crops", -1);
    }

    public static boolean isMature(BlockState state) {
        if (state.getBlock() instanceof CropBlock crop) {
            return crop.isMaxAge(state);
        }
        if (state.getBlock() instanceof NetherWartBlock) {
            return state.getValue(NetherWartBlock.AGE) >= 3;
        }
        return false;
    }

    @Override
    public String name() {
        return "farm";
    }

    @Override
    public void tick() {
        if (mc().player == null || mc().level == null) {
            finish();
            return;
        }
        if (roaming) {
            if (pathing().justArrived() || pathing().hasFailed() || !pathing().isActive()) {
                roaming = false;
                inner = newProcess();
            }
            return;
        }
        inner.tick();
        if (inner.isFinished()) {
            roaming = true;
            int tx = (int) Math.floor(mc().player.getX() + (random.nextDouble() - 0.5) * 32);
            int tz = (int) Math.floor(mc().player.getZ() + (random.nextDouble() - 0.5) * 32);
            pathing().setGoal(Goals.xz(tx, tz));
        }
    }

    @Override
    public void onStop() {
        inner.onStop();
    }
}
