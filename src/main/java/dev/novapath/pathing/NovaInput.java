package dev.novapath.pathing;

import dev.novapath.core.MovementKeys;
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

    public void refresh() {
        applyKeys(forward, backward, left, right, sprint);
    }

    /** Resolves the route heading to the closest keyboard direction relative to the camera. */
    public void refreshHeading(float heading, float cameraYaw) {
        if (!forward) {
            refresh();
            return;
        }
        MovementKeys keys = MovementKeys.toward(heading, cameraYaw);
        applyKeys(keys.forward, keys.backward, keys.left, keys.right, sprint && keys.forward && !shift);
    }

    private void applyKeys(boolean forward, boolean backward, boolean left, boolean right, boolean sprint) {
        keyPresses = new Input(forward, backward, left, right, jump, shift, sprint);
        float forwardImpulse = (forward ? 1.0F : 0.0F) - (backward ? 1.0F : 0.0F);
        float leftImpulse = (left ? 1.0F : 0.0F) - (right ? 1.0F : 0.0F);
        moveVector = new Vec2(leftImpulse, forwardImpulse).normalized();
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
