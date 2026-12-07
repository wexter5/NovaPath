package dev.novapath.core;

/** Tracks real progress toward a single route node instead of total distance moved. */
public final class StepProgress {
    private static final double MIN_IMPROVEMENT = 0.07;
    private static final int MAX_JUMPS = 2;

    private double bestDistance = Double.POSITIVE_INFINITY;
    private int idleTicks;
    private int jumps;

    public void reset() {
        bestDistance = Double.POSITIVE_INFINITY;
        idleTicks = 0;
        jumps = 0;
    }

    public boolean stalled(double distance, int timeoutTicks) {
        if (distance + MIN_IMPROVEMENT < bestDistance) {
            bestDistance = distance;
            idleTicks = 0;
        } else {
            idleTicks++;
        }
        return idleTicks >= timeoutTicks;
    }

    public void recordJump() {
        jumps++;
    }

    public boolean outOfJumps() {
        return jumps >= MAX_JUMPS;
    }
}
