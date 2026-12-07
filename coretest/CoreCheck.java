import dev.novapath.core.*;
import dev.novapath.core.goals.Goals;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Standalone sanity check for the A* core (no Minecraft on the classpath). */
public final class CoreCheck {
    static class TestWorld implements WorldView {
        final java.util.HashMap<Long, Integer> overrides = new java.util.HashMap<>();
        int minY = -64, maxY = 320;

        void put(int x, int y, int z, int flags) {
            overrides.put(key(x, y, z), flags);
        }

        static long key(int x, int y, int z) {
            return ((long) x << 32) ^ ((long) z << 16) ^ (y & 0xFFFF);
        }

        @Override
        public int minY() {
            return minY;
        }

        @Override
        public int maxY() {
            return maxY;
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return Math.abs(x) < 200 && Math.abs(z) < 200;
        }

        @Override
        public int flags(int x, int y, int z) {
            Integer o = overrides.get(key(x, y, z));
            if (o != null) {
                return o;
            }
            if (y < 64) {
                return BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.BREAKABLE; // stone
            }
            return BlockFlags.AIR | BlockFlags.PASSABLE;
        }

        @Override
        public int blockId(int x, int y, int z) {
            return flags(x, y, z);
        }

        @Override
        public double hardness(int x, int y, int z) {
            return BlockFlags.has(flags(x, y, z), BlockFlags.UNBREAKABLE) ? -1 : 1.5;
        }
    }

    public static void main(String[] args) {
        movementKeys();
        straightRun();
        stuckStep();
        flat();
        wall();
        lowCeiling();
        miningDescent();
        fluidRoutes();
        unevenShore();
        creativeFlight();
        cobwebRoutes();
        gap();
        geyser();
        airZero();
        bridge();
        pillar();
        System.out.println("ALL CORE CHECKS PASSED");
    }

    private static void movementKeys() {
        MovementKeys[] sectors = MovementKeys.values();
        for (int i = 0; i < sectors.length; i++) {
            check(MovementKeys.toward(30 + i * 45, 30) == sectors[i], "movement sector " + i);
        }
        check(MovementKeys.toward(-179, 179) == MovementKeys.FORWARD, "movement: wrap east");
        check(MovementKeys.toward(179, -179) == MovementKeys.FORWARD, "movement: wrap west");
        check(MovementKeys.toward(0, 90) == MovementKeys.LEFT, "movement: turn camera right, strafe left");
        check(MovementKeys.toward(180, 0) == MovementKeys.BACK, "movement: walk backward with camera unchanged");
        check(MovementKeys.toward(22, 0) == MovementKeys.FORWARD
                && MovementKeys.toward(23, 0) == MovementKeys.FORWARD_RIGHT, "movement: nearest keyboard heading");
    }

    private static void straightRun() {
        Path path = new Path(new int[]{0, 1, 2, 3, 3, 3, 5},
                new int[]{64, 64, 64, 64, 64, 65, 65}, new int[]{0, 0, 0, 0, 1, 2, 2},
                new double[7], 0, 0, 0, true, null);
        check(path.straightRunEnd(1, 3) == 3, "runway: stay on a straight segment");
        check(path.straightRunEnd(1, 1) == 2, "runway: respect lookahead limit");
        check(path.straightRunEnd(4, 3) == 4, "runway: don't look across an ascent");
        check(path.straightRunEnd(6, 3) == 6, "runway: don't extend a jump");
    }

    private static void stuckStep() {
        StepProgress progress = new StepProgress();
        check(!progress.stalled(1.0, 4), "stuck: first observation");
        check(!progress.stalled(0.9, 4), "stuck: credit actual progress");
        for (int i = 0; i < 3; i++) {
            check(!progress.stalled(i % 2 == 0 ? 1.0 : 0.9, 4), "stuck: give the step time");
        }
        check(progress.stalled(0.9, 4), "stuck: oscillating is not progress");
        progress.recordJump();
        check(!progress.outOfJumps(), "stuck: first jump can be retried");
        progress.recordJump();
        check(progress.outOfJumps(), "stuck: limit retries to two jumps");
        progress.reset();
        check(!progress.outOfJumps() && !progress.stalled(1.0, 4), "stuck: next node gets a fresh budget");

        TestWorld world = new TestWorld();
        long from = AStarPathFinder.key(0, 64, 0);
        long to = AStarPathFinder.key(1, 64, 0);
        var finder = new AStarPathFinder(new PathSettings(), Map.of(from, Set.of(to)));
        PathResult detour = finder.find(world, Goals.block(2, 64, 0), 0, 64, 0, new AtomicBoolean());
        check(detour.complete(), "stuck: detour reaches the goal");
        check(AStarPathFinder.key(detour.path().x(1), detour.path().y(1), detour.path().z(1)) != to,
                "stuck: don't reuse the failed step");
        PathResult reverse = finder.find(world, Goals.block(0, 64, 0), 1, 64, 0, new AtomicBoolean());
        check(reverse.complete() && reverse.path().size() == 2, "stuck: retreat is still possible");
    }

