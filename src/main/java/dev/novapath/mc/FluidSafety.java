package dev.novapath.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;

public final class FluidSafety {
    private FluidSafety() {
    }

    public static boolean canBreak(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !level.getFluidState(pos).isEmpty()) {
            return false;
        }
        for (Direction side : Direction.values()) {
            if (side == Direction.DOWN) {
                continue;
            }
            BlockPos neighbor = pos.relative(side);
            var fluid = level.getFluidState(neighbor);
            if (!level.hasChunkAt(neighbor) || fluid.is(FluidTags.WATER) || fluid.is(FluidTags.LAVA)) {
                return false;
            }
        }
        return true;
    }
}
