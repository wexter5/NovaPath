package dev.novapath.core;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A* over block feet positions with a Minecraft-aware movement set.
 * <p>
 * The search is deliberately incremental-friendly: if the world is not loaded
 * all the way to the goal it returns the best partial path found so far, and
 * the executor can continue once more chunks arrive.
 */
public final class AStarPathFinder {
    private static final int MIN = Integer.MIN_VALUE;

    private final PathSettings s;
    private final Map<Long, Set<Long>> blockedSteps;

    // Reused per expansion (finder is single-threaded).
    private double tmpExtra;
    private boolean tmpPlace;

    public AStarPathFinder(PathSettings settings) {
        this(settings, Map.of());
    }

    public AStarPathFinder(PathSettings settings, Map<Long, Set<Long>> blockedSteps) {
        this.s = settings;
        this.blockedSteps = blockedSteps;
    }

    public PathResult find(WorldView world, Goal goal, int sx, int sy, int sz, AtomicBoolean cancel) {
        long t0 = System.nanoTime();
        if (!world.isLoaded(sx, sz)) {
            return PathResult.failure("start chunk is not loaded", 0, 0);
        }
        if (!world.inWorld(sy) || !world.inWorld(sy + 1)) {
            return PathResult.failure("start is outside of the world", 0, 0);
        }

        NodeTable table = new NodeTable(1 << 14);
        LongHeap open = new LongHeap();

        long startKey = key(sx, sy, sz);
        int startIdx = table.getOrInsert(startKey);
        table.setG(startIdx, 0);
        double startH = goal.heuristic(sx, sy, sz);
        open.push(startH, startKey, 0);

        long bestKey = startKey;
        double bestH = startH;
        double bestG = 0;
        long visited = 0;
        long timeoutNanos = Math.max(50, s.timeoutMs) * 1_000_000L;
        long polled = 0;
        String reason = "no path";

        while (!open.isEmpty()) {
            if ((polled++ & 255) == 0) {
                if (cancel.get()) {
                    reason = "cancelled";
                    break;
                }
                if (System.nanoTime() - t0 >= timeoutNanos) {
                    reason = "timeout";
                    break;
                }
            }
            long key = open.key();
            double queuedG = open.g();
            open.pop();
            int idx = table.find(key);
            if (idx < 0) {
                continue;
            }
            if (table.isClosed(idx)) {
                continue;
            }
            if (queuedG != table.g(idx)) {
                continue; // stale heap entry
            }
            table.close(idx);
            visited++;

            int x = keyX(key);
            int y = keyY(key);
            int z = keyZ(key);
            double g = table.g(idx);

            if (goal.isInGoal(x, y, z)) {
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                Path path = reconstruct(table, idx, true, goal, visited, ms);
                return new PathResult(path, true, visited, ms, null);
            }

            double h = goal.heuristic(x, y, z);
            if (h < bestH - 1e-9 || (Math.abs(h - bestH) <= 1e-9 && g < bestG)) {
                bestH = h;
                bestG = g;
                bestKey = key;
            }

            expand(world, goal, table, open, key, x, y, z, g);

            if (visited >= s.maxNodes) {
                reason = "node limit";
                break;
            }
        }

        long ms = (System.nanoTime() - t0) / 1_000_000L;
        if (bestKey != startKey) {
            int idx = table.find(bestKey);
            if (idx >= 0) {
                Path path = reconstruct(table, idx, false, goal, visited, ms);
                return new PathResult(path, false, visited, ms, reason);
            }
        }
        return PathResult.failure(reason, visited, ms);
    }

