package dev.novapath.core;

/** Keyboard directions relative to the player's current view. */
public enum MovementKeys {
    FORWARD(true, false, false, false),
    FORWARD_RIGHT(true, false, false, true),
    RIGHT(false, false, false, true),
    BACK_RIGHT(false, true, false, true),
    BACK(false, true, false, false),
    BACK_LEFT(false, true, true, false),
    LEFT(false, false, true, false),
    FORWARD_LEFT(true, false, true, false);

    private static final MovementKeys[] SECTORS = values();

    public final boolean forward;
    public final boolean backward;
    public final boolean left;
    public final boolean right;

    MovementKeys(boolean forward, boolean backward, boolean left, boolean right) {
        this.forward = forward;
        this.backward = backward;
        this.left = left;
        this.right = right;
    }

    public static MovementKeys toward(float heading, float cameraYaw) {
        double relativeYaw = ((double) heading - cameraYaw) % 360.0;
        int sector = (int) Math.floor((relativeYaw + 22.5) / 45.0);
        return SECTORS[Math.floorMod(sector, SECTORS.length)];
    }
}
