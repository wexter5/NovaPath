package dev.novapath.core;

import java.util.Arrays;

/** Immutable path: feet positions plus cumulative cost. */
public final class Path {
    public static final Path EMPTY = new Path(new int[0], new int[0], new int[0], new double[0], 0, 0, 0, false, null);

    private final int[] x;
    private final int[] y;
    private final int[] z;
    private final double[] cost;
    private final int startIndex;
    private final long elapsedMs;
    private final long visited;
    private final boolean complete;
    private final Goal goal;

    public Path(int[] x, int[] y, int[] z, double[] cost, int startIndex, long elapsedMs, long visited, boolean complete, Goal goal) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.cost = cost;
        this.startIndex = startIndex;
        this.elapsedMs = elapsedMs;
        this.visited = visited;
        this.complete = complete;
        this.goal = goal;
    }

    public int size() {
        return x.length;
    }

    public boolean isEmpty() {
        return x.length == 0;
    }

    public boolean complete() {
        return complete;
    }

    public int startIndex() {
        return startIndex;
    }

    public long elapsedMs() {
        return elapsedMs;
    }

    public long visited() {
        return visited;
    }

    public Goal goal() {
        return goal;
    }

    public int x(int i) {
        return x[i];
    }

    public int y(int i) {
        return y[i];
    }

    public int z(int i) {
        return z[i];
    }

    /** Last node on the same level and heading, up to maxSteps beyond index. */
    public int straightRunEnd(int index, int maxSteps) {
        if (index <= 0 || index >= size() || y[index - 1] != y[index]) {
            return index;
        }
        int dx = x[index] - x[index - 1];
        int dz = z[index] - z[index - 1];
        if ((dx == 0 && dz == 0) || Math.abs(dx) > 1 || Math.abs(dz) > 1) {
            return index;
        }
        int end = index;
        while (end - index < maxSteps && end + 1 < size() && y[end + 1] == y[index]
                && x[end + 1] - x[end] == dx && z[end + 1] - z[end] == dz) {
            end++;
        }
        return end;
    }

    public double cost(int i) {
        return cost[i];
    }

    public double totalCost() {
        return cost.length == 0 ? 0 : cost[cost.length - 1];
    }

    public int lastX() {
        return x[x.length - 1];
    }

    public int lastY() {
        return y[y.length - 1];
    }

    public int lastZ() {
        return z[z.length - 1];
    }

    /** Horizontal length in blocks, ignoring vertical. */
    public double horizontalLength() {
        double total = 0;
        for (int i = 1; i < x.length; i++) {
            double dx = x[i] - x[i - 1];
            double dz = z[i] - z[i - 1];
            total += Math.sqrt(dx * dx + dz * dz);
        }
        return total;
    }

    /**
     * Cut everything before {@code index}. Used when the executor advances.
     * The returned path keeps the same coordinates and re-bases cumulative cost.
     */
    public Path subPath(int index) {
        if (index <= 0) {
            return this;
        }
        if (index >= x.length) {
            return EMPTY;
        }
        int n = x.length - index;
        int[] nx = new int[n];
        int[] ny = new int[n];
        int[] nz = new int[n];
        double[] nc = new double[n];
        double base = cost[index];
        for (int i = 0; i < n; i++) {
            nx[i] = x[index + i];
            ny[i] = y[index + i];
            nz[i] = z[index + i];
            nc[i] = cost[index + i] - base;
        }
        return new Path(nx, ny, nz, nc, 0, elapsedMs, visited, complete, goal);
    }

    @Override
    public String toString() {
        return "Path[nodes=" + x.length + ", cost=" + String.format(java.util.Locale.ROOT, "%.2f", totalCost())
                + ", complete=" + complete + ", visited=" + visited + ", ms=" + elapsedMs + "]";
    }

    public static Path of(int[] x, int[] y, int[] z) {
        double[] c = new double[x.length];
        double total = 0;
        for (int i = 1; i < x.length; i++) {
            double dx = x[i] - x[i - 1];
            double dy = y[i] - y[i - 1];
            double dz = z[i] - z[i - 1];
            total += Math.sqrt(dx * dx + dy * dy + dz * dz);
            c[i] = total;
        }
        return new Path(x.clone(), y.clone(), z.clone(), c, 0, 0, 0, true, null);
    }

    public Path reversedCopy() {
        int n = x.length;
        int[] nx = new int[n];
        int[] ny = new int[n];
        int[] nz = new int[n];
        double[] nc = new double[n];
        for (int i = 0; i < n; i++) {
            nx[i] = x[n - 1 - i];
            ny[i] = y[n - 1 - i];
            nz[i] = z[n - 1 - i];
        }
        double total = 0;
        nc[0] = 0;
        for (int i = 1; i < n; i++) {
            double dx = nx[i] - nx[i - 1];
            double dy = ny[i] - ny[i - 1];
            double dz = nz[i] - nz[i - 1];
            total += Math.sqrt(dx * dx + dy * dy + dz * dz);
            nc[i] = total;
        }
        return new Path(nx, ny, nz, nc, 0, elapsedMs, visited, complete, goal);
    }

    public PathResult asResult() {
        return new PathResult(this, complete, visited, elapsedMs, null);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Path other) || other.x.length != x.length) {
            return false;
        }
        return Arrays.equals(x, other.x) && Arrays.equals(y, other.y) && Arrays.equals(z, other.z);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(x) * 31 + Arrays.hashCode(z);
    }
}