    private void expand(WorldView w, Goal goal, NodeTable table, LongHeap open,
                        long parentKey, int x, int y, int z, double g) {
        if (s.creativeFlight) {
            expandFlight(w, goal, table, open, parentKey, x, y, z, g);
            return;
        }
        boolean jumpClear = w.inWorld(y + 2) && walkThrough(w.flags(x, y + 2, z));
        boolean inWater = s.allowWater && isWater(w, x, y, z);
        boolean waterSurface = s.allowWater && !inWater && isWater(w, x, y - 1, z);
        // 8 horizontal directions
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                boolean diagonal = dx != 0 && dz != 0;
                if (diagonal && !s.allowDiagonal) {
                    continue;
                }
                if (!w.isLoaded(x + dx, z + dz)) {
                    continue;
                }
                if (diagonal) {
                    // Do not cut through a corner.
                    if (!canOccupy(w, x + dx, y, z) || !canOccupy(w, x, y, z + dz)) {
                        continue;
                    }
                }
                double base = diagonal ? s.diagonalCost : s.walkCost;
                if (s.allowSprint && !inWater && !waterSurface) {
                    base *= s.sprintMultiplier;
                }
                if (waterSurface && !diagonal && s.allowPlace && jumpClear
                        && hasPlacementAnchor(w, x, y - 1, z)
                        && canPlaceShoreStep(w, x + dx, y, z + dz)) {
                    add(table, open, goal, parentKey, x + dx, y + 1, z + dz,
                            g + base + s.stepUpCost + s.placePenalty, w);
                }
                int ny = resolveColumn(w, x + dx, z + dz, y, jumpClear);
                if (!diagonal && s.allowBreak && goal.heuristic(x + dx, y - 1, z + dz)
                        < goal.heuristic(x + dx, y, z + dz)) {
                    double cut = descendingCut(w, x + dx, y, z + dz);
                    if (Double.isFinite(cut)) {
                        add(table, open, goal, parentKey, x + dx, y - 1, z + dz, g + base + cut, w);
                    }
                }
                if (ny == MIN || (diagonal && tmpPlace) || (diagonal && ny > y
                        && (!canOccupy(w, x + dx, ny, z) || !canOccupy(w, x, ny, z + dz)))) {
                    continue;
                }
                double swimDiscount = s.allowSprint && inWater && ny == y
                        && isWater(w, x, y + 1, z) && isWater(w, x + dx, y, z + dz)
                        && isWater(w, x + dx, y + 1, z + dz) ? Math.min(1.0, s.waterCost * 0.2) : 0.0;
                add(table, open, goal, parentKey,
                        x + dx, ny, z + dz,
                        g + Math.max(0.1, base + tmpExtra - swimDiscount), w);
            }
        }

        if (s.allowPlace && jumpClear && isSupport(w, x, y - 1, z)
                && BlockFlags.isPassable(w.flags(x, y, z)) && !BlockFlags.has(w.flags(x, y, z), BlockFlags.LIQUID)
                && goal.heuristic(x, y + 1, z) < goal.heuristic(x, y, z)) {
            add(table, open, goal, parentKey, x, y + 1, z, g + s.stepUpCost + s.placePenalty, w);
        }

        // vertical
        if (s.allowClimb && isClimbAt(w, x, y, z)) {
            if (canOccupy(w, x, y + 1, z)) {
                add(table, open, goal, parentKey, x, y + 1, z, g + s.climbCost, w);
            }
            if (canOccupy(w, x, y - 1, z)) {
                add(table, open, goal, parentKey, x, y - 1, z, g + s.climbCost, w);
            }
        }
        if (canOccupy(w, x, y + 1, z) && isSupport(w, x, y, z)) {
            add(table, open, goal, parentKey, x, y + 1, z,
                    g + s.walkCost + s.stepUpCost, w);
        }
        if (inWater && canOccupy(w, x, y + 1, z)) {
            add(table, open, goal, parentKey, x, y + 1, z, g + s.swimUpCost, w);
        }
        if ((inWater || waterSurface) && isWater(w, x, y - 1, z) && canOccupy(w, x, y - 1, z)) {
            add(table, open, goal, parentKey, x, y - 1, z, g + s.waterCost, w);
        }
        if (isSupport(w, x, y - 1, z) || isClimbAt(w, x, y, z)) {
            tmpExtra = 0;
            int land = findLanding(w, x, z, y - 1, y);
            if (land != MIN && land < y) {
                add(table, open, goal, parentKey, x, land, z, g + tmpExtra, w);
            }
        }

        // parkour
        if (s.allowParkour && jumpClear && !inWater && !waterSurface) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    if (dx != 0 && dz != 0 && !s.allowDiagonal) {
                        continue;
                    }
                    for (int d = 2; d <= 4; d++) {
                        if (d > 2 && !s.allowSprint) {
                            break;
                        }
                        int nx = x + dx * d;
                        int nz = z + dz * d;
                        if (!w.isLoaded(nx, nz)) {
                            continue;
                        }
                        if (!clearGap(w, x, z, dx, dz, d, y)) {
                            continue;
                        }
                        for (int dy = -1; dy <= 1; dy++) {
                            int ny = y + dy;
                            if (canOccupy(w, nx, ny, nz) && isSupport(w, nx, ny - 1, nz)) {
                                double cost = s.parkourBase + d * s.parkourPerBlock
                                        + (dy > 0 ? s.stepUpCost : 0);
                                add(table, open, goal, parentKey, nx, ny, nz, g + cost, w);
                            }
                        }
                    }
                }
            }
        }

        // 26.2 potent sulfur geyser boost
        if (s.allowGeyser) {
            tryGeyser(w, goal, table, open, parentKey, x, y, z, g);
        }
    }

    private void tryGeyser(WorldView w, Goal goal, NodeTable table, LongHeap open,
                           long parentKey, int x, int y, int z, double g) {
        if (!isWater(w, x, y, z)) {
            return;
        }
        int geyserY = -1;
        for (int d = 1; d <= 5; d++) {
            int yy = y - d;
            int f = w.flags(x, yy, z);
            if (BlockFlags.has(f, BlockFlags.GEYSER)) {
                geyserY = yy;
                break;
            }
            if (!BlockFlags.isWater(f) && !BlockFlags.isAir(f)) {
                return;
            }
        }
        if (geyserY < 0) {
            return;
        }
        int depth = 0;
        while (depth < 4 && BlockFlags.isWater(w.flags(x, geyserY + 1 + depth, z))) {
            depth++;
        }
        if (depth == 0) {
            return;
        }
        int top = geyserY + depth * 7 + 1;
        if (top >= w.maxY()) {
            return;
        }
        int land = MIN;
        for (int yy = top; yy <= Math.min(top + 2, w.maxY() - 2); yy++) {
            if (canOccupy(w, x, yy, z)) {
                land = yy;
                break;
            }
        }
        if (land == MIN) {
            return;
        }
        double height = Math.max(0, land - y);
        add(table, open, goal, parentKey, x, land, z,
                g + s.geyserCost + height * 0.03, w);
    }

    private boolean clearGap(WorldView w, int x, int z, int dx, int dz, int d, int y) {
        for (int i = 1; i < d; i++) {
            int cx = x + dx * i;
            int cz = z + dz * i;
            if (!w.isLoaded(cx, cz)) {
                return false;
            }
            if (!canOccupy(w, cx, y, cz) || !canOccupy(w, cx, y + 1, cz)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds a legal feet level in a column near {@code fromY}. Puts extra cost
     * into {@link #tmpExtra}.
     */
    private void expandFlight(WorldView world, Goal goal, NodeTable table, LongHeap open,
                              long parent, int x, int y, int z, double cost) {
        for (int dy : new int[]{-1, 1}) {
            if (canOccupy(world, x, y + dy, z)) {
                add(table, open, goal, parent, x, y + dy, z, cost + 1.15, world);
            }
        }
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if ((dx == 0 && dz == 0) || !world.isLoaded(x + dx, z + dz)) {
                    continue;
                }
                boolean diagonal = dx != 0 && dz != 0;
                if (diagonal && (!s.allowDiagonal || !world.isLoaded(x + dx, z)
                        || !world.isLoaded(x, z + dz) || !canOccupy(world, x + dx, y, z)
                        || !canOccupy(world, x, y, z + dz))) {
                    continue;
                }
                if (canOccupy(world, x + dx, y, z + dz)) {
                    add(table, open, goal, parent, x + dx, y, z + dz, cost + Math.hypot(dx, dz), world);
                }
            }
        }
    }

    private int resolveColumn(WorldView w, int x, int z, int fromY, boolean allowStep) {
        tmpExtra = 0;
        tmpPlace = false;

        if (!w.isLoaded(x, z)) {
            return MIN;
        }
        int feet = w.flags(x, fromY, z);
        if (canOccupy(w, x, fromY, z)) {
            if (BlockFlags.isWater(feet)) {
                if (!s.allowWater) {
                    return MIN;
                }
                tmpExtra += s.waterCost - s.walkCost;
                return fromY;
            }
            if (isClimbAt(w, x, fromY, z)) {
                if (!s.allowClimb) {
                    return MIN;
                }
                tmpExtra += s.climbCost;
                return fromY;
            }
            if (isSupport(w, x, fromY - 1, z)) {
                int support = w.flags(x, fromY - 1, z);
                scoreSupport(support);
                return fromY;
            }
            if (allowStep && canOccupy(w, x, fromY + 1, z) && isSupport(w, x, fromY, z)) {
                tmpExtra += s.stepUpCost;
                return fromY + 1;
            }
            if (!s.allowLava && BlockFlags.isLava(w.flags(x, fromY - 1, z))) {
                return MIN;
            }
            double costBeforeFall = tmpExtra;
            int landing = findLanding(w, x, z, fromY - 1, fromY);
            // Keep the current height across a gap when the floor is far below.
            if (s.allowPlace && (landing == MIN || (fromY - landing > 1
                    && !isWater(w, x, landing, z) && !isClimbAt(w, x, landing, z)))) {
                tmpExtra = costBeforeFall + s.placePenalty;
                tmpPlace = true;
                return fromY;
            }
            return landing;
        }

        // One block step up.
        if (allowStep && canOccupy(w, x, fromY + 1, z) && isSupport(w, x, fromY, z)) {
            tmpExtra += s.stepUpCost;
            return fromY + 1;
        }

        // A blocked fluid cell cannot become a tunneling edge.
        if (!allowsFluid(feet, w.flags(x, fromY + 1, z))
                || (!s.allowLava && BlockFlags.isLava(w.flags(x, fromY - 1, z)))) {
            return MIN;
        }

        // Break the blocking cells.
        if (s.allowBreak) {
            double cost = 0;
            boolean ok = true;
            for (int yy = fromY; yy <= fromY + 1; yy++) {
                int f = w.flags(x, yy, z);
                if (walkThrough(f)) {
                    continue;
                }
                double hardness = w.hardness(x, yy, z);
                if (hardness < 0 || BlockFlags.has(f, BlockFlags.UNBREAKABLE) || opensIntoFluid(w, x, yy, z)) {
                    ok = false;
                    break;
                }
                cost += s.breakPenalty + hardness * s.hardnessMultiplier;
            }
            if (ok && canOccupyAfterBreak(w, x, fromY, z)) {
                tmpExtra += cost;
                return fromY;
            }
        }

        // Bridge over a gap (needs a placeable block).
        return MIN;
    }

    private boolean canPlaceShoreStep(WorldView world, int x, int y, int z) {
        int flags = world.flags(x, y, z);
        if ((flags & ~BlockFlags.PASSABLE) != BlockFlags.AIR || !canOccupy(world, x, y + 1, z)) {
            return false;
        }
        return hasPlacementAnchor(world, x, y, z);
    }

    private boolean hasPlacementAnchor(WorldView world, int x, int y, int z) {
        return isSupport(world, x, y - 1, z) || isSupport(world, x + 1, y, z)
                || isSupport(world, x - 1, y, z) || isSupport(world, x, y, z + 1) || isSupport(world, x, y, z - 1);
    }

    private double descendingCut(WorldView world, int x, int fromY, int z) {
        if (!isSupport(world, x, fromY - 2, z)
                || BlockFlags.isDanger(world.flags(x, fromY - 2, z))) {
            return Double.POSITIVE_INFINITY;
        }
        double cost = s.fallCost;
        boolean breaksBlock = false;
        for (int y = fromY - 1; y <= fromY + 1; y++) {
            int flags = world.flags(x, y, z);
            if (BlockFlags.has(flags, BlockFlags.LIQUID) || BlockFlags.isDanger(flags)) {
                return Double.POSITIVE_INFINITY;
            }
            if (!walkThrough(flags)) {
                double hardness = world.hardness(x, y, z);
                if (hardness < 0 || !BlockFlags.has(flags, BlockFlags.BREAKABLE) || opensIntoFluid(world, x, y, z)) {
                    return Double.POSITIVE_INFINITY;
                }
                cost += s.breakPenalty + hardness * s.hardnessMultiplier;
                breaksBlock = true;
            }
        }
        return breaksBlock ? cost : Double.POSITIVE_INFINITY;
    }

    private static boolean opensIntoFluid(WorldView world, int x, int y, int z) {
        return BlockFlags.has(world.flags(x, y + 1, z) | world.flags(x + 1, y, z)
                | world.flags(x - 1, y, z) | world.flags(x, y, z + 1)
                | world.flags(x, y, z - 1), BlockFlags.LIQUID);
    }

    private boolean allowsFluid(int feet, int head) {
        return (s.allowLava || !BlockFlags.isLava(feet | head))
                && (s.allowWater || !BlockFlags.isWater(feet | head))
                && (s.allowSubmerged || !BlockFlags.isWater(head));
    }

    private int findLanding(WorldView w, int x, int z, int startY, int fromY) {
        int lowest = Math.max(w.minY(), startY - s.maxFall);
        for (int yy = startY; yy >= lowest; yy--) {
            int f = w.flags(x, yy, z);
            if (BlockFlags.isLava(f) || !allowsFluid(f, w.flags(x, yy + 1, z))) {
                return MIN;
            }
            if (!walkThrough(f)) {
                return MIN;
            }
            if (!walkThrough(w.flags(x, yy + 1, z))) {
                return MIN;
            }
            if (BlockFlags.isWater(f)) {
                if (!s.allowWater) {
                    return MIN;
                }
                tmpExtra += s.waterCost;
                return yy;
            }
            if (isClimbAt(w, x, yy, z)) {
                tmpExtra += s.climbCost;
                return yy;
            }
            if (isSupport(w, x, yy - 1, z)) {
                int fall = fromY - yy;
                if (s.safeFall && fall > s.maxFallDamage && !BlockFlags.isBouncy(w.flags(x, yy - 1, z))) {
                    return MIN;
                }
                tmpExtra += s.fallCost * Math.max(1, fall);
                if (fall > s.maxFallDamage) {
                    tmpExtra += (fall - s.maxFallDamage) * s.fallDamagePenalty;
                }
                int support = w.flags(x, yy - 1, z);
                scoreSupport(support);
                return yy;
            }
        }
        return MIN;
    }

    private void scoreSupport(int support) {
        if (BlockFlags.has(support, BlockFlags.SLOW)) {
            tmpExtra += 2.0;
        }
        if (BlockFlags.isBouncy(support)) {
            tmpExtra += s.bounceBonus;
        }
        if (BlockFlags.has(support, BlockFlags.CUSHION)) {
            tmpExtra += s.cushionBonus;
        }
        if (BlockFlags.isSensor(support) && s.avoidSensors) {
            tmpExtra += s.sensorPenalty;
        }
        if (BlockFlags.isNoxious(support) && s.avoidNoxious) {
            tmpExtra += s.noxiousPenalty;
        }
        if (BlockFlags.isDanger(support) && s.avoidHazards) {
            tmpExtra += s.hazardPenalty;
        }
    }

    private boolean canOccupy(WorldView w, int x, int y, int z) {
        if (!w.inWorld(y) || !w.inWorld(y + 1)) {
            return false;
        }
        int feet = w.flags(x, y, z);
        int head = w.flags(x, y + 1, z);
        if (!allowsFluid(feet, head)) {
            return false;
        }
        if (BlockFlags.isLava(feet | head)) {
            tmpExtra += s.hazardPenalty;
        }
        if (BlockFlags.isWater(head)) {
            tmpExtra += s.submergedCost;
        }
        if (!walkThrough(feet) || !walkThrough(head)) {
            return false;
        }
        int space = feet | head;
        if (BlockFlags.has(space, BlockFlags.SLOW)) {
            tmpExtra += BlockFlags.has(space, BlockFlags.COBWEB) ? 20.0 : 3.0;
        }
        if (s.avoidHazards && BlockFlags.isDanger(feet)) {
            tmpExtra += s.hazardPenalty;
        }
        if (s.avoidSensors && BlockFlags.isSensor(feet)) {
            tmpExtra += s.sensorPenalty;
        }
        if (s.avoidNoxious && BlockFlags.isNoxious(feet)) {
            tmpExtra += s.noxiousPenalty;
        }
        return true;
    }

    private boolean walkThrough(int flags) {
        return BlockFlags.isPassable(flags)
                && (s.allowCobwebTraversal || !BlockFlags.has(flags, BlockFlags.COBWEB));
    }

    private boolean canOccupyAfterBreak(WorldView w, int x, int y, int z) {
        return w.inWorld(y) && w.inWorld(y + 1);
    }

    private boolean isSupport(WorldView w, int x, int y, int z) {
        if (!w.inWorld(y) || !w.isLoaded(x, z)) {
            return false;
        }
        int f = w.flags(x, y, z);
        return BlockFlags.isStandable(f) && !BlockFlags.isWater(f) && !BlockFlags.isLava(f);
    }

    private boolean isWater(WorldView w, int x, int y, int z) {
        return w.inWorld(y) && BlockFlags.isWater(w.flags(x, y, z));
    }

    private boolean isClimbAt(WorldView w, int x, int y, int z) {
        if (!w.inWorld(y)) {
            return false;
        }
        return BlockFlags.isClimbable(w.flags(x, y, z))
                || (w.inWorld(y + 1) && BlockFlags.isClimbable(w.flags(x, y + 1, z)));
    }

    private void add(NodeTable table, LongHeap open, Goal goal, long parentKey,
                     int x, int y, int z, double newG, WorldView w) {
        if (!w.inWorld(y) || !w.inWorld(y + 1)) {
            return;
        }
        long key = key(x, y, z);
        if (!blockedSteps.isEmpty()) {
            Set<Long> blockedFromParent = blockedSteps.get(parentKey);
            if (blockedFromParent != null && blockedFromParent.contains(key)) {
                return;
            }
        }
        int idx = table.getOrInsert(key);
        if (table.isClosed(idx)) {
            return;
        }
        double old = table.g(idx);
        if (newG + 1e-9 >= old) {
            return;
        }
        table.setG(idx, newG);
        table.setParent(idx, parentKey);
        double h = goal.heuristic(x, y, z);
        open.push(newG + h, key, newG);
    }

    private Path reconstruct(NodeTable table, int endIdx, boolean complete, Goal goal, long visited, long elapsedMs) {
        int count = 0;
        int cursor = endIdx;
        while (true) {
            count++;
            long parent = table.parentKey(cursor);
            if (parent == NodeTable.NO_PARENT) {
                break;
            }
            cursor = table.find(parent);
            if (cursor < 0) {
                break; // should never happen, but never spin forever
            }
        }
        int[] xs = new int[count];
        int[] ys = new int[count];
        int[] zs = new int[count];
        double[] cs = new double[count];
        cursor = endIdx;
        for (int at = count - 1; at >= 0; at--) {
            long k = table.key(cursor);
            xs[at] = keyX(k);
            ys[at] = keyY(k);
            zs[at] = keyZ(k);
            cs[at] = table.g(cursor);
            long parent = table.parentKey(cursor);
            if (parent == NodeTable.NO_PARENT) {
                break;
            }
            cursor = table.find(parent);
        }
        return new Path(xs, ys, zs, cs, 0, elapsedMs, visited, complete, goal);
    }

    // packed coordinates

    public static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int keyX(long key) {
        return (int) (key >> 38);
    }

    public static int keyZ(long key) {
        return (int) (key << 26 >> 38);
    }

    public static int keyY(long key) {
        return (int) (key << 52 >> 52);
    }
}
