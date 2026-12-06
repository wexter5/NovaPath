package dev.novapath.core;

/**
 * Compact block description used by the pathfinder. The world adapter converts
 * {@code BlockState}s into this bit mask once per chunk section, so the A* hot
 * loop never touches Minecraft code.
 */
public final class BlockFlags {
    private BlockFlags() {
    }

    public static final int AIR = 0;
    public static final int SOLID = 1;              // full collision shape, stand on top
    public static final int PASSABLE = 1 << 1;      // an entity can occupy this cell
    public static final int LIQUID = 1 << 2;
    public static final int WATER = 1 << 3;
    public static final int LAVA = 1 << 4;
    public static final int CLIMBABLE = 1 << 5;     // ladder, vine, scaffolding
    public static final int BREAKABLE = 1 << 6;     // hardness >= 0
    public static final int DANGER = 1 << 7;        // hurts when standing inside
    public static final int BOUNCY = 1 << 8;        // 26.3 shelf mushroom
    public static final int GEYSER = 1 << 9;        // 26.2 potent sulfur source
    public static final int CUSHION = 1 << 10;      // 26.3 cushion entity: safe landing
    public static final int SLOW = 1 << 11;         // soul sand, mud, cobweb
    public static final int HAZARD = 1 << 12;       // cactus, magma, sulfur spike
    public static final int SCAFFOLD = 1 << 13;     // scaffolding: climb + safe fall
    public static final int DOOR = 1 << 14;         // openable by right click
    public static final int UNBREAKABLE = 1 << 15;
    public static final int SOUL_SAND = 1 << 16;
    public static final int COBWEB = 1 << 17;
    public static final int POWDER_SNOW = 1 << 18;
    public static final int SWEET_BERRY = 1 << 19;
    public static final int NOXIOUS = 1 << 20;      // 26.2 sulfur gas source/cloud
    public static final int LEAVES = 1 << 21;
    public static final int FENCE = 1 << 22;
    public static final int SLAB = 1 << 23;
    public static final int STAIRS = 1 << 24;
    /** Collision top is high enough to stand on (full blocks, slabs, beds, ...). */
    public static final int STANDABLE = 1 << 25;
    public static final int SENSOR = 1 << 26;       // sculk sensor / calibrated sensor
    public static final int BED = 1 << 27;
    public static final int LIGHT = 1 << 28;

    public static boolean has(int flags, int mask) {
        return (flags & mask) != 0;
    }

    public static boolean isSolid(int flags) {
        return (flags & SOLID) != 0;
    }

    public static boolean isStandable(int flags) {
        return (flags & (STANDABLE | SOLID | CUSHION)) != 0;
    }

    public static boolean isBouncy(int flags) {
        return (flags & BOUNCY) != 0;
    }

    public static boolean isSensor(int flags) {
        return (flags & SENSOR) != 0;
    }

    public static boolean isNoxious(int flags) {
        return (flags & NOXIOUS) != 0;
    }

    public static boolean isPassable(int flags) {
        // AIR (all-zero) is passable by definition. This matters for snapshots
        // that leave empty cells untouched instead of writing AIR|PASSABLE.
        return flags == AIR || (flags & PASSABLE) != 0;
    }

    public static boolean isAir(int flags) {
        return flags == AIR;
    }

    public static boolean isWater(int flags) {
        return (flags & WATER) != 0;
    }

    public static boolean isLava(int flags) {
        return (flags & LAVA) != 0;
    }

    public static boolean isClimbable(int flags) {
        return (flags & CLIMBABLE) != 0;
    }

    public static boolean isDanger(int flags) {
        return (flags & (DANGER | HAZARD | LAVA)) != 0;
    }

    /** A cell an entity can breathe in. */
    public static boolean isOpen(int flags) {
        return (flags & (SOLID | LAVA)) == 0 && ((flags & PASSABLE) != 0 || flags == AIR);
    }

    public static String describe(int flags) {
        if (flags == AIR) {
            return "air";
        }
        StringBuilder sb = new StringBuilder();
        append(sb, flags, SOLID, "solid");
        append(sb, flags, PASSABLE, "pass");
        append(sb, flags, WATER, "water");
        append(sb, flags, LAVA, "lava");
        append(sb, flags, CLIMBABLE, "climb");
        append(sb, flags, BREAKABLE, "break");
        append(sb, flags, DANGER, "danger");
        append(sb, flags, BOUNCY, "bouncy");
        append(sb, flags, GEYSER, "geyser");
        append(sb, flags, CUSHION, "cushion");
        append(sb, flags, SLOW, "slow");
        append(sb, flags, HAZARD, "hazard");
        append(sb, flags, SCAFFOLD, "scaffold");
        append(sb, flags, DOOR, "door");
        append(sb, flags, NOXIOUS, "noxious");
        return sb.toString();
    }

    private static void append(StringBuilder sb, int flags, int bit, String name) {
        if ((flags & bit) != 0) {
            if (!sb.isEmpty()) {
                sb.append('|');
            }
            sb.append(name);
        }
    }
}
