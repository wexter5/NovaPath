package dev.novapath.mc;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Checks the actual crosshair ray independently of the player's camera angle. */
public final class BlockAccess {
    private BlockAccess() {
    }

    public static Direction visibleFace(LocalPlayer player, BlockPos target) {
        if (!player.level().hasChunkAt(target) || !player.isWithinBlockInteractionRange(target, 0.0)) {
            return null;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(target);
        double range = player.blockInteractionRange();
        for (Direction side : Direction.values()) {
            Vec3 point = center.add(side.getStepX() * 0.45, side.getStepY() * 0.45, side.getStepZ() * 0.45);
            var hit = player.level().clip(new ClipContext(eye, point,
                    ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target)
                    && eye.distanceToSqr(hit.getLocation()) <= range * range) {
                return hit.getDirection();
            }
        }
        return null;
    }
}
