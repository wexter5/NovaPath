package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.goals.Goals;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.phys.EntityHitResult;

/** Approaches a cushion and waits for the server to confirm seating. */
public final class CushionProcess extends Process {
    private final Cushion cushion;
    private int confirmationTicks;

    public CushionProcess(ClientRuntime rt, Cushion cushion) {
        super(rt);
        this.cushion = cushion;
    }

    @Override
    public String name() {
        return "cushion sit";
    }

    @Override
    public void onStart() {
        var pos = cushion.blockPosition();
        pathing().setGoal(Goals.near(pos.getX(), pos.getY(), pos.getZ(), 1.5));
    }

    @Override
    public void tick() {
        var player = mc().player;
        if (player.getVehicle() == cushion) {
            notify("seated");
            finish();
        } else if (cushion.isRemoved() || cushion.isVehicle() || player.isPassenger()) {
            notify("cushion unavailable");
            finish();
        } else if (confirmationTicks > 0) {
            if (--confirmationTicks == 0) {
                notify("the server did not confirm seating");
                finish();
            }
        } else if (mc().gameMode != null && player.distanceToSqr(cushion) <= 4.0
                && player.hasLineOfSight(cushion)) {
            pathing().stop();
            mc().gameMode.interact(player, cushion,
                    new EntityHitResult(cushion, cushion.getBoundingBox().getCenter()), InteractionHand.MAIN_HAND);
            confirmationTicks = 40;
        } else if (pathing().hasFailed() || !pathing().isActive()) {
            notify("could not reach the cushion");
            finish();
        }
    }
}
