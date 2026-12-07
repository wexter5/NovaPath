package dev.novapath.pathing;

import dev.novapath.core.AStarPathFinder;
import dev.novapath.core.BlockFlags;
import dev.novapath.core.Goal;
import dev.novapath.core.Path;
import dev.novapath.core.PathResult;
import dev.novapath.core.MovementKeys;
import dev.novapath.core.StepProgress;
import dev.novapath.mc.SnapshotBuilder;
import dev.novapath.mc.WorldSnapshot;
import dev.novapath.settings.Settings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import dev.novapath.mc.BlockAccess;
import dev.novapath.mc.BlockBreaking;
import dev.novapath.mc.Placement;
import dev.novapath.mc.FluidSafety;
import dev.novapath.mc.PlayerVitals;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Client-side executor: turns a goal into a live path, steers the player along
 * it, breaks blocking cells, bridges gaps and replans as chunks load.
 */
public final class PathingBehavior {
    private final Minecraft mc;
    private final Settings settings;
    private final NovaInput input;
    private final ExecutorService search = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NovaPath-AStar");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private volatile Goal goal;
    private boolean active;
    private boolean failed;
    private boolean justArrived;
    private String failReason = "";

    private volatile Path path;
    private int cursor;
    private WorldSnapshot snapshot;
    private volatile Pending pending;
    private AtomicBoolean searchCancel = new AtomicBoolean();
    private volatile long generation;
    private boolean calculating;
    private int cooldown;

    private int ticks;
    private final StepProgress stepProgress = new StepProgress();
    private final Map<Long, Set<Long>> blockedSteps = new HashMap<>();
    private int rejectedSteps;
    private int stuckReplans;
    private BlockPos breaking;
    private boolean breakingStarted;
    private boolean excavation;
    private boolean goalMayExcavate;
    private boolean creativeFlight;
    private double creativeLaunchY = Double.NaN;
    private int breakingTicks;
    private int placeCooldown;
    private BlockPos pendingSupport;
    private PlacementLook placementLook;
    private BlockHitResult aimedSupport;

    private record PlacementLook(LocalPlayer player, float yaw, float pitch) {
    }

    private volatile boolean manual;
    private volatile float manualYaw;
    private volatile boolean manualForward;
    private volatile boolean manualJump;
    private volatile boolean manualSprint;
    private volatile boolean manualShift;

    private record Pending(long gen, PathResult result, boolean excavation) {
    }

    public PathingBehavior(Minecraft mc, Settings settings) {
        this.mc = mc;
        this.settings = settings;
        this.input = new NovaInput(mc.options);
    }

    // public API

    public void setGoal(Goal g) {
        setGoal(g, true);
    }

    public void setGoal(Goal g, boolean mayExcavate) {
        setGoal(g, mayExcavate, false);
    }

    public void setFlightGoal(Goal goal) {
        setGoal(goal, false, true);
    }

    private void setGoal(Goal g, boolean mayExcavate, boolean flight) {
        if (active && goal != null && !failed && goalMayExcavate == mayExcavate && creativeFlight == flight
                && Objects.equals(goal.describe(), g.describe())) {
            return;
        }
        goalMayExcavate = mayExcavate;
        creativeFlight = flight;
        LocalPlayer player = mc.player;
        creativeLaunchY = flight && player != null && mc.level != null && player.onGround()
                && mc.level.noCollision(player, player.getBoundingBox().expandTowards(0, 1.0, 0))
                ? player.getY() + 1.0 : Double.NaN;
        excavation = false;
        stopBreaking();
        restorePlacementLook();
        this.goal = g;
        this.active = true;
        this.failed = false;
        this.justArrived = false;
        this.failReason = "";
        this.path = null;
        this.cursor = 0;
        this.calculating = false;
        stuckReplans = 0;
        rejectedSteps = 0;
        blockedSteps.clear();
        stepProgress.reset();
        this.cooldown = 0;
        cancelSearch();
        requestPath();
    }

    public void stop() {
        manual = false;
        active = false;
        failed = false;
        justArrived = false;
        path = null;
        cursor = 0;
        goal = null;
        creativeFlight = false;
        creativeLaunchY = Double.NaN;
        blockedSteps.clear();
        cancelSearch();
        stopBreaking();
        pendingSupport = null;
        placeCooldown = 0;
        releaseInput();
    }

    public BlockPos breakingTarget() {
        return breaking;
    }

    public boolean isBreaking() {
        return breakingStarted;
    }

    public boolean isActive() {
        return active;
    }

    public boolean hasFailed() {
        return failed;
    }

    public boolean justArrived() {
        boolean v = justArrived;
        justArrived = false;
        return v;
    }

    public String failReason() {
        return failReason;
    }

    public Goal goal() {
        return goal;
    }

    public int currentPathIndex() {
        return cursor;
    }