    private static void flat() {
        TestWorld w = new TestWorld();
        AStarPathFinder f = new AStarPathFinder(new PathSettings());
        PathResult r = f.find(w, Goals.xz(25, 0), 0, 64, 0, new AtomicBoolean());
        PathResult rb = new AStarPathFinder(new PathSettings()).find(w, Goals.block(25, 64, 0), 0, 64, 0, new AtomicBoolean());
        check(rb.complete(), "flat: exact block goal");
        check(r.hasPath(), "flat: has path");
        check(r.complete(), "flat: complete");
        check(r.path().lastX() == 25 && r.path().lastZ() == 0, "flat: endpoint");
        check(r.path().size() >= 26, "flat: length");
        System.out.println("flat -> " + r.path() + " nodes=" + r.path().size());
    }

    private static void wall() {
        TestWorld w = new TestWorld();
        for (int z = -3; z <= 3; z++) {
            for (int y = 64; y <= 67; y++) {
                w.put(8, y, z, BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.UNBREAKABLE);
            }
        }
        PathSettings s = new PathSettings();
        s.allowBreak = false;
        PathResult r = new AStarPathFinder(s).find(w, Goals.xz(20, 0), 0, 64, 0, new AtomicBoolean());
        // The wall has no gap, so the path has to go around it.
        check(r.complete(), "wall: complete around");
        check(r.path().lastX() == 20 && r.path().lastZ() == 0, "wall: endpoint");
        System.out.println("wall -> " + r.path() + " nodes=" + r.path().size());
    }

