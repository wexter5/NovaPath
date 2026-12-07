package dev.novapath.mc;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Minimal block-placement helper shared by processes. */
public final class Placement {
    private Placement() {
    }

    public static int findBlockSlot(LocalPlayer player) {
        int current = player.getInventory().getSelectedSlot();
        if (isBlock(player.getInventory().getItem(current))) {
            return current;
        }
        for (int i = 0; i < 9; i++) {
            if (isBlock(player.getInventory().getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isBlock(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem;
    }

    /** Finds the first visible face that places into the target cell. */
    public static BlockHitResult supportFace(Level level, LocalPlayer player, BlockPos target) {
        return supportFace(level, player, target, false);
    }

    public static BlockHitResult supportFace(Level level, LocalPlayer player, BlockPos target, boolean replaceWater) {
        if (!level.hasChunkAt(target) || !level.getBlockState(target).canBeReplaced()) {
            return null;
        }
        var fluid = level.getFluidState(target);
        if (!fluid.isEmpty() && !(replaceWater && fluid.is(FluidTags.WATER))) {
            return null;
        }
        Vec3 eye = player.getEyePosition();
        double range = player.blockInteractionRange();
        for (Direction offset : Direction.values()) {
            BlockPos neighbor = target.relative(offset);
            if (!level.hasChunkAt(neighbor) || !player.isWithinBlockInteractionRange(neighbor, 0.0)) {
                continue;
            }
            BlockState state = level.getBlockState(neighbor);
            if (!state.getFluidState().isEmpty() || state.getCollisionShape(level, neighbor).isEmpty()) {
                continue;
            }
            Direction face = offset.getOpposite();
            Vec3 normal = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
            Vec3 point = Vec3.atCenterOf(neighbor).add(normal.scale(0.5));
            if (eye.subtract(point).dot(normal) <= 0.0) {
                continue;
            }
            Vec3 probe = point.subtract(normal.scale(0.01));
            if (face.getAxis().isHorizontal()) {
                probe = probe.add(0, 0.4, 0);
            }
            var hit = level.clip(new ClipContext(eye, probe, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(neighbor)
                    && hit.getDirection() == face && eye.distanceToSqr(hit.getLocation()) <= range * range) {
                return hit;
            }
        }
        return null;
    }

    /** Places one block at {@code target} against any adjacent solid face. */
    public static boolean place(Level level, LocalPlayer player, MultiPlayerGameMode gameMode, BlockPos target) {
        if (level == null || player == null || gameMode == null) {
            return false;
        }
        int slot = findBlockSlot(player);
        if (slot < 0) {
            return false;
        }
        BlockPos ref = null;
        Direction face = null;
        for (Direction d : Direction.values()) {
            BlockPos cand = target.relative(d);
            BlockState st = level.getBlockState(cand);
            if (!st.getFluidState().isEmpty()) {
                continue;
            }
            if (st.getCollisionShape(level, cand).isEmpty()) {
                continue;
            }
            ref = cand;
            face = d.getOpposite();
            break;
        }
        if (ref == null) {
            return false;
        }
        if (player.getInventory().getSelectedSlot() != slot) {
            player.getInventory().setSelectedSlot(slot);
        }
        Vec3 center = Vec3.atCenterOf(ref);
        Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, ref, false));
        return true;
    }
}
