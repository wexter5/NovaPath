package dev.novapath.client;

import dev.novapath.core.Path;
import dev.novapath.core.goals.Goals;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.SimpleGizmoCollector;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

public final class PathRenderer {
    private static final int PATH = 0xff52dfde;
    private static final int CURRENT = 0xffebffff;
    private static final int GOAL = 0xff9aff87;
    private static final int PARTIAL = 0xffa0a9c5;
    private static final int BREAK = 0xffff716c;
    private static final int PLACE = 0xffffc35c;
    private static final int TRAIL = 0x8057769a;
    private static final int MAX_SEGMENTS = 96;
    private static final int ACTION_LOOKAHEAD = 16;

    private final ClientRuntime rt;
    private final Deque<Vec3> trail = new ArrayDeque<>();
    private ClientLevel trailLevel;
    private int trailTicks;

    public PathRenderer(ClientRuntime rt) {
        this.rt = rt;
    }

    public void tick() {
        var mc = rt.mc();
        if (trailLevel != mc.level) {
            clearTrail();
            trailLevel = mc.level;
        }
        if (!rt.settings().renderTrail || mc.player == null || mc.level == null) {
            trail.clear();
            return;
        }
        if (++trailTicks < Math.max(1, rt.settings().trailEveryTicks)) {
            return;
        }
        trailTicks = 0;
        Vec3 point = mc.player.position().add(0, 0.13, 0);
        Vec3 previous = trail.peekLast();
        if (previous != null) {
            double distance = point.distanceToSqr(previous);
            if (distance < 0.04) {
                return;
            }
            if (distance > 36) {
                trail.clear();
            }
        }
        trail.addLast(point);
        if (trail.size() > 36) {
            trail.removeFirst();
        }
    }

    public void clearTrail() {
        trail.clear();
        trailTicks = 0;
        trailLevel = null;
    }

    public void extract(ExtractLevelRenderStateEvent event) {
        if (rt.mc().player == null || event.getLevel() != rt.mc().level
                || (!rt.settings().renderPath && !rt.settings().renderTrail)) {
            return;
        }

        var collector = new SimpleGizmoCollector();
        try (Gizmos.TemporaryCollection ignored = Gizmos.withCollector(collector)) {
            if (rt.settings().renderTrail && trailLevel == event.getLevel()) {
                drawTrail();
            }
            if (rt.settings().renderPath) {
                drawPath(event);
            }
        }
        rt.mc().levelRenderer.addMainThreadGizmos(collector.drainGizmos());
    }

    private void drawTrail() {
        Vec3 previous = null;
        int index = 0;
        for (Vec3 point : trail) {
            if (previous != null) {
                int color = ARGB.multiplyAlpha(TRAIL, (float) index / trail.size());
                Gizmos.line(previous, point, color, 1.5F);
            }
            previous = point;
            index++;
        }
    }

