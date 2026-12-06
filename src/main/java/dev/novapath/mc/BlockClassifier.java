package dev.novapath.mc;

import dev.novapath.core.BlockFlags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Converts a live {@link BlockState} into a compact {@link BlockFlags} mask.
 * The pathfinder never touches Minecraft types, so everything interesting is
 * precomputed here once per snapshot cell.
 */
public final class BlockClassifier {
    private BlockClassifier() {
    }

    /** Result of classifying one cell. */
    public record Cell(int flags, int id, float hardness) {
    }

    public static Cell classify(BlockGetter level, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        int flags = 0;

        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) {
            flags |= BlockFlags.LIQUID;
            if (fluid.is(FluidTags.WATER)) {
                flags |= BlockFlags.WATER;
            } else if (fluid.is(FluidTags.LAVA)) {
                flags |= BlockFlags.LAVA;
            }
        }

        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            flags |= BlockFlags.PASSABLE;
        } else {
            double top = shape.max(Direction.Axis.Y);
            if (top >= 0.5) {
                flags |= BlockFlags.SOLID | BlockFlags.STANDABLE;
            } else {
                // Carpet, snow layer, low plants: the player walks straight over.
                flags |= BlockFlags.PASSABLE;
            }
        }

        // climbing
        if (block == Blocks.LADDER || block == Blocks.VINE
                || block == Blocks.TWISTING_VINES || block == Blocks.WEEPING_VINES
                || block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT
                || block == Blocks.SCAFFOLDING
                || state.is(BlockTags.CLIMBABLE)) {
            flags |= BlockFlags.CLIMBABLE | BlockFlags.PASSABLE;
        }
        if (block == Blocks.SCAFFOLDING) {
            flags |= BlockFlags.SCAFFOLD | BlockFlags.STANDABLE;
        }

        // safe landing / bounce
        if (block == Blocks.SHELF_MUSHROOM) {
            flags |= BlockFlags.BOUNCY | BlockFlags.STANDABLE;
        }
        if (block == Blocks.SLIME_BLOCK) {
            flags |= BlockFlags.BOUNCY;
        }

        // beds
        if (block == Blocks.STRAW_BED || state.is(BlockTags.BEDS)) {
            flags |= BlockFlags.BED | BlockFlags.STANDABLE;
        }

        // hazards / slow terrain
        if (block == Blocks.CACTUS) {
            flags |= BlockFlags.HAZARD;
        }
        if (block == Blocks.MAGMA_BLOCK) {
            flags |= BlockFlags.HAZARD;
        }
        if (block == Blocks.SULFUR_SPIKE) {
            flags |= BlockFlags.HAZARD;
        }
        if (block == Blocks.FIRE || block == Blocks.SOUL_FIRE || block == Blocks.CAMPFIRE
                || block == Blocks.SOUL_CAMPFIRE || state.is(BlockTags.FIRE)) {
            flags |= BlockFlags.DANGER | BlockFlags.PASSABLE;
        }
        if (block == Blocks.WITHER_ROSE) {
            flags |= BlockFlags.DANGER | BlockFlags.PASSABLE;
        }
        if (block == Blocks.SWEET_BERRY_BUSH) {
            flags |= BlockFlags.SWEET_BERRY | BlockFlags.DANGER | BlockFlags.SLOW | BlockFlags.PASSABLE;
        }
        if (block == Blocks.POWDER_SNOW) {
            flags |= BlockFlags.POWDER_SNOW | BlockFlags.SLOW | BlockFlags.PASSABLE;
        }
        if (block == Blocks.COBWEB) {
            flags |= BlockFlags.COBWEB | BlockFlags.SLOW | BlockFlags.PASSABLE;
        }
        if (block == Blocks.SOUL_SAND || block == Blocks.SOUL_SOIL) {
            flags |= BlockFlags.SOUL_SAND | BlockFlags.SLOW;
        }
        if (block == Blocks.MUD || block == Blocks.HONEY_BLOCK) {
            flags |= BlockFlags.SLOW;
        }

        // 26.2 sulfur caves
        if (block == Blocks.POTENT_SULFUR) {
            flags |= BlockFlags.GEYSER;
        }
        if (block == Blocks.SULFUR || block == Blocks.SULFUR_SPIKE) {
            flags |= BlockFlags.NOXIOUS;
        }

        // sensors
        if (block == Blocks.SCULK_SENSOR || block == Blocks.CALIBRATED_SCULK_SENSOR) {
            flags |= BlockFlags.SENSOR;
        }

        // structural shape flags
        if (state.is(BlockTags.LEAVES)) {
            flags |= BlockFlags.LEAVES;
        }
        if (state.is(BlockTags.FENCES) || block instanceof net.minecraft.world.level.block.FenceGateBlock) {
            flags |= BlockFlags.FENCE;
        }
        if (state.is(BlockTags.SLABS)) {
            flags |= BlockFlags.SLAB;
        }
        if (state.is(BlockTags.STAIRS)) {
            flags |= BlockFlags.STAIRS;
        }
        if (state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
                || block instanceof net.minecraft.world.level.block.FenceGateBlock) {
            flags |= BlockFlags.DOOR;
        }
        if (state.getLightEmission() > 0) {
            flags |= BlockFlags.LIGHT;
        }

        // breakability
        float hardness = state.getDestroySpeed(level, pos);
        boolean fluidOnly = fluid.isEmpty()
                ? false
                : state.getBlock() == Blocks.WATER || state.getBlock() == Blocks.LAVA;
        if (!state.isAir() && !fluidOnly) {
            if (hardness < 0 || block == Blocks.BEDROCK || block == Blocks.BARRIER
                    || block == Blocks.END_PORTAL_FRAME) {
                flags |= BlockFlags.UNBREAKABLE;
                hardness = -1.0F;
            } else {
                flags |= BlockFlags.BREAKABLE;
            }
        } else {
            hardness = 0.0F;
        }

        return new Cell(flags, Block.getId(state), hardness);
    }
}
