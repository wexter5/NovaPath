package dev.novapath.pathing;

import net.minecraft.client.Options;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * Input replacement installed on the local player while NovaPath is in control.
 * Setting {@link #override} makes the player ignore the physical keyboard and
 * follow the executor instead.
 */
public final class NovaInput extends KeyboardInput {
    public volatile boolean override;
    public volatile boolean forward;
    public volatile boolean backward;
    public volatile boolean left;
    public volatile boolean right;
    public volatile boolean jump;
    public volatile boolean shift;
    public volatile boolean sprint;

    public NovaInput(Options options) {
        super(options);
    }

    @Override
    public void tick() {
        if (override) {
            refresh();
        } else {
            super.tick();
        }
    }

    /** Recomputes key presses and the move vector from the desired flags. */
    public void refresh() {
        keyPresses = new Input(forward, backward, left, right, jump, shift, sprint);
        float fi = (forward ? 1.0F : 0.0F) - (backward ? 1.0F : 0.0F);
        float li = (left ? 1.0F : 0.0F) - (right ? 1.0F : 0.0F);
        float len = (float) Math.sqrt(fi * fi + li * li);
        moveVector = len < 1.0E-6F ? Vec2.ZERO : new Vec2(li / len, fi / len);
    }

    /** Converts a world heading into movement relative to the unchanged camera. */
    public void refreshHeading(float heading, float cameraYaw) {
        refresh();
        double angle = Math.toRadians(heading - cameraYaw);
        if (forward) {
            moveVector = new Vec2((float) -Math.sin(angle), (float) Math.cos(angle));
        }
    }

    public void clear() {
        forward = false;
        backward = false;
        left = false;
        right = false;
        jump = false;
        shift = false;
        sprint = false;
        if (override) {
            refresh();
        }
    }

    public void release() {
        override = false;
        clear();
    }
}
