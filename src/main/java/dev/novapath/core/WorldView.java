package dev.novapath.core;

/**
 * Read-only snapshot of the world as seen by the pathfinder. Implementations
 * must be cheap and thread safe: the search runs on a background worker while
 * the client keeps mutating the real world.
 */
public interface WorldView {
    int minY();

    int maxY();

    /** True if the whole column is loaded and can be trusted. */
    boolean isLoaded(int x, int z);

    /** {@link BlockFlags} mask of the block at the given position. */
    int flags(int x, int y, int z);

    /** Stable numeric id, used for scanning and debugging. */
    int blockId(int x, int y, int z);

    /** Seconds to break this block by hand, 0 for instant, -1 for unbreakable. */
    default double hardness(int x, int y, int z) {
        return 0.0;
    }

    default boolean inWorld(int y) {
        return y >= minY() && y < maxY();
    }
}