    public void previewActions(int index, Consumer<BlockPos> breakBlock, Consumer<BlockPos> placeBlock) {
        if (creativeFlight || path == null || mc.level == null || index < Math.max(1, cursor) || index >= path.size()) {
            return;
        }
        int x = path.x(index);
        int y = path.y(index);
        int z = path.z(index);
        if (!mc.level.hasChunkAt(new BlockPos(x, y, z))) {
            return;
        }
        if (settings.allowPlace && requiresSupport(x, y, z)) {
            BlockPos support = new BlockPos(x, y - 1, z);
            if (mc.level.getBlockState(support).canBeReplaced() && mc.level.getFluidState(support).isEmpty()) {
                placeBlock.accept(support);
            }
        }
        if (excavation && settings.allowBreak) {
            int top = isDescendingStep(index) ? y + 2 : y + 1;
            for (int height = y; height <= top; height++) {
                BlockPos obstacle = new BlockPos(x, height, z);
                if (blocking(obstacle) && FluidSafety.canBreak(mc.level, obstacle)) {
                    breakBlock.accept(obstacle);
                }
            }
        }
    }

    public Path currentPath() {
        return path;
    }

    public WorldSnapshot snapshot() {
        return snapshot;
    }

    public NovaInput input() {
        return input;
    }

    /** Installs the custom input on the player if it is not already there. */
    public void attachInput() {
        LocalPlayer p = mc.player;
        if (p != null && p.input != input && !(p.input instanceof NovaInput)) {
            p.input = input;
        }
    }

    public void recoverPosition() {
        restorePlacementLook();
        stopBreaking();
        if (active) {
            path = null;
            cursor = 0;
            cooldown = 0;
            stepProgress.reset();
            cancelSearch();
        }
    }

    private static boolean canSprint(LocalPlayer player) {
        return player.getAbilities().invulnerable || player.getFoodData().getFoodLevel() > 6;
    }

    public void releaseInput() {
        restorePlacementLook();
        input.release();
    }

    public String status() {
        if (manual) {
            return "manual";
        }
        if (!active) {
            return failed ? "failed" : "idle";
        }
        if (calculating) {
            return "planning";
        }
        if (path == null) {
            return "waiting";
        }
        return (creativeFlight ? "flight route " : excavation ? "dig route " : "walk route ") + cursor + "/" + path.size();
    }

    // tick

    public void tick() {
        ticks++;
        if (placeCooldown > 0) {
            placeCooldown--;
            if (placeCooldown == 0) {
                pendingSupport = null;
            }
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            if (active) {
                stop();
            }
            return;
        }
        attachInput();
        if (manual) {
            return;
        }
        if (!active) {
            input.release();
            return;
        }

        Pending result = pending;
        if (result != null) {
            pending = null;
            if (result.gen == generation) {
                accept(p, result);
            }
        }

        if (cooldown > 0) {
            cooldown--;
        }

        if (isAtGoal(p) && (path == null || cursor >= path.size() || atNode(p, cursor))) {
            finish();
            return;
        }

        if (path == null || cursor >= path.size()) {
            path = null;
            if (!calculating && cooldown <= 0) {
                requestPath();
            }
            return;
        }

        if (breaking == null) {
            checkStuck(p);
        }
    }

    private void finish() {
        active = false;
        justArrived = true;
        path = null;
        cancelSearch();
        stopBreaking();
        releaseInput();
        if (settings.notifyChat) {
            notify("goal reached (" + (goal == null ? "?" : goal.describe()) + ")", ChatFormatting.GREEN);
        }
    }

    // manual control (tunnel, elytra, scripts)

    public void manualStart(float yaw) {
        manual = true;
        active = false;
        failed = false;
        path = null;
        cursor = 0;
        cancelSearch();
        stopBreaking();
        manualYaw = yaw;
        manualForward = false;
        manualJump = false;
        manualSprint = false;
        manualShift = false;
        input.override = true;
        input.clear();
    }

    public void manualMove(float yaw, boolean forward, boolean jump, boolean sprint, boolean shift) {
        this.manualYaw = yaw;
        this.manualForward = forward;
        this.manualJump = jump;
        this.manualSprint = sprint;
        this.manualShift = shift;
    }

    public void manualStop() {
        manual = false;
        input.release();
    }

    public boolean isManual() {
        return manual;
    }

    private boolean isAtGoal(LocalPlayer p) {
        if (goal == null) {
            return false;
        }
        int x = (int) Math.floor(p.getX());
        int y = (int) Math.floor(p.getY() + 0.05);
        int z = (int) Math.floor(p.getZ());
        return goal.isInGoal(x, y, z);
    }

