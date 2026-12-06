package dev.novapath.core.goals;

import dev.novapath.core.Goal;

import java.util.ArrayList;
import java.util.List;

/** Ready-made goals, mirroring the Baritone goal set. */
public final class Goals {
    private Goals() {
    }

    public static Goal block(int x, int y, int z) {
        return new BlockGoal(x, y, z);
    }

    public static Goal xz(int x, int z) {
        return new XZGoal(x, z);
    }

    public static Goal y(int y) {
        return new YGoal(y);
    }

    public static Goal near(int x, int y, int z, double radius) {
        return new NearGoal(x, y, z, radius);
    }

    public static Goal twoBlocks(int x, int y, int z) {
        return new TwoBlocksGoal(x, y, z);
    }

    public static Goal getToBlock(int x, int y, int z) {
        return new GetToBlockGoal(x, y, z);
    }

    public static Goal composite(CompositeGoal.Type type, Goal... goals) {
        return new CompositeGoal(type, List.of(goals));
    }

    public static Goal any(Goal... goals) {
        return composite(CompositeGoal.Type.ANY, goals);
    }

    public static Goal all(Goal... goals) {
        return composite(CompositeGoal.Type.ALL, goals);
    }

    public static Goal inverted(Goal goal) {
        return new InvertedGoal(goal);
    }

    public static Goal runAway(int x, int z, double distance) {
        return new RunAwayGoal(x, z, distance, 0);
    }

    public static Goal axis(int x, int z, int axisHeight) {
        return new AxisGoal(x, z, axisHeight);
    }


    public static final class BlockGoal implements Goal {
        public final int x, y, z;

        public BlockGoal(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return this.x == x && this.y == y && this.z == z;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double dx = this.x - x;
            double dy = this.y - y;
            double dz = this.z - z;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        static double distSq(int ax, int ay, int az, int bx, int by, int bz) {
            double dx = ax - bx;
            double dy = ay - by;
            double dz = az - bz;
            return dx * dx + dy * dy + dz * dz;
        }

        @Override
        public String describe() {
            return "GoalBlock[" + x + "," + y + "," + z + "]";
        }
    }

    public static final class XZGoal implements Goal {
        public final int x, z;

        public XZGoal(int x, int z) {
            this.x = x;
            this.z = z;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return this.x == x && this.z == z;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double dx = this.x - x;
            double dz = this.z - z;
            return Math.sqrt(dx * dx + dz * dz);
        }

        @Override
        public String describe() {
            return "GoalXZ[" + x + "," + z + "]";
        }
    }

    public static final class YGoal implements Goal {
        public final int y;

        public YGoal(int y) {
            this.y = y;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return this.y == y;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return Math.abs(this.y - y);
        }

        @Override
        public String describe() {
            return "GoalY[" + y + "]";
        }
    }

    public static final class NearGoal implements Goal {
        public final int x, y, z;
        public final double radius;

        public NearGoal(int x, int y, int z, double radius) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return BlockGoal.distSq(this.x, this.y, this.z, x, y, z) <= radius * radius;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double d = Math.sqrt(BlockGoal.distSq(this.x, this.y, this.z, x, y, z)) - radius;
            return Math.max(0, d);
        }

        @Override
        public String describe() {
            return "GoalNear[" + x + "," + y + "," + z + " r=" + radius + "]";
        }
    }

    public static final class TwoBlocksGoal implements Goal {
        public final int x, y, z;

        public TwoBlocksGoal(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return Math.abs(this.x - x) + Math.abs(this.z - z) == 0
                    && (y == this.y || y == this.y + 1);
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double h = Math.abs(this.x - x) + Math.abs(this.z - z);
            if (y != this.y && y != this.y + 1) {
                h += Math.abs(y - this.y);
            }
            return h;
        }

        @Override
        public String describe() {
            return "GoalTwoBlocks[" + x + "," + y + "," + z + "]";
        }
    }

    public static final class GetToBlockGoal implements Goal {
        public final int x, y, z;

        public GetToBlockGoal(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            int dx = Math.abs(this.x - x);
            int dz = Math.abs(this.z - z);
            int dy = Math.abs(this.y - y);
            return dx + dz <= 1 && dy <= 1;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double dx = Math.max(0, Math.abs(this.x - x) - 1);
            double dz = Math.max(0, Math.abs(this.z - z) - 1);
            return Math.sqrt(dx * dx + dz * dz) + Math.max(0, Math.abs(this.y - y) - 1);
        }

        @Override
        public String describe() {
            return "GoalGetToBlock[" + x + "," + y + "," + z + "]";
        }
    }

    public static final class CompositeGoal implements Goal {
        public enum Type {ANY, ALL}

        public final Type type;
        public final List<Goal> goals;

        public CompositeGoal(Type type, List<Goal> goals) {
            this.type = type;
            this.goals = new ArrayList<>(goals);
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            if (goals.isEmpty()) {
                return false;
            }
            if (type == Type.ANY) {
                for (Goal g : goals) {
                    if (g.isInGoal(x, y, z)) {
                        return true;
                    }
                }
                return false;
            }
            for (Goal g : goals) {
                if (!g.isInGoal(x, y, z)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            if (goals.isEmpty()) {
                return 0;
            }
            if (type == Type.ANY) {
                double best = Double.MAX_VALUE;
                for (Goal g : goals) {
                    best = Math.min(best, g.heuristic(x, y, z));
                }
                return best;
            }
            double worst = 0;
            for (Goal g : goals) {
                worst = Math.max(worst, g.heuristic(x, y, z));
            }
            return worst;
        }

        @Override
        public String describe() {
            return "GoalComposite(" + type + ", " + goals.size() + ")";
        }
    }

    public static final class InvertedGoal implements Goal {
        public final Goal goal;

        public InvertedGoal(Goal goal) {
            this.goal = goal;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return false; // never "done", path as far as possible
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return -goal.heuristic(x, y, z);
        }

        @Override
        public String describe() {
            return "GoalInverted[" + goal.describe() + "]";
        }
    }

    public static final class RunAwayGoal implements Goal {
        public final int x, z;
        public final double distance;
        public final int y;

        public RunAwayGoal(int x, int z, double distance, int y) {
            this.x = x;
            this.z = z;
            this.distance = distance;
            this.y = y;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            double dx = x - this.x;
            double dz = z - this.z;
            return dx * dx + dz * dz >= distance * distance;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double dx = x - this.x;
            double dz = z - this.z;
            return distance - Math.sqrt(dx * dx + dz * dz);
        }

        @Override
        public String describe() {
            return "GoalRunAway[" + x + "," + z + " d=" + distance + "]";
        }
    }

    public static final class AxisGoal implements Goal {
        public final int x, z;
        public final int axisHeight;

        public AxisGoal(int x, int z, int axisHeight) {
            this.x = x;
            this.z = z;
            this.axisHeight = axisHeight;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return (x == this.x || z == this.z) && y >= axisHeight;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            double horizontal = Math.min(Math.abs(x - this.x), Math.abs(z - this.z));
            double vertical = Math.max(0, axisHeight - y);
            return horizontal + vertical * 1.4;
        }

        @Override
        public String describe() {
            return "GoalAxis[" + x + "," + z + " y>=" + axisHeight + "]";
        }
    }
}
