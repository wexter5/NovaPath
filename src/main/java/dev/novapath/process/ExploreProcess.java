package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.goals.Goals;

import java.util.Random;

/** Walks outward on an expanding spiral, replanning at every waypoint. */
public final class ExploreProcess extends Process {
    private final Random random = new Random();
    private final int radius;
    private double angle;
    private int distance = 24;
    private int nextIn;

    public ExploreProcess(ClientRuntime rt, int radius) {
        super(rt);
        this.radius = radius;
        this.angle = rt.mc().player == null ? 0 : Math.toRadians(rt.mc().player.getYRot());
    }

    @Override
    public String name() {
        return "explore";
    }

    @Override
    public void tick() {
        if (mc().player == null || mc().level == null) {
            finish();
            return;
        }
        if (nextIn > 0) {
            nextIn--;
            return;
        }
        boolean needNew = !pathing().isActive()
                || pathing().justArrived()
                || pathing().hasFailed();
        if (!needNew) {
            return;
        }
        if (pathing().hasFailed() && settings().debug) {
            notify("explore waypoint unreachable, turning");
        }
        angle += 0.6 + random.nextDouble() * 0.5;
        if (distance < radius) {
            distance += 12;
        } else if (random.nextInt(6) == 0) {
            distance = Math.max(16, distance - 24);
        }
        int tx = (int) Math.floor(mc().player.getX() + Math.cos(angle) * distance);
        int tz = (int) Math.floor(mc().player.getZ() + Math.sin(angle) * distance);
        pathing().setGoal(Goals.xz(tx, tz));
        nextIn = 20;
    }
}
