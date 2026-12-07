package dev.novapath.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

/** Keeps the player's view independent while elytra physics follows the autopilot. */
public final class FlightLook {
    private LocalPlayer pilot;
    private float yaw;
    private float pitch;

    public void begin(LocalPlayer player) {
        if (pilot != player) {
            pilot = player;
            yaw = player.getYRot();
            pitch = player.getXRot();
        }
    }

    public boolean controls(LocalPlayer player) {
        return pilot != null && pilot == player;
    }

    public void turn(double horizontal, double vertical) {
        yaw = Mth.wrapDegrees(yaw + (float) horizontal * 0.15F);
        pitch = Mth.clamp(pitch + (float) vertical * 0.15F, -90.0F, 90.0F);
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public void end(LocalPlayer player) {
        if (pilot != null && pilot == player) {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
        pilot = null;
    }
}