    private static void lowCeiling() {
        TestWorld w = new TestWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return z == 0 && x >= 0 && x <= 2;
            }
        };
        w.put(0, 66, 0, BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.UNBREAKABLE);
        w.put(1, 64, 0, BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.BREAKABLE);
        PathSettings s = new PathSettings();
        s.allowParkour = false;
        s.allowPlace = false;
        s.allowBreak = false;
        Goal goal = Goals.xz(2, 0);
        PathResult walk = new AStarPathFinder(s).find(w, goal, 0, 64, 0, new AtomicBoolean());
        check(!walk.complete(), "low ceiling: don't jump into the ceiling");
        s.allowBreak = true;
        PathResult dig = new AStarPathFinder(s).find(w, goal, 0, 64, 0, new AtomicBoolean());
        check(dig.complete() && dig.path().y(1) == 64, "low ceiling: dig the step instead");
        System.out.println("low ceiling -> " + dig.path());
    }

    private static void miningDescent() {
        TestWorld w = new TestWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return x >= 0 && x <= 3 && z == 0;
            }
        };
        PathSettings s = new PathSettings();
        s.allowParkour = false;
        s.allowPlace = false;
        PathResult result = new AStarPathFinder(s).find(w, Goals.y(61), 0, 64, 0, new AtomicBoolean());
        check(result.complete(), "mining descent: reached depth");
        Path path = result.path();
        for (int i = 1; i < path.size(); i++) {
            check(path.y(i - 1) - path.y(i) == 1 && path.x(i) != path.x(i - 1),
                    "mining descent: carve a step ahead, never straight down");
        }
        System.out.println("mining descent -> " + path);
    }

    private static void fluidRoutes() {
        TestWorld w = new TestWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return (z == 0 || z == 1) && x >= 0 && x <= 2;
            }
        };
        int water = BlockFlags.PASSABLE | BlockFlags.LIQUID | BlockFlags.WATER;
        int lava = BlockFlags.PASSABLE | BlockFlags.LIQUID | BlockFlags.LAVA;
        PathSettings s = new PathSettings();
        s.allowParkour = false;
        s.allowPlace = false;
        Goal goal = Goals.block(2, 64, 0);
        w.put(1, 64, 0, lava);
        PathResult detour = new AStarPathFinder(s).find(w, goal, 0, 64, 0, new AtomicBoolean());
        check(detour.complete(), "lava: find a dry detour");
        for (int i = 0; i < detour.path().size(); i++) {
            check(detour.path().x(i) != 1 || detour.path().z(i) != 0, "lava: stay out of the fluid column");
        }

        Goal submerged = Goals.block(1, 64, 0);
        w.put(1, 64, 0, water);
        w.put(1, 65, 0, water);
        s.allowSubmerged = false;
        check(!new AStarPathFinder(s).find(w, submerged, 0, 64, 0, new AtomicBoolean()).complete(),
                "air: reject submerged destination even when excavation is enabled");
        s.allowSubmerged = true;
        check(new AStarPathFinder(s).find(w, submerged, 0, 64, 0, new AtomicBoolean()).complete(),
                "air: allow swimming with sufficient air");

        w.put(1, 64, 0, BlockFlags.SOLID | BlockFlags.BREAKABLE);
        w.put(1, 65, 0, BlockFlags.SOLID | BlockFlags.BREAKABLE);
        w.put(1, 64, 1, lava);
        check(!new AStarPathFinder(s).find(w, submerged, 0, 64, 0, new AtomicBoolean()).complete(),
                "excavation: don't break a wall that seals lava");
    }

    private static void unevenShore() {
        TestWorld world = new TestWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return x >= 0 && x <= 2 && z == 0;
            }
        };
        int water = BlockFlags.PASSABLE | BlockFlags.WATER | BlockFlags.LIQUID;
        int stone = BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.UNBREAKABLE;
        for (int x = 0; x <= 1; x++) {
            world.put(x, 65, 0, water);
        }
        for (int y = 64; y <= 67; y++) {
            world.put(2, y, 0, stone);
        }
        world.put(0, 64, 0, stone);
        PathSettings options = new PathSettings();
        options.allowBreak = false;
        options.allowPlace = false;
        Goal goal = Goals.block(2, 68, 0);
        check(!new AStarPathFinder(options).find(world, goal, 0, 65, 0, new AtomicBoolean()).complete(),
                "shore: don't invent a jump out of deep water");
        options.allowPlace = true;
        PathResult step = new AStarPathFinder(options).find(world, goal, 0, 65, 0, new AtomicBoolean());
        check(step.complete(), "shore: build one step against the bank");
        check(step.path().x(step.path().size() - 2) == 1 && step.path().y(step.path().size() - 2) == 67,
                "shore: use intermediate height");
    }

    private static void creativeFlight() {
        TestWorld world = new TestWorld();
        int obstacle = BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.UNBREAKABLE;
        world.put(2, 77, 0, obstacle);
        world.put(2, 78, 0, obstacle);
        var settings = new PathSettings();
        settings.creativeFlight = true;
        var result = new AStarPathFinder(settings).find(world, Goals.block(5, 77, 0), 0, 75, 0, new AtomicBoolean());
        check(result.complete(), "flight: gain altitude and reach the elevated goal through air");
        for (int i = 0; i < result.path().size(); i++) {
            var path = result.path();
            check(!BlockFlags.isSolid(world.flags(path.x(i), path.y(i), path.z(i)))
                    && !BlockFlags.isSolid(world.flags(path.x(i), path.y(i) + 1, path.z(i))), "flight: don't fly into a wall");
        }
    }

    private static void cobwebRoutes() {
        TestWorld world = new TestWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return x >= 0 && x <= 2 && z >= 0 && z <= 1;
            }
        };
        int web = BlockFlags.PASSABLE | BlockFlags.SLOW | BlockFlags.COBWEB | BlockFlags.BREAKABLE;
        world.put(1, 64, 0, web);
        PathSettings options = new PathSettings();
        options.allowBreak = false;
        options.allowPlace = false;
        options.allowParkour = false;
        Goal goal = Goals.block(2, 64, 0);
        PathResult detour = new AStarPathFinder(options).find(world, goal, 0, 64, 0, new AtomicBoolean());
        check(detour.complete(), "cobweb: find a detour");
        for (int i = 0; i < detour.path().size(); i++) {
            check(detour.path().x(i) != 1 || detour.path().z(i) != 0, "cobweb: prefer the empty lane");
        }

        for (int x = 0; x <= 2; x++) {
            for (int y = 64; y < 69; y++) {
                world.put(x, y, 1, BlockFlags.SOLID | BlockFlags.STANDABLE | BlockFlags.UNBREAKABLE);
            }
        }
        options.allowCobwebTraversal = false;
        check(!new AStarPathFinder(options).find(world, goal, 0, 64, 0, new AtomicBoolean()).complete(),
                "cobweb: clean route cannot cross the blocked lane");
        options.allowBreak = true;
        check(new AStarPathFinder(options).find(world, goal, 0, 64, 0, new AtomicBoolean()).complete(),
                "cobweb: excavation can clear the web");
        options.allowBreak = false;
        options.allowCobwebTraversal = true;
        check(new AStarPathFinder(options).find(world, goal, 0, 64, 0, new AtomicBoolean()).complete(),
                "cobweb: slow crossing remains a fallback");
    }

    private static void gap() {
        TestWorld w = new TestWorld();
        for (int x = 10; x <= 12; x++) {
            for (int z = -3; z <= 3; z++) {
                w.put(x, 63, z, BlockFlags.AIR | BlockFlags.PASSABLE);
            }
        }
        PathSettings s = new PathSettings();
        s.allowBreak = false;
        PathResult r = new AStarPathFinder(s).find(w, Goals.xz(20, 0), 0, 64, 0, new AtomicBoolean());
        check(r.complete(), "gap: complete");
        boolean crossed = r.path().lastX() == 20;
        check(crossed, "gap: crossed");
        System.out.println("gap -> " + r.path() + " nodes=" + r.path().size());
    }

    private static void geyser() {
        TestWorld w = new TestWorld();
        w.put(5, 64, 0, BlockFlags.GEYSER | BlockFlags.SOLID | BlockFlags.STANDABLE);
        for (int y = 65; y <= 69; y++) {
            w.put(5, y, 0, BlockFlags.WATER | BlockFlags.PASSABLE | BlockFlags.LIQUID);
        }
        w.put(5, 69, 1, BlockFlags.AIR | BlockFlags.PASSABLE);
        PathSettings s = new PathSettings();
        s.allowBreak = false;
        PathResult r = new AStarPathFinder(s).find(w, Goals.block(5, 100, 0), 0, 64, 0, new AtomicBoolean());
        // There is no floor at y=100: the geyser should still produce a path to
        // the highest reachable point, proving the boost edge exists.
        System.out.println("geyser -> " + r.path() + " lastY=" + (r.path().isEmpty() ? -1 : r.path().lastY()) + " reason=" + r.failureReason());
        check(!r.path().isEmpty(), "geyser: has path");
        check(r.path().lastY() >= 90, "geyser: used boost, got y=" + (r.path().isEmpty() ? -1 : r.path().lastY()));
    }

    private static void airZero() {
        // Mirrors WorldSnapshot, which leaves empty cells as plain AIR (0).
        TestWorld w = new TestWorld() {
            @Override
            public int flags(int x, int y, int z) {
                return y < 64
                        ? BlockFlags.SOLID | BlockFlags.STANDABLE
                        : BlockFlags.AIR;
            }
        };
        check(BlockFlags.isPassable(BlockFlags.AIR), "airZero: bare AIR is passable");
        PathSettings s = new PathSettings();
        s.allowBreak = false;
        PathResult r = new AStarPathFinder(s).find(w, Goals.xz(10, 0), 0, 64, 0, new AtomicBoolean());
        check(r.complete(), "airZero: complete");
        check(r.path().lastX() == 10 && r.path().lastZ() == 0, "airZero: endpoint");
        System.out.println("airZero -> " + r.path() + " nodes=" + r.path().size());
    }

    private static void bridge() {
        TestWorld w = new TestWorld();
        // A 3-wide chasm with no floor anywhere below within the fall limit.
        for (int x = 10; x <= 12; x++) {
            for (int z = -3; z <= 3; z++) {
                for (int y = 50; y <= 63; y++) {
                    w.put(x, y, z, BlockFlags.AIR);
                }
            }
        }
        PathSettings s = new PathSettings();
        s.allowBreak = false;
        s.allowPlace = true;
        s.maxFall = 2;
        PathResult r = new AStarPathFinder(s).find(w, Goals.xz(20, 0), 0, 64, 0, new AtomicBoolean());
        check(r.complete(), "bridge: complete");
        check(r.path().lastX() == 20, "bridge: crossed");
        System.out.println("bridge -> " + r.path() + " nodes=" + r.path().size());
    }

    private static void pillar() {
        TestWorld w = new TestWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return x == 0 && z == 0;
            }
        };
        PathSettings s = new PathSettings();
        s.allowBreak = false;
        PathResult result = new AStarPathFinder(s).find(w, Goals.block(0, 65, 0), 0, 64, 0, new AtomicBoolean());
        check(result.complete() && result.path().size() == 2, "pillar: place support to climb one block");
        s.allowPlace = false;
        result = new AStarPathFinder(s).find(w, Goals.block(0, 65, 0), 0, 64, 0, new AtomicBoolean());
        check(!result.complete(), "pillar: do not plan placement when disabled");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
