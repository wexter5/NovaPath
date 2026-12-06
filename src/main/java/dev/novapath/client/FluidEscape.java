package dev.novapath.client;

import dev.novapath.mc.PlayerVitals;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Temporary movement control while an automated player is at risk of drowning or burning in lava. */
final class FluidEscape {
    private final ClientRuntime runtime;
    private Vec3 exit;
    private int refresh;
    private boolean active;

    FluidEscape(ClientRuntime runtime) {
        this.runtime = runtime;
    }

    boolean update(PlayerVitals vitals) {
        boolean lava = vitals.inLava() && (!runtime.settings().allowLava || !vitals.protectedFromLava());
        boolean drowning = vitals.submerged() && vitals.lowAir();
        if (!lava && !drowning) {
            if (active) {
                reset();
                runtime.pathing().recoverPosition();
            }
            return false;
        }
        if (!active) {
            active = true;
            runtime.pathing().releaseInput();
            runtime.pathing().recoverPosition();
            if (runtime.mc().gameMode != null) {
                runtime.mc().gameMode.stopDestroyBlock();
            }
            runtime.notify(lava ? "Lava detected. Trying to get out." : "Low air. Rising to breathe.");
        }
        if (refresh-- <= 0) {
            exit = findExit(runtime.mc().player, lava);
            refresh = 5;
        }
        return true;
    }

    boolean apply() {
        if (!active) {
            return false;
        }
        var player = runtime.mc().player;
        var input = runtime.pathing().input();
        input.override = true;
        input.clear();
        input.jump = true;
        if (exit != null) {
            double dx = exit.x - player.getX();
            double dz = exit.z - player.getZ();
            if (dx * dx + dz * dz > 0.1) {
                input.forward = true;
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                input.refreshHeading(yaw, player.getYRot());
                return true;
            }
        }
        input.refresh();
        return true;
    }

    boolean active() {
        return active;
    }

    void reset() {
        active = false;
        exit = null;
        refresh = 0;
        runtime.pathing().releaseInput();
    }

    private Vec3 findExit(LocalPlayer player, boolean lava) {
        var level = player.level();
        BlockPos from = player.blockPosition();
        Vec3 best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (int dy = 0; dy <= 4; dy++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dx = -4; dx <= 4; dx++) {
                    int distance = dx * dx + dz * dz;
                    if (distance > 16) {
                        continue;
                    }
                    BlockPos feet = from.offset(dx, dy, dz);
                    BlockPos head = feet.above();
                    if (!level.hasChunkAt(feet) || !level.getFluidState(head).isEmpty()
                            || level.getFluidState(feet).is(FluidTags.LAVA)
                            || !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                            || !level.getBlockState(head).getCollisionShape(level, head).isEmpty()) {
                        continue;
                    }
                    boolean stable = !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty();
                    double score = distance + dy * dy + (lava && !stable ? 16 : 0);
                    if (score >= bestScore) {
                        continue;
                    }
                    Vec3 target = Vec3.atCenterOf(head);
                    var ray = level.clip(new ClipContext(player.getEyePosition(), target,
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                    if (ray.getType() == HitResult.Type.MISS) {
                        best = target;
                        bestScore = score;
                    }
                }
            }
        }
        return best;
    }
}
