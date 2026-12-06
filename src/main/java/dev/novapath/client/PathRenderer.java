package dev.novapath.client;

import dev.novapath.core.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;

/** Particle rendering of the current path and a breadcrumb trail. */
public final class PathRenderer {
    private final ClientRuntime rt;
    private int trailTicks;
    private int pathTicks;

    public PathRenderer(ClientRuntime rt) {
        this.rt = rt;
    }

    public void tick() {
        Minecraft mc = rt.mc();
        if (mc.player == null || mc.level == null) {
            return;
        }
        int every = Math.max(1, rt.settings().trailEveryTicks);
        if (rt.settings().renderTrail && ++trailTicks >= every) {
            trailTicks = 0;
            mc.level.addParticle(ParticleTypes.END_ROD,
                    mc.player.getX(), mc.player.getY() + 0.1, mc.player.getZ(), 0, 0, 0);
        }
        if (!rt.settings().renderPath) {
            return;
        }
        Path path = rt.pathing().currentPath();
        if (path == null || path.isEmpty()) {
            return;
        }
        if (++pathTicks < every) {
            return;
        }
        pathTicks = 0;
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        int shown = 0;
        for (int i = 0; i < path.size() && shown < 28; i++) {
            double dx = path.x(i) + 0.5 - px;
            double dz = path.z(i) + 0.5 - pz;
            if (dx * dx + dz * dz > 28 * 28) {
                continue;
            }
            mc.level.addParticle(ParticleTypes.END_ROD,
                    path.x(i) + 0.5, path.y(i) + 0.12, path.z(i) + 0.5, 0, 0, 0);
            shown++;
        }
    }
}