    private void drawPath(ExtractLevelRenderStateEvent event) {
        var pathing = rt.pathing();
        Path path = pathing.currentPath();
        if (path != null && !path.isEmpty()) {
            int cursor = Math.clamp(pathing.currentPathIndex(), 0, path.size() - 1);
            int start = Math.max(0, cursor - 1);
            int end = Math.min(path.size() - 1, start + MAX_SEGMENTS);
            for (int i = start; i < end; i++) {
                Vec3 from = point(path, i);
                Vec3 to = point(path, i + 1);
                int ahead = i - start;
                float alpha = ahead < 24 ? 1.0F : Math.max(0.35F, 1.0F - (ahead - 24) / 100.0F);
                if (ahead > 0 && ahead % 8 == 0) {
                    Vec3 arrowStart = from.lerp(to, 0.28);
                    style(Gizmos.arrow(arrowStart, to, ARGB.multiplyAlpha(PATH, alpha), 3.0F));
                }
                line(from, to, ARGB.multiplyAlpha(i == start ? CURRENT : PATH, alpha), i == start ? 4.5F : 3.5F);
            }
            Vec3 next = point(path, cursor);
            style(Gizmos.circle(next, 0.19F, GizmoStyle.stroke(CURRENT, 2.2F)));
            if (!path.complete() && end == path.size() - 1) {
                marker(point(path, end), 0.21, PARTIAL);
            }
            drawActions(path, cursor);
        } else {
            BlockPos breaking = rt.visualBreakingTarget();
            if (breaking != null && event.getLevel().hasChunkAt(breaking)) {
                actionBox(breaking, BREAK);
            }
        }
        BlockPos goal = goalPosition(event, path);
        if (goal != null) {
            drawGoal(goal, event.getLevel().getGameTime() + event.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        }
    }

    private void drawActions(Path path, int cursor) {
        var behavior = rt.pathing();
        Set<BlockPos> breaking = new HashSet<>();
        Set<BlockPos> placing = new HashSet<>();
        BlockPos activeBreak = rt.visualBreakingTarget();
        if (activeBreak != null) {
            breaking.add(activeBreak);
        }
        int end = Math.min(path.size(), cursor + ACTION_LOOKAHEAD);
        for (int i = cursor; i < end; i++) {
            behavior.previewActions(i, breaking::add, placing::add);
        }
        breaking.forEach(pos -> actionBox(pos, BREAK));
        placing.forEach(pos -> actionBox(pos, PLACE));
    }

    private BlockPos goalPosition(ExtractLevelRenderStateEvent event, Path path) {
        BlockPos goal = switch (rt.pathing().goal()) {
            case Goals.BlockGoal g -> new BlockPos(g.x, g.y, g.z);
            case Goals.NearGoal g -> new BlockPos(g.x, g.y, g.z);
            case Goals.GetToBlockGoal g -> new BlockPos(g.x, g.y, g.z);
            case Goals.XZGoal g -> {
                if (path != null && path.complete()) {
                    yield new BlockPos(path.lastX(), path.lastY(), path.lastZ());
                }
                BlockPos column = new BlockPos(g.x, rt.mc().player.getBlockY(), g.z);
                yield event.getLevel().hasChunkAt(column) ? new BlockPos(g.x,
                        event.getLevel().getHeight(Heightmap.Types.MOTION_BLOCKING, g.x, g.z), g.z) : null;
            }
            case null, default -> path != null && path.complete()
                    ? new BlockPos(path.lastX(), path.lastY(), path.lastZ()) : null;
        };
        return goal != null && event.getLevel().hasChunkAt(goal) ? goal : null;
    }

    private void drawGoal(BlockPos goal, float time) {
        var center = Vec3.atLowerCornerWithOffset(goal, 0.5, 0.12, 0.5);
        style(Gizmos.cuboid(new AABB(goal).deflate(0.07), GizmoStyle.stroke(GOAL, 2.3F)));
        marker(center.add(0, 1.30 + Math.sin(time * 0.16) * 0.10, 0), 0.20, GOAL);
    }

    private void marker(Vec3 middle, double size, int color) {
        Vec3 north = middle.add(0, 0, -size);
        Vec3 east = middle.add(size, 0, 0);
        Vec3 south = middle.add(0, 0, size);
        Vec3 west = middle.add(-size, 0, 0);
        line(north, east, color, 2.0F);
        line(east, south, color, 2.0F);
        line(south, west, color, 2.0F);
        line(west, north, color, 2.0F);
    }

    private void actionBox(BlockPos pos, int color) {
        style(Gizmos.cuboid(new AABB(pos).inflate(0.012), GizmoStyle.strokeAndFill(color, 2.2F,
                ARGB.multiplyAlpha(color, 0.14F))));
    }

    private void line(Vec3 from, Vec3 to, int color, float width) {
        Gizmos.line(from, to, color, width);
        if (rt.settings().renderPathThroughWalls) {
            Gizmos.line(from, to, ARGB.multiplyAlpha(color, 0.42F), Math.max(1.0F, width - 1.0F)).setAlwaysOnTop();
        }
    }

    private void style(GizmoProperties properties) {
        if (rt.settings().renderPathThroughWalls) {
            properties.setAlwaysOnTop();
        }
    }

    private static Vec3 point(Path path, int i) {
        return new Vec3(path.x(i) + 0.5, path.y(i) + 0.14, path.z(i) + 0.5);
    }
}
