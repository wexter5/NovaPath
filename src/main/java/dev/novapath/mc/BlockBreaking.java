package dev.novapath.mc;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;

/** Uses the game mode's held-attack loop and its normal block-break cooldown. */
public final class BlockBreaking {
    private BlockBreaking() {
    }

    public static boolean supportsPlayer(LocalPlayer player, BlockPos pos) {
        var bounds = player.getBoundingBox();
        return pos.getY() < bounds.minY && pos.getY() + 1 >= bounds.minY - 0.1
                && pos.getX() < bounds.maxX && pos.getX() + 1 > bounds.minX
                && pos.getZ() < bounds.maxZ && pos.getZ() + 1 > bounds.minZ;
    }

    public static boolean hold(MultiPlayerGameMode gameMode, LocalPlayer player, BlockPos pos, Direction face) {
        if (player.isUsingItem() || !gameMode.continueDestroyBlock(pos, face)) {
            return false;
        }
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
        return true;
    }

    public static void selectTool(LocalPlayer player, BlockState state) {
        if (player.getAbilities().instabuild) {
            return;
        }
        var inventory = player.getInventory();
        int best = inventory.getSelectedSlot();
        for (int slot = 0; slot < 9; slot++) {
            var tool = inventory.getItem(slot);
            var current = inventory.getItem(best);
            boolean correct = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
            boolean currentCorrect = !state.requiresCorrectToolForDrops() || current.isCorrectToolForDrops(state);
            if ((correct && !currentCorrect)
                    || (correct == currentCorrect && tool.getDestroySpeed(state) > current.getDestroySpeed(state))) {
                best = slot;
            }
        }
        if (best != inventory.getSelectedSlot()) {
            inventory.setSelectedSlot(best);
        }
    }
}