    private void checkStuck(LocalPlayer player) {
        if (atNode(player, cursor)) {
            return;
        }
        double dx = path.x(cursor) + 0.5 - player.getX();
        double dz = path.z(cursor) + 0.5 - player.getZ();
        double distance = Math.hypot(dx, dz);
        int heightChange = cursor > 0 ? Math.abs(path.y(cursor) - path.y(cursor - 1)) : 0;
        if (creativeFlight || heightChange > 1 || heightChange == 1
                && (player.onGround() || player.isInWater() || player.onClimbable())) {
            distance += Math.abs(path.y(cursor) - player.getY());
        }
        int timeout = (int) Math.max(12, settings.stuckSeconds * 20);
        if (stepProgress.stalled(distance, timeout)
                || (player.onGround() && stepProgress.outOfJumps())) {
            rejectStep();
        }
    }

    private void rejectStep() {
        int x = path.x(cursor);
        int y = path.y(cursor);
        int z = path.z(cursor);
        if (cursor > 0) {
            long from = AStarPathFinder.key(path.x(cursor - 1), path.y(cursor - 1), path.z(cursor - 1));
            long to = AStarPathFinder.key(x, y, z);
            var alternatives = new HashSet<>(blockedSteps.getOrDefault(from, Set.of()));
            alternatives.add(to);
            blockedSteps.put(from, Set.copyOf(alternatives));
        }
        path = null;
        cursor = 0;
        stepProgress.reset();
        stopBreaking();
        releaseInput();
        if (++rejectedSteps >= 16) {
            failed = true;
            failReason = "no usable route after repeated blocked steps";
            active = false;
            return;
        }
        if (settings.debug) {
            notify("blocked step to " + x + " " + y + " " + z + "; looking for a detour", ChatFormatting.YELLOW);
        }
        cooldown = 2;
    }
    // search

