package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.goals.Goals;
import dev.novapath.mc.BlockAccess;
import dev.novapath.mc.BlockBreaking;
import dev.novapath.mc.FluidSafety;
import dev.novapath.mc.WorldScanner;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Finds target blocks nearby, walks to them and mines them. */
public final class MineProcess extends Process {
    private static final int DIAMOND_SEARCH_FLOOR = -57;
    private static final int DIAMOND_TRAVEL_LEVEL = -53;

    private final Predicate<BlockState> target;
    private final String label;
    private final int max;
    private final boolean diamond;
    private final boolean continuesSearch;
    private final Set<BlockPos> blacklist = new HashSet<>();
    private final Set<BlockPos> vein = new LinkedHashSet<>();

    private List<WorldScanner.Found> candidates = List.of();
    private int candidateIndex;
    private BlockPos current;
    private BlockState originalState;
    private boolean breakingStarted;
    private int breakingTicks;
    private WorldScanner.MiningScan scan;
    private boolean exploring;
    private boolean scannedArea;
    private boolean recovering;
    private int searchLeg;
    private int mined;
    private final Map<Integer, Integer> previousDrops = new HashMap<>();
    private BlockPos pickupOrigin;
    private BlockPos pickupGoal;
    private int pickupTicks;
    private int emptyPickupTicks;
    private boolean sawDrop;


    public MineProcess(ClientRuntime rt, Predicate<BlockState> target, String label, int max, boolean diamond) {
        this(rt, target, label, max, diamond, true);
    }

    MineProcess(ClientRuntime rt, Predicate<BlockState> target, String label, int max) {
        this(rt, target, label, max, false, false);
    }

    private MineProcess(ClientRuntime rt, Predicate<BlockState> target, String label, int max,
                        boolean diamond, boolean continuesSearch) {
        super(rt);
        this.target = target;
        this.label = label;
        this.max = max;
        this.diamond = diamond;
        this.continuesSearch = continuesSearch;
    }

    public BlockPos breakingTarget() {
        return breakingStarted ? current : null;
    }

    public boolean isBreaking() {
        return breakingStarted;
    }

    @Override
    public String name() {
        return "mine " + label + " [" + mined + (max > 0 ? "/" + max : "") + "]"
                + (pickupOrigin != null ? " collecting drops" : current == null ? "" : " at " + current.toShortString());
    }

    @Override
    public void tick() {
        if (mc().player == null || mc().level == null) {
            finish();
            return;
        }
        if (pickupOrigin == null && max > 0 && mined >= max) {
            notify("mined " + mined + " " + label);
            finish();
            return;
        }

        var player = mc().player;
        if (!player.onGround() && !player.isInWater() && !player.onClimbable() && player.fallDistance > 1.0) {
            if (!recovering) {
                clearTarget(false);
                pickupOrigin = null;
                pickupGoal = null;
                previousDrops.clear();
                exploring = false;
                scan = null;
                candidates = List.of();
                vein.clear();
                scannedArea = false;
                candidateIndex = 0;
                recovering = true;
            }
            return;
        }
        recovering = false;
        if (pickupOrigin != null) {
            collectDrops();
            return;
        }

        if (current != null) {
            if (!mc().level.hasChunkAt(current)) {
                clearTarget(false);
                return;
            }
            BlockState state = mc().level.getBlockState(current);
            if (!target.test(state)) {
                if (breakingStarted && !state.equals(originalState)) {
                    mined++;
                    rememberVein(current);
                    pickupOrigin = current;
                    pickupTicks = 0;
                    emptyPickupTicks = 0;
                    sawDrop = false;
                }
                clearTarget(false);
                return;
            }
            if (BlockBreaking.supportsPlayer(player, current) || !FluidSafety.canBreak(mc().level, current)) {
                clearTarget(true);
                return;
            }
            Direction face = BlockAccess.visibleFace(player, current);
            if (face == null) {
                if (breakingStarted) {
                    mc().gameMode.stopDestroyBlock();
                    breakingStarted = false;
                }
                if (pathing().hasFailed() || pathing().justArrived()) {
                    clearTarget(true);
                } else if (!pathing().isActive()) {
                    pathing().setGoal(Goals.getToBlock(current.getX(), current.getY(), current.getZ()), !settings().legitMine);
                }
                return;
            }

            if (pathing().isActive()) {
                pathing().stop();
            }
            if (++breakingTicks > 400 || mc().gameMode == null) {
                clearTarget(true);
                return;
            }
            if (!breakingStarted) {
                if (settings().autoTool) {
                    BlockBreaking.selectTool(mc().player, state);
                }
                if (originalState == null) {
                    previousDrops.clear();
                    for (ItemEntity item : dropsAround(current)) {
                        previousDrops.put(item.getId(), item.getItem().getCount());
                    }
                }
                originalState = state;
            }
            breakingStarted |= BlockBreaking.hold(mc().gameMode, mc().player, current, face);
            return;
        }
        if (exploring) {
            if (pathing().isActive()) {
                return;
            }
            exploring = false;
        }
        var neighbors = vein.iterator();
        while (neighbors.hasNext()) {
            BlockPos pos = neighbors.next();
            neighbors.remove();
            if (isMiningCandidate(player, pos)) {
                current = pos;
                return;
            }
        }
        while (candidateIndex < candidates.size()) {
            BlockPos pos = candidates.get(candidateIndex++).pos();
            if (isMiningCandidate(player, pos)) {
                current = pos;
                return;
            }
        }
        if (scannedArea) {
            scannedArea = false;
            if (continuesSearch) {
                explore();
            } else {
                finish();
            }
            return;
        }
        if (scan == null) {
            BlockPos center = player.blockPosition();
            int low = diamond ? DIAMOND_SEARCH_FLOOR : center.getY() - 48;
            int high = diamond ? 16 : center.getY() + 48;
            scan = new WorldScanner.MiningScan(mc().level, center, settings().mineScanRadius, low, high);
        }
        scannedArea = scan.tick(target, blacklist);
        candidates = scan.drainResults();
        candidateIndex = 0;
        if (scannedArea) {
            scan = null;
        }
    }

