package dev.novapath.core;

/** A pathfinding target. Heuristics must be cheap; they run millions of times. */
public interface Goal {
    boolean isInGoal(int x, int y, int z);

    double heuristic(int x, int y, int z);

    default String describe() {
        return getClass().getSimpleName();
    }
}
