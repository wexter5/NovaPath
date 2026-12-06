package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.stream.Collectors;

/** Boat leg of a #goto, using normal item use, interaction and paddle input. */
final class BoatProcess {
    private enum Stage { WALK, SPAWN, BOARD, SAIL, DISEMBARK }

    private final ClientRuntime rt;
    private final double x;
    private final double z;
    private Stage stage = Stage.WALK;
    private Set<Integer> existingBoats = Set.of();
    private Vec3 launch;
    private int ticks;
    private int scanDelay;
    private double bestDistance = Double.POSITIVE_INFINITY;

    BoatProcess(ClientRuntime rt, int x, int z) {
        this.rt = rt;
        this.x = x + 0.5;
        this.z = z + 0.5;
    }

    boolean active() {
        return stage != Stage.WALK;
    }

    private AbstractBoat controlledBoat() {
        var player = rt.mc().player;
        return player.getVehicle() instanceof AbstractBoat boat
                && boat.getControllingPassenger() == player ? boat : null;
    }

    boolean tick() {
        var mc = rt.mc();
        var player = mc.player;
        AbstractBoat ridden = controlledBoat();
        if (stage == Stage.DISEMBARK) {
            if (ridden == null) {
                return walkAgain();
            }
            return true;
        }

        if (ridden != null) {
            if (stage != Stage.SAIL) {
                rt.pathing().stop();
                stage = Stage.SAIL;
                ticks = 0;
                bestDistance = Double.POSITIVE_INFINITY;
            }
            double distance = Math.hypot(x - ridden.getX(), z - ridden.getZ());
            if (distance <= 0.65) {
                stage = Stage.DISEMBARK;
            } else if (distance < bestDistance - 0.2) {
                bestDistance = distance;
                ticks = 0;
            } else if (++ticks >= 60) {
                stage = Stage.DISEMBARK;
            }
            return true;
        }

        if (stage == Stage.SAIL) {
            return walkAgain();
        }
        if (stage == Stage.SPAWN || stage == Stage.BOARD) {
            if (--ticks <= 0) {
                return walkAgain();
            }
            if (stage == Stage.SPAWN) {
                var spawned = mc.level.getEntitiesOfClass(AbstractBoat.class, new AABB(launch, launch).inflate(2),
                        boat -> !existingBoats.contains(boat.getId()) && !boat.isVehicle()
                                && player.isWithinEntityInteractionRange(boat, 0) && player.hasLineOfSight(boat));
                if (!spawned.isEmpty()) {
                    AbstractBoat boat = spawned.getFirst();
                    mc.gameMode.interact(player, boat,
                            new EntityHitResult(boat, boat.getBoundingBox().getCenter()), InteractionHand.MAIN_HAND);
                    stage = Stage.BOARD;
                    ticks = 40;
                }
            }
            return true;
        }

        if (scanDelay > 0) {
            scanDelay--;
            return false;
        }
        scanDelay = 10;
        if (player.isPassenger() || mc.gui.screen() != null || player.containerMenu != player.inventoryMenu) {
            return false;
        }
        int slot = boatSlot();
        if (slot < 0 && !(player.getOffhandItem().getItem() instanceof BoatItem)) {
            return false;
        }
        Vec3 water = findLaunch();
        if (water == null || (launch != null && launch.distanceToSqr(water) < 36)) {
            return false;
        }
        existingBoats = mc.level.getEntitiesOfClass(AbstractBoat.class, new AABB(water, water).inflate(3))
                .stream().map(AbstractBoat::getId).collect(Collectors.toSet());
        rt.pathing().stop();
        launch = water;
        useBoat(slot, water);
        stage = Stage.SPAWN;
        ticks = 40;
        return true;
    }

    private boolean walkAgain() {
        stage = Stage.WALK;
        scanDelay = 100;
        existingBoats = Set.of();
        rt.pathing().releaseInput();
        return false;
    }

    private int boatSlot() {
        var inventory = rt.mc().player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getItem(slot).getItem() instanceof BoatItem) {
                return slot;
            }
        }
        return -1;
    }

    private Vec3 findLaunch() {
        var mc = rt.mc();
        var player = mc.player;
        double dx = x - player.getX();
        double dz = z - player.getZ();
        double distance = Math.hypot(dx, dz);
        if (distance < 7) {
            return null;
        }
        for (int step = 1; step <= 4; step++) {
            int wx = Mth.floor(player.getX() + dx * step / distance);
            int wz = Mth.floor(player.getZ() + dz * step / distance);
            for (int dy = 0; dy >= -2; dy--) {
                BlockPos pos = new BlockPos(wx, player.getBlockY() + dy, wz);
                if (!waterAt(pos) || waterAt(pos.above())) {
                    continue;
                }
                BlockPos ahead = BlockPos.containing(player.getX() + dx * (step + 4) / distance,
                        pos.getY(), player.getZ() + dz * (step + 4) / distance);
                if (!waterAt(ahead)) {
                    continue;
                }
                Vec3 probe = Vec3.atCenterOf(pos);
                if (player.getEyePosition().distanceToSqr(probe) > 20.25) {
                    continue;
                }
                var hit = mc.level.clip(new ClipContext(player.getEyePosition(), probe,
                        ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
                if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
                    return probe;
                }
            }
        }
        return null;
    }

    private boolean waterAt(BlockPos pos) {
        var level = rt.mc().level;
        return level.hasChunkAt(pos) && level.getFluidState(pos).is(FluidTags.WATER)
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private void useBoat(int slot, Vec3 target) {
        var mc = rt.mc();
        var player = mc.player;
        var inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        Vec3 delta = target.subtract(player.getEyePosition());
        boolean swapped = slot >= 9;
        if (swapped) {
            mc.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, selected, ContainerInput.SWAP, player);
        } else if (slot >= 0) {
            inventory.setSelectedSlot(slot);
        }
        try {
            player.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90));
            player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
            mc.gameMode.useItem(player, slot < 0 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
            if (swapped) {
                mc.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, selected, ContainerInput.SWAP, player);
            } else {
                inventory.setSelectedSlot(selected);
            }
        }
    }

    boolean applyInput() {
        if (!active()) {
            return false;
        }
        var input = rt.pathing().input();
        input.override = true;
        input.clear();
        AbstractBoat boat = controlledBoat();
        if (boat != null && stage == Stage.DISEMBARK) {
            input.shift = true;
        } else if (boat != null && stage == Stage.SAIL) {
            double dx = x - boat.getX();
            double dz = z - boat.getZ();
            double turn = Mth.wrapDegrees(Math.toDegrees(Math.atan2(dz, dx)) - 90 - boat.getYRot());
            input.left = turn < -5;
            input.right = turn > 5;
            input.forward = Math.abs(turn) < 40 && Math.hypot(dx, dz) > 0.65;
        }
        input.refresh();
        return true;
    }
}
