package dev.novapath.core;

/** Result of one search. {@code failureReason} is null on success. */
public record PathResult(Path path, boolean complete, long visited, long elapsedMs, String failureReason) {
    public boolean hasPath() {
        return path != null && !path.isEmpty();
    }

    public static PathResult failure(String reason, long visited, long elapsedMs) {
        return new PathResult(Path.EMPTY, false, visited, elapsedMs, reason);
    }
}