    private void requestPath() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || goal == null) {
            return;
        }
        if (calculating || (creativeFlight && !Double.isNaN(creativeLaunchY))) {
            return;
        }
        calculating = true;
        int sx = (int) Math.floor(p.getX());
        int sy = (int) Math.floor(p.getY() + 0.05);
        int sz = (int) Math.floor(p.getZ());
        WorldSnapshot snap = SnapshotBuilder.build(mc.level, sx, sz, sy,
                settings.pathRadius, settings.verticalDown, settings.verticalUp, settings.cushionSafe);
        this.snapshot = snap;
        Goal g = goal;
        long gen = ++generation;
        AtomicBoolean cancel = new AtomicBoolean();
        searchCancel = cancel;
        var options = settings.toPathSettings();
        PlayerVitals.read(p).adapt(options);
        var skipped = Map.copyOf(blockedSteps);
        options.creativeFlight = creativeFlight;
        options.allowBreak &= goalMayExcavate && !creativeFlight;
        options.allowPlace &= !creativeFlight && findBlockItem(p) >= 0;
        CompletableFuture.supplyAsync(() -> {
            options.allowCobwebTraversal = false;
            var cleanOptions = options.copy();
            cleanOptions.allowBreak = false;
            PathResult clean = new AStarPathFinder(cleanOptions, skipped).find(snap, g, sx, sy, sz, cancel);
            Pending best = new Pending(gen, clean, false);
            if (clean.complete() || cancel.get()) {
                return best;
            }
            if (options.allowBreak) {
                PathResult dug = new AStarPathFinder(options, skipped).find(snap, g, sx, sy, sz, cancel);
                if (dug.complete()) {
                    return new Pending(gen, dug, true);
                }
                if (makesMoreProgress(g, dug, clean)) {
                    best = new Pending(gen, dug, true);
                }
            }
            if (snap.containsCobweb() && !cancel.get()) {
                cleanOptions.allowCobwebTraversal = true;
                PathResult throughWeb = new AStarPathFinder(cleanOptions, skipped).find(snap, g, sx, sy, sz, cancel);
                if (throughWeb.complete() || makesMoreProgress(g, throughWeb, best.result)) {
                    return new Pending(gen, throughWeb, false);
                }
            }
            return best;
        }, search).whenComplete((res, err) -> mc.execute(() -> {
            if (gen == generation && !cancel.get()) {
                pending = err == null ? res : new Pending(gen,
                        PathResult.failure("search error: " + err.getMessage(), 0, 0), false);
            }
        }));
    }

    private static boolean makesMoreProgress(Goal goal, PathResult candidate, PathResult previous) {
        return candidate.hasPath() && (!previous.hasPath()
                || remaining(goal, candidate.path()) < remaining(goal, previous.path()));
    }

    private static double remaining(Goal goal, Path path) {
        return goal.heuristic(path.lastX(), path.lastY(), path.lastZ());
    }

    private void cancelSearch() {
        searchCancel.set(true);
        pending = null;
        calculating = false;
    }
    private void accept(LocalPlayer p, Pending result) {
        calculating = false;
        if (result.gen != generation) {
            return;
        }
        PathResult r = result.result;
        if (r.hasPath()) {
            path = r.path();
            excavation = result.excavation;
            cursor = 0;
            stepProgress.reset();
            if (settings.debug) {
                notify("path " + path.size() + " nodes, " + (r.complete() ? "complete" : "partial")
                        + ", visited " + r.visited() + ", " + r.elapsedMs() + "ms", ChatFormatting.GRAY);
            }
            return;
        }
        path = null;
        cooldown = Math.max(4, settings.replanTicks);
        stuckReplans++;
        if (stuckReplans >= 6) {
            failed = true;
            failReason = r.failureReason() == null ? "no path" : r.failureReason();
            active = false;
            stopBreaking();
            input.release();
            if (settings.notifyChat) {
                notify("no path: " + failReason, ChatFormatting.RED);
            }
        }
    }

    // movement

    /** Heading for the local player model, or NaN when vanilla owns the pose. */
    public float visualYaw(LocalPlayer player) {
        if (placementLook != null && placementLook.player() == player) {
            return player.getYRot();
        }
        if (manual) {
            return manualYaw;
        }
        Path current = path;
        int target = cursor;
        if (!active || current == null || target >= current.size()) {
            return Float.NaN;
        }
        double dx = current.x(target) + 0.5 - player.getX();
        double dz = current.z(target) + 0.5 - player.getZ();
        return dx * dx + dz * dz < 0.01 ? Float.NaN : heading(dx, dz);
    }

    private static float heading(double dx, double dz) {
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    public void applyMovement() {
        LocalPlayer p = mc.player;
        if (manual) {
            if (p == null) {
                return;
            }

            input.override = true;
            input.forward = manualForward;
            input.jump = manualJump;
            input.sprint = manualSprint && canSprint(p);
            input.shift = manualShift;
            input.backward = false;
            input.left = false;
            input.right = false;
            input.refreshHeading(manualYaw, p.getYRot());
            return;
        }
        if (p != null && mc.level != null && active && creativeFlight) {
            applyCreativeFlight(p);
            return;
        }

        if (p == null || mc.level == null || !active || path == null) {
            restorePlacementLook();
            if (active && path == null) {
                input.override = true;
                input.clear();
            } else {
                input.release();
            }
            return;
        }

        // Advance over nodes we already stand at.
        int guard = 0;
        while (cursor < path.size() && atNode(p, cursor) && guard++ < 16) {
            stepProgress.reset();
            if (++cursor == 2) {
                stuckReplans = 0;
            }
        }
        if (cursor >= path.size()) {
            restorePlacementLook();
            path = null;
            input.override = true;
            input.clear();
            return;
        }

        int nx = path.x(cursor);
        int ny = path.y(cursor);
        int nz = path.z(cursor);
        double tx = nx + 0.5;
        double tz = nz + 0.5;
        double dx = tx - p.getX();
        double dz = tz - p.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        double dy = ny - p.getY();

        float yaw = heading(dx, dz);


        input.override = true;
        input.clear();

        BlockPos next = new BlockPos(nx, ny, nz);
        var feetFluid = mc.level.getFluidState(next);
        var headFluid = mc.level.getFluidState(next.above());
        if ((!settings.allowWater && (feetFluid.is(FluidTags.WATER) || headFluid.is(FluidTags.WATER)))
                || ((feetFluid.is(FluidTags.LAVA) || headFluid.is(FluidTags.LAVA)
                        || mc.level.getFluidState(next.below()).is(FluidTags.LAVA))
                && (!settings.allowLava || !PlayerVitals.read(p).protectedFromLava()))) {
            path = null;
            cursor = 0;
            cooldown = settings.replanTicks;
            stopBreaking();
            return;
        }

        boolean waterSurface = isWaterSurface(next);
        boolean missingSupport = requiresSupport(nx, ny, nz);
        if (!missingSupport || !settings.allowPlace) {
            restorePlacementLook();
        }

        if (missingSupport && settings.allowPlace && isAscendingStep(cursor) && findBlockItem(p) >= 0) {
            BlockPos approach = new BlockPos(path.x(cursor - 1), path.y(cursor - 1), path.z(cursor - 1));
            if (isWaterSurface(approach)
                    && Math.hypot(p.getX() - approach.getX() - 0.5, p.getZ() - approach.getZ() - 0.5) < 0.7) {
                if (p.isSwimming()) {
                    p.setSprinting(false);
                }
                input.jump = p.isInWater();
                BlockPos launchSupport = approach.below();
                if (!launchSupport.equals(pendingSupport)) {
                    aimAndPlace(p, launchSupport, p.getY() >= approach.getY() + 0.02, true);
                }
                input.refresh();
                return;
            }
        }

        if (isPillarStep(cursor) && missingSupport) {
            if (settings.allowPlace && findBlockItem(p) >= 0) {
                if (horiz > 0.18) {
                    input.forward = true;
                    input.refreshHeading(yaw, p.getYRot());
                    return;
                }
                BlockPos support = new BlockPos(nx, ny - 1, nz);
                if (!support.equals(pendingSupport)) {
                    input.jump = p.onGround() && mc.level.noCollision(p, p.getBoundingBox().expandTowards(0, 1.0, 0));
                    if (input.jump) {
                        stepProgress.recordJump();
                    }
                    aimAndPlace(p, support, p.getY() >= ny + 0.02);
                }
            }
            input.refresh();
            return;
        }

        // Break a blocking cell first.
        if (breaking != null) {
            if (continueBreak(p)) {
                input.refresh();
                return;
            }
        }
        if (excavation && settings.allowBreak && horiz <= 2.5) {
            int top = isDescendingStep(cursor) ? ny + 2 : ny + 1;
            BlockPos target = blockingCell(p, nx, ny, nz, top);
            if (target != null) {
                startBreak(p, target);
                continueBreak(p);
                input.refresh();
                return;
            }
            if (isDescendingStep(cursor) && hasBlockingCell(nx, ny, nz, top)) {
                return;
            }
        }

        if (horiz <= 1.8 && missingSupport && (settings.safeFall || settings.allowPlace)) {
            BlockPos support = next.below();
            if (settings.allowPlace && findBlockItem(p) >= 0 && p.isInWater()) {
                if (p.isSwimming()) {
                    p.setSprinting(false);
                }
                input.jump = true;
                if (!support.equals(pendingSupport) && !aimAndPlace(p, support, true)) {
                    input.forward = true;
                    input.refreshHeading(yaw, p.getYRot());
                } else {
                    input.refresh();
                }
            } else if (settings.allowPlace && findBlockItem(p) >= 0) {
                input.shift = true;
                input.refresh();
                if (!support.equals(pendingSupport) && !aimAndPlace(p, support, p.isCrouching())
                        && canSneakToBridgeFace(p, support)) {
                    lookForPlacement(p, yaw + 180.0F, 76.0F);
                    input.forward = true;
                    input.refreshHeading(yaw, p.getYRot());
                }
            }
            return;
        }
        int steeringNode = lookAheadOnGround(p);
        double steerX = path.x(steeringNode) + 0.5 - p.getX();
        double steerZ = path.z(steeringNode) + 0.5 - p.getZ();
        double runway = Math.hypot(steerX, steerZ);
        double brakingDistance = Math.max(1.0, p.getDeltaMovement().horizontalDistance() * 4.0);
        yaw = heading(steerX, steerZ);
        input.forward = true;
        if (settings.allowSprint && canSprint(p) && runway > brakingDistance
                && !p.isInWater() && !p.onClimbable() && !isDescendingStep(cursor)) {
            input.sprint = true;
        }

        if (p.isInWater()) {
            input.sprint = canSprintSwim(p, yaw, dy);
            if (!input.sprint && p.isSwimming()) {
                p.setSprinting(false);
            }
            boolean leavingWater = !feetFluid.is(FluidTags.WATER) && !waterSurface;
            input.jump = dy > 0.15 || leavingWater || waterSurface;
            input.shift = !input.jump && dy < -0.65;
            if (waterSurface && horiz < 0.45) {
                input.forward = false;
            }
        } else if (p.onClimbable()) {
            if (dy > 0.05 || p.horizontalCollision) {
                input.jump = true;
            }
        } else if (p.onGround() && dy > 0.45 && isAscendingStep(cursor)) {
            input.jump = true;
        }

        // Parkour: a gap of two or more blocks needs a running jump.
        boolean parkourEdge = cursor > 0 && (Math.abs(nx - path.x(cursor - 1)) > 1
                || Math.abs(nz - path.z(cursor - 1)) > 1);
        if (settings.allowParkour && parkourEdge && p.onGround() && horiz >= 1.5 && horiz <= 3.4 && dy > -0.7) {
            input.jump = true;
            if (settings.allowSprint && canSprint(p)) {
                input.sprint = true;
            }
        }

        if (input.jump && !p.isInWater() && !p.onClimbable()) {
            if (stepProgress.outOfJumps()
                    || !mc.level.noCollision(p, p.getBoundingBox().expandTowards(0, 0.4, 0))) {
                input.jump = false;
            } else {
                stepProgress.recordJump();
            }
        }
        // Stealth near sculk sensors.
        if (settings.sensorStealth && nearSensor(p)) {
            input.shift = true;
        }

        input.refreshHeading(yaw, p.getYRot());
    }

    private void applyCreativeFlight(LocalPlayer player) {
        if (!player.isCreative() || !player.getAbilities().mayfly || player.isPassenger()) {
            failed = true;
            failReason = "creative flight unavailable";
            active = false;
            path = null;
            cancelSearch();
            releaseInput();
            return;
        }

        input.override = true;
        input.clear();
        if (!Double.isNaN(creativeLaunchY)) {
            if (player.getY() < creativeLaunchY - 0.1
                    && mc.level.noCollision(player, player.getBoundingBox().expandTowards(0, 0.2, 0))) {
                enableCreativeFlight(player);
                input.jump = true;
                input.refresh();
            } else {
                creativeLaunchY = Double.NaN;
            }
            return;
        }
        if (path == null) {
            return;
        }
        while (cursor < path.size() && atNode(player, cursor)) {
            cursor++;
            stepProgress.reset();
        }
        if (cursor >= path.size()) {
            return;
        }

        int nx = path.x(cursor);
        int ny = path.y(cursor);
        int nz = path.z(cursor);
        BlockPos feet = new BlockPos(nx, ny, nz);
        if (!mc.level.hasChunkAt(feet) || !mc.level.getBlockState(feet).getCollisionShape(mc.level, feet).isEmpty()
                || !mc.level.getBlockState(feet.above()).getCollisionShape(mc.level, feet.above()).isEmpty()) {
            rejectStep();
            return;
        }

        double dx = nx + 0.5 - player.getX();
        double dz = nz + 0.5 - player.getZ();
        double dy = ny + 0.18 - player.getY();
        if (!player.onGround() || dy > 0.20) {
            enableCreativeFlight(player);
        }
        double verticalMomentum = player.getDeltaMovement().y * 0.75;
        input.jump = dy - verticalMomentum > 0.20;
        input.shift = player.getAbilities().flying && dy - verticalMomentum < -0.20;
        input.forward = dx * dx + dz * dz > 0.11;
        input.refreshHeading(heading(dx, dz), player.getYRot());
    }

    private static void enableCreativeFlight(LocalPlayer player) {
        if (!player.getAbilities().flying) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
    }
    private boolean canSprintSwim(LocalPlayer player, float heading, double dy) {
        if (!settings.allowSprint || !settings.allowWater || !canSprint(player)
                || (!player.isUnderWater() && !player.isSwimming())
                || Math.abs(dy) > 0.6 || Math.abs(player.getXRot()) > 18.0F
                || !MovementKeys.toward(heading, player.getYRot()).forward
                || PlayerVitals.read(player).lowAir()
                || path.straightRunEnd(cursor, 1) == cursor) {
            return false;
        }
        // Keep enough room to stop swimming before a shallow cell or a climb onto land.
        for (int i = cursor; i <= cursor + 1; i++) {
            BlockPos feet = new BlockPos(path.x(i), path.y(i), path.z(i));
            if (!mc.level.hasChunkAt(feet) || !mc.level.getFluidState(feet).is(FluidTags.WATER)
                    || !mc.level.getFluidState(feet.above()).is(FluidTags.WATER)
                    || !mc.level.getBlockState(feet).getCollisionShape(mc.level, feet).isEmpty()
                    || !mc.level.getBlockState(feet.above()).getCollisionShape(mc.level, feet.above()).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private int lookAheadOnGround(LocalPlayer player) {
        if (cursor == 0 || !player.onGround() || player.isInWater() || player.onClimbable()) {
            return cursor;
        }
        int end = path.straightRunEnd(cursor, 3);
        if (end == cursor) {
            return cursor;
        }
        int dx = path.x(cursor) - path.x(cursor - 1);
        int dz = path.z(cursor) - path.z(cursor - 1);
        double offsetX = player.getX() - (path.x(cursor) + 0.5);
        double offsetZ = player.getZ() - (path.z(cursor) + 0.5);
        double lateral = Math.abs(offsetX * dz - offsetZ * dx) / Math.hypot(dx, dz);
        if (lateral > 0.30) {
            return cursor;
        }
        for (int i = cursor; i <= end; i++) {
            int x = path.x(i);
            int y = path.y(i);
            int z = path.z(i);
            if (!clearRunningCell(x, y, z)
                    || (dx != 0 && dz != 0
                        && (!clearRunningCell(x - dx, y, z) || !clearRunningCell(x, y, z - dz)))) {
                return Math.max(cursor, i - 1);
            }
        }
        return end;
    }

    private boolean clearRunningCell(int x, int y, int z) {
        BlockPos feet = new BlockPos(x, y, z);
        BlockPos head = feet.above();
        BlockPos floor = feet.below();
        return mc.level.hasChunkAt(feet)
                && mc.level.getFluidState(feet).isEmpty()
                && mc.level.getFluidState(head).isEmpty()
                && mc.level.getFluidState(floor).isEmpty()
                && !blocking(feet) && !blocking(head)
                && mc.level.getBlockState(floor).isCollisionShapeFullBlock(mc.level, floor)
                && !mc.level.getBlockState(floor).is(Blocks.MAGMA_BLOCK);
    }

    private boolean isAscendingStep(int i) {
        return i > 0 && path.y(i) > path.y(i - 1);
    }

    private boolean isPillarStep(int i) {
        return i > 0 && path.x(i) == path.x(i - 1) && path.z(i) == path.z(i - 1)
                && path.y(i) == path.y(i - 1) + 1 && !mc.player.onClimbable() && !mc.player.isInWater();
    }

    private boolean isDescendingStep(int i) {
        return i > 0 && path.y(i - 1) == path.y(i) + 1
                && (path.x(i - 1) != path.x(i) || path.z(i - 1) != path.z(i));
    }

    private boolean atNode(LocalPlayer p, int i) {
        if (creativeFlight) {
            double dx = path.x(i) + 0.5 - p.getX();
            double dz = path.z(i) + 0.5 - p.getZ();
            return dx * dx + dz * dz < 0.28 && Math.abs(path.y(i) + 0.18 - p.getY()) < 0.34;
        }
        if (i > 0 && path.y(i) == path.y(i - 1) + 1 && !p.onGround() && !p.isInWater() && !p.onClimbable()) {
            return false;
        }
        if (i > 0 && (settings.safeFall || settings.allowPlace) && requiresSupport(path.x(i), path.y(i), path.z(i))) {
            return false;
        }
        BlockPos feet = new BlockPos(path.x(i), path.y(i), path.z(i));
        if (i > 0 && excavation && settings.allowBreak
                && (mc.level.getBlockState(feet).is(Blocks.COBWEB)
                || mc.level.getBlockState(feet.above()).is(Blocks.COBWEB))) {
            return false;
        }
        double dx = path.x(i) + 0.5 - p.getX();
        double dz = path.z(i) + 0.5 - p.getZ();
        double py = p.getY();
        int ny = path.y(i);
        double upperTolerance = isDescendingStep(i) ? 0.35 : 1.2;
        double lowerTolerance = p.isInWater() && isWaterSurface(new BlockPos(path.x(i), ny, path.z(i))) ? 0.50 : 0.35;
        return dx * dx + dz * dz < 0.55 * 0.55 && py >= ny - lowerTolerance && py <= ny + upperTolerance;
    }

    // breaking

    private BlockPos blockingCell(LocalPlayer player, int x, int low, int z, int high) {
        for (int y = high; y >= low; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (blocking(pos) && FluidSafety.canBreak(mc.level, pos) && !BlockBreaking.supportsPlayer(player, pos)
                    && BlockAccess.visibleFace(player, pos) != null) {
                return pos;
            }
        }
        return null;
    }
    private boolean hasBlockingCell(int x, int low, int z, int high) {
        for (int y = low; y <= high; y++) {
            if (blocking(new BlockPos(x, y, z))) {
                return true;
            }
        }
        return false;
    }

    private boolean blocking(BlockPos pos) {
        if (mc.level == null) {
            return false;
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || state.is(BlockTags.CLIMBABLE)) {
            return false;
        }
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        return state.is(Blocks.COBWEB) || !state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private void startBreak(LocalPlayer p, BlockPos pos) {
        stopBreaking();
        if (mc.gameMode == null) {
            return;
        }
        breaking = pos;
        breakingStarted = false;
        if (settings.autoTool) {
            BlockBreaking.selectTool(p, mc.level.getBlockState(pos));
        }
        input.override = true;
        input.clear();
    }

    private boolean continueBreak(LocalPlayer p) {
        if (breaking == null) {
            return false;
        }
        if (mc.gameMode == null || mc.level == null) {
            breaking = null;
            return false;
        }
        BlockState state = mc.level.getBlockState(breaking);
        if (state.isAir() || (!state.is(Blocks.COBWEB)
                && state.getCollisionShape(mc.level, breaking).isEmpty())) {
            mc.gameMode.stopDestroyBlock();
            breaking = null;
            breakingStarted = false;
            return false;
        }
        Direction face = excavation && settings.allowBreak && FluidSafety.canBreak(mc.level, breaking)
                ? BlockAccess.visibleFace(p, breaking) : null;
        if (face == null) {
            stopBreaking();
            return false;
        }
        if (++breakingTicks > 400) {
            stopBreaking();
            failed = true;
            failReason = "could not break a block on the route";
            active = false;
            path = null;
            input.release();
            return true;
        }
        breakingStarted |= BlockBreaking.hold(mc.gameMode, p, breaking, face);
        input.forward = false;
        return true;
    }

    private void stopBreaking() {
        if (breaking != null && mc.gameMode != null) {
            mc.gameMode.stopDestroyBlock();
        }
        breaking = null;
        breakingStarted = false;
        breakingTicks = 0;
    }

    // placing

    private boolean needsSupport(int nx, int ny, int nz) {
        if (mc.level == null) {
            return false;
        }
        BlockPos below = new BlockPos(nx, ny - 1, nz);
        BlockState state = mc.level.getBlockState(below);
        return state.getCollisionShape(mc.level, below).isEmpty();
    }

    private boolean isWaterSurface(BlockPos feet) {
        return settings.allowWater && mc.level.getFluidState(feet).isEmpty()
                && mc.level.getFluidState(feet.below()).is(FluidTags.WATER);
    }

    private boolean requiresSupport(int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState feet = mc.level.getBlockState(pos);
        return !feet.getFluidState().is(FluidTags.WATER) && !isWaterSurface(pos)
                && !feet.is(BlockTags.CLIMBABLE) && needsSupport(x, y, z);
    }

    private boolean canSneakToBridgeFace(LocalPlayer player, BlockPos target) {
        if (cursor == 0 || !player.onGround() || path.y(cursor - 1) != target.getY() + 1
                || !mc.level.getBlockState(target).canBeReplaced() || !mc.level.getFluidState(target).isEmpty()) {
            return false;
        }
        BlockPos anchor = new BlockPos(path.x(cursor - 1), target.getY(), path.z(cursor - 1));
        return anchor.distManhattan(target) == 1
                && mc.level.getBlockState(anchor).isCollisionShapeFullBlock(mc.level, anchor)
                && BlockBreaking.supportsPlayer(player, anchor);
    }

    /** Returns true while a usable face is in sight, including the tick spent aiming at it. */
    private boolean aimAndPlace(LocalPlayer player, BlockPos target, boolean ready) {
        return aimAndPlace(player, target, ready, false);
    }

    private boolean aimAndPlace(LocalPlayer player, BlockPos target, boolean ready, boolean replaceWater) {
        BlockHitResult face = Placement.supportFace(mc.level, player, target, replaceWater);
        if (face == null) {
            aimedSupport = null;
            return false;
        }
        HitResult crosshair = player.pick(player.blockInteractionRange(), 1.0F, false);
        if (aimedSupport != null && aimedSupport.getBlockPos().equals(face.getBlockPos())
                && aimedSupport.getDirection() == face.getDirection()
                && crosshair instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(face.getBlockPos()) && hit.getDirection() == face.getDirection()) {
            if (ready && placeCooldown == 0 && mc.gameMode != null) {
                int slot = findBlockItem(player);
                if (slot >= 0) {
                    player.getInventory().setSelectedSlot(slot);
                    var result = mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                    placeCooldown = 4;
                    if (result.consumesAction()) {
                        pendingSupport = target;
                        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
                    }
                }
            }
        } else {
            Vec3 delta = face.getLocation().subtract(player.getEyePosition());
            float yaw = delta.horizontalDistanceSqr() < 1.0e-6 ? player.getYRot() : heading(delta.x, delta.z);
            float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
            lookForPlacement(player, yaw, pitch);
        }
        aimedSupport = face;
        return true;
    }

    private void lookForPlacement(LocalPlayer player, float yaw, float pitch) {
        if (placementLook == null || placementLook.player() != player) {
            placementLook = new PlacementLook(player, player.getYRot(), player.getXRot());
        }
        player.setYRot(player.getYRot() + Mth.wrapDegrees(yaw - player.getYRot()));
        player.setXRot(pitch);
    }

    private void restorePlacementLook() {
        if (placementLook != null && mc.player == placementLook.player()) {
            mc.player.setYRot(placementLook.yaw());
            mc.player.setXRot(placementLook.pitch());
        }
        placementLook = null;
        aimedSupport = null;
    }
    private int findBlockItem(LocalPlayer p) {
        int current = p.getInventory().getSelectedSlot();
        ItemStack held = p.getInventory().getItem(current);
        if (isPlaceable(held)) {
            return current;
        }
        for (int i = 0; i < 9; i++) {
            if (isPlaceable(p.getInventory().getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean isPlaceable(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item
                && !(item.getBlock() instanceof net.minecraft.world.level.block.FallingBlock)
                && item.getBlock().defaultBlockState().isCollisionShapeFullBlock(
                        net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    // helpers

    private boolean nearSensor(LocalPlayer p) {
        WorldSnapshot snap = snapshot;
        if (snap == null) {
            return false;
        }
        int px = (int) Math.floor(p.getX());
        int py = (int) Math.floor(p.getY());
        int pz = (int) Math.floor(p.getZ());
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    if (BlockFlags.has(snap.flags(px + dx, py + dy, pz + dz), BlockFlags.SENSOR)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public void notify(String message, ChatFormatting color) {
        if (mc.gui == null) {
            return;
        }
        mc.gui.hud.getChat().addClientSystemMessage(
                Component.literal("[NovaPath] ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal(message).withStyle(color)));
    }
}