    private boolean isMiningCandidate(LocalPlayer player, BlockPos pos) {
        if (blacklist.contains(pos) || !mc().level.hasChunkAt(pos)) {
            return false;
        }
        BlockState state = mc().level.getBlockState(pos);
        return !state.isAir() && target.test(state) && state.getDestroySpeed(mc().level, pos) >= 0
                && !BlockBreaking.supportsPlayer(player, pos) && FluidSafety.canBreak(mc().level, pos)
                && (!settings().legitMine || BlockAccess.visibleFace(player, pos) != null);
    }

    private void rememberVein(BlockPos mined) {
        for (BlockPos pos : BlockPos.betweenClosed(mined.offset(-1, -1, -1), mined.offset(1, 1, 1))) {
            if (!pos.equals(mined) && mc().level.hasChunkAt(pos) && target.test(mc().level.getBlockState(pos))) {
                vein.add(pos.immutable());
            }
        }
    }
    private List<ItemEntity> dropsAround(BlockPos pos) {
        return mc().level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3, 5, 3));
    }

    private void collectDrops() {
        var player = mc().player;
        if (++pickupTicks > 100) {
            finishPickup();
            return;
        }
        var drop = dropsAround(pickupOrigin).stream()
                .filter(item -> item.getItem().getCount() > previousDrops.getOrDefault(item.getId(), 0))
                .min(Comparator.comparingDouble(item -> item.distanceToSqr(player)))
                .orElse(null);
        if (drop == null) {
            if (++emptyPickupTicks >= (sawDrop ? 3 : 12)) {
                finishPickup();
            }
            return;
        }
        emptyPickupTicks = 0;
        sawDrop = true;
        if (player.getBoundingBox().inflate(0.7, 0.4, 0.7).intersects(drop.getBoundingBox())) {
            if (pathing().isActive()) {
                pathing().stop();
            }
            pickupGoal = null;
            return;
        }
        BlockPos pos = drop.blockPosition();
        if (!pos.equals(pickupGoal)) {
            pickupGoal = pos;
            pathing().setGoal(Goals.block(pos.getX(), pos.getY(), pos.getZ()), false);
        } else if (pathing().hasFailed()) {
            finishPickup();
        }
    }

    private void finishPickup() {
        pickupOrigin = null;
        pickupGoal = null;
        previousDrops.clear();
        pathing().stop();
    }

    private void explore() {
        var player = mc().player;
        int leg = searchLeg++;
        double heading = Math.toRadians(137.508 * leg);
        int distance = Math.max(12, Math.min(32, settings().mineScanRadius / 2));
        int x = player.getBlockX() + (int) Math.round(Math.cos(heading) * distance);
        int z = player.getBlockZ() + (int) Math.round(Math.sin(heading) * distance);
        int floor = Math.max(mc().level.getMinY() + 4, DIAMOND_TRAVEL_LEVEL);
        if (diamond && player.getBlockY() > floor + 5 && ((settings().allowBreak && !settings().legitMine) || leg % 3 != 2)) {
            int depth = Math.max(floor, player.getBlockY() - 20);
            pathing().setGoal(Goals.y(depth), !settings().legitMine);
        } else if (diamond && player.getBlockY() <= 16) {
            int level = Math.max(floor, player.getBlockY());
            pathing().setGoal(Goals.all(Goals.near(x, level, z, 5), Goals.y(level)), !settings().legitMine);
        } else {
            pathing().setGoal(Goals.xz(x, z), false);
        }
        exploring = true;
    }
    private void clearTarget(boolean skip) {
        if (skip) {
            blacklist.add(current);
        }
        if (breakingStarted && mc().gameMode != null) {
            mc().gameMode.stopDestroyBlock();
        }
        current = null;
        originalState = null;
        breakingStarted = false;
        breakingTicks = 0;
        pathing().stop();
    }

    @Override
    public void onStop() {
        if (mc().gameMode != null) {
            mc().gameMode.stopDestroyBlock();
        }
    }
}
