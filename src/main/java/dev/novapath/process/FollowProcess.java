package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.goals.Goals;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Follows a player or an entity type, keeping a small distance. */
public final class FollowProcess extends Process {
    private final String playerName;
    private final EntityType<?> type;
    private final String label;
    private Entity target;
    private int retry;
    private int replan;

    public FollowProcess(ClientRuntime rt, String playerName) {
        super(rt);
        this.playerName = playerName;
        this.type = null;
        this.label = playerName;
    }

    public FollowProcess(ClientRuntime rt, EntityType<?> type) {
        super(rt);
        this.playerName = null;
        this.type = type;
        this.label = "entity";
    }

    @Override
    public String name() {
        return "follow " + label;
    }

    @Override
    public void tick() {
        if (mc().player == null || mc().level == null) {
            finish();
            return;
        }
        if (target == null || !target.isAlive() || target.isRemoved()) {
            target = find();
            if (target == null) {
                if (++retry > 10) {
                    notify("cannot find " + label);
                    finish();
                }
                return;
            }
            retry = 0;
            replan = 0;
        }
        double dist = mc().player.distanceTo(target);
        if (dist <= settings().followRadius) {
            if (pathing().isActive()) {
                pathing().stop();
            }
            return;
        }
        if (--replan > 0) {
            return;
        }
        replan = 10;
        if (pathing().hasFailed()) {
            notify("follow path failed: " + pathing().failReason());
            finish();
            return;
        }
        pathing().setGoal(Goals.near((int) Math.floor(target.getX()),
                (int) Math.floor(target.getY()),
                (int) Math.floor(target.getZ()),
                Math.max(1, settings().followRadius)));
    }

    private Entity find() {
        var level = mc().level;
        var player = mc().player;
        AABB box = player.getBoundingBox().inflate(96.0);
        if (playerName != null) {
            for (Player p : level.players()) {
                if (p != player && p.getName().getString().equalsIgnoreCase(playerName)) {
                    return p;
                }
            }
            return null;
        }
        if (type != null) {
            List<? extends Entity> list = level.getEntitiesOfClass(Entity.class, box, e -> e.getType() == type);
            Entity best = null;
            double bestDist = Double.MAX_VALUE;
            for (Entity e : list) {
                double d = e.distanceToSqr(player);
                if (d < bestDist) {
                    bestDist = d;
                    best = e;
                }
            }
            return best;
        }
        return null;
    }
}
