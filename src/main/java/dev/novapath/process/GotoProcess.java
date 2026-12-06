package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.Goal;
import dev.novapath.core.goals.Goals;

/** Walks to a goal, optionally crossing water by boat for #goto. */
public final class GotoProcess extends Process {
    private final Goal goal;
    private final BoatProcess boat;

    public GotoProcess(ClientRuntime rt, Goal goal) {
        this(rt, goal, false);
    }

    public GotoProcess(ClientRuntime rt, Goal goal, boolean useBoat) {
        super(rt);
        this.goal = goal;
        boat = useBoat ? switch (goal) {
            case Goals.BlockGoal g -> new BoatProcess(rt, g.x, g.z);
            case Goals.XZGoal g -> new BoatProcess(rt, g.x, g.z);
            case Goals.NearGoal g -> new BoatProcess(rt, g.x, g.z);
            default -> null;
        } : null;
    }

    @Override
    public String name() {
        return "goto";
    }

    @Override
    public void onStart() {
        pathing().setGoal(goal);
    }

    @Override
    public void tick() {
        if (pathing().justArrived()) {
            finish();
            return;
        }
        if (boat != null && settings().allowBoat && mc().gameMode != null) {
            boolean wasActive = boat.active();
            if (boat.tick()) {
                var player = mc().player;
                if (goal.isInGoal(player.getBlockX(), player.getBlockY(), player.getBlockZ())) {
                    finish();
                }
                return;
            }
            if (wasActive) {
                pathing().setGoal(goal);
            }
        }
        if (pathing().hasFailed()) {
            notify("goto failed: " + pathing().failReason());
            finish();
        }
    }

    public boolean applyBoatInput() {
        return boat != null && boat.applyInput();
    }
}
