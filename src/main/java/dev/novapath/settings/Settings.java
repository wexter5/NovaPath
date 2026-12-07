package dev.novapath.settings;

import dev.novapath.core.PathSettings;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Baritone-style global settings. Every value is addressable by name for the
 * {@code #set} command, and pathfinding values are projected onto
 * {@link PathSettings} when a search starts.
 */
public final class Settings {
    public enum Type {BOOLEAN, INTEGER, DOUBLE, STRING}

    public static final class Entry {
        public final String name;
        public final Type type;
        public final String description;
        public final Supplier<Object> getter;
        public final Consumer<Object> setter;
        public final double min;
        public final double max;

        Entry(String name, Type type, String description, Supplier<Object> getter, Consumer<Object> setter,
              double min, double max) {
            this.name = name;
            this.type = type;
            this.description = description;
            this.getter = getter;
            this.setter = setter;
            this.min = min;
            this.max = max;
        }

        public Object value() {
            return getter.get();
        }

        public String stringValue() {
            Object v = getter.get();
            if (v instanceof Double d) {
                return String.format(Locale.ROOT, "%.4f", d);
            }
            return String.valueOf(v);
        }

        public boolean setFromString(String raw) {
            try {
                Object parsed = switch (type) {
                    case BOOLEAN -> {
                        String s = raw.toLowerCase(Locale.ROOT);
                        if (s.equals("true") || s.equals("on") || s.equals("yes") || s.equals("1")) {
                            yield Boolean.TRUE;
                        }
                        if (s.equals("false") || s.equals("off") || s.equals("no") || s.equals("0")) {
                            yield Boolean.FALSE;
                        }
                        throw new IllegalArgumentException("expected true/false");
                    }
                    case INTEGER -> {
                        long v = Long.parseLong(raw);
                        if (v < min || v > max) {
                            throw new IllegalArgumentException("must be between " + (long) min + " and " + (long) max);
                        }
                        yield (int) v;
                    }
                    case DOUBLE -> {
                        double v = Double.parseDouble(raw);
                        if (v < min || v > max) {
                            throw new IllegalArgumentException("must be between " + min + " and " + max);
                        }
                        yield v;
                    }
                    case STRING -> raw;
                };
                setter.accept(parsed);
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    // pathfinding
    public boolean allowBreak = true;
    public boolean allowPlace = true;
    public boolean allowSprint = true;
    public boolean allowParkour = true;
    public boolean allowParkourPlace = true;
    public boolean allowDiagonal = true;
    public boolean allowWater = true;
    public boolean allowLava = false;
    public boolean allowClimb = true;
    public boolean allowBoat = true;
    public boolean allowElytra = true;
    public boolean allowCreativeFlight = true;
    public boolean allowGeyser = true;
    public boolean allowBounce = true;
    public boolean avoidHazards = true;
    public boolean avoidSensors = true;
    public boolean avoidNoxious = true;
    public boolean safeFall = true;

    public int maxFall = 4;
    public double maxFallDamage = 3.5;
    public int maxNodes = 1_500_000;
    public int timeoutMs = 2500;

    public double walkCost = 1.0;
    public double diagonalCost = 1.41421356237;
    public double sprintMultiplier = 0.72;
    public double stepUpCost = 0.7;
    public double fallCost = 0.6;
    public double fallDamagePenalty = 6.0;
    public double waterCost = 1.8;
    public double swimUpCost = 1.1;
    public double climbCost = 0.8;
    public double breakPenalty = 5.0;
    public double hardnessMultiplier = 2.0;
    public double placePenalty = 9.0;
    public double parkourBase = 2.2;
    public double parkourPerBlock = 0.9;
    public double hazardPenalty = 40.0;
    public double sensorPenalty = 5.0;
    public double noxiousPenalty = 7.0;
    public double geyserCost = 1.5;
    public double bounceBonus = -0.5;
    public double cushionBonus = -1.0;
    public double unknownPenalty = 12.0;

    // adapter / presentation
    public int pathRadius = 48;
    public int verticalDown = 40;
    public int verticalUp = 56;
    public boolean renderPath = true;
    public boolean renderPathThroughWalls = true;
    public boolean renderHud = true;
    public boolean renderTrail = true;
    public int trailEveryTicks = 3;
    public boolean notifyChat = true;
    public boolean debug = false;
    public boolean autoTool = true;
    public boolean legitMine = false;
    public int followRadius = 3;
    public int mineScanRadius = 64;
    public int buildRadius = 4;
    public double stuckSeconds = 1.6;
    public int replanTicks = 10;
    public boolean geyserBoost = true;
    public boolean cushionSafe = true;
    public boolean sensorStealth = true;
    public boolean noxiousAvoid = true;
    public boolean autoEat = true;

    public Settings() {
        // Pathfinding toggles
        regBool("allowBreak", () -> allowBreak, v -> allowBreak = v, "break blocks that block the path");
        regBool("allowPlace", () -> allowPlace, v -> allowPlace = v, "place blocks to bridge gaps");
        regBool("allowSprint", () -> allowSprint, v -> allowSprint = v, "use sprinting and long jumps");
        regBool("allowParkour", () -> allowParkour, v -> allowParkour = v, "jump across gaps");
        regBool("allowParkourPlace", () -> allowParkourPlace, v -> allowParkourPlace = v, "place blocks during parkour");
        regBool("allowDiagonal", () -> allowDiagonal, v -> allowDiagonal = v, "allow diagonal movement");
        regBool("allowWater", () -> allowWater, v -> allowWater = v, "path through water");
        regBool("allowLava", () -> allowLava, v -> allowLava = v, "path through lava (dangerous)");
        regBool("allowClimb", () -> allowClimb, v -> allowClimb = v, "climb ladders, vines and scaffolding");
        regBool("allowBoat", () -> allowBoat, v -> allowBoat = v, "use boats on water");
        regBool("allowCreativeFlight", () -> allowCreativeFlight, v -> allowCreativeFlight = v, "allow creative flight for goto");
        regBool("allowElytra", () -> allowElytra, v -> allowElytra = v, "allow elytra in processes");
        regBool("allowGeyser", () -> allowGeyser, v -> allowGeyser = v, "ride 26.2 sulfur geysers");
        regBool("allowBounce", () -> allowBounce, v -> allowBounce = v, "use 26.3 shelf mushrooms");
        regBool("avoidHazards", () -> avoidHazards, v -> avoidHazards = v, "avoid damage blocks");
        regBool("avoidSensors", () -> avoidSensors, v -> avoidSensors = v, "avoid sculk sensors");
        regBool("avoidNoxious", () -> avoidNoxious, v -> avoidNoxious = v, "avoid sulfur gas");
        regBool("safeFall", () -> safeFall, v -> safeFall = v, "limit fall damage");

        regInt("maxFall", () -> maxFall, v -> maxFall = v, 1, 64, "maximum fall distance in blocks");
        regDouble("maxFallDamage", () -> maxFallDamage, v -> maxFallDamage = v, 0, 20, "maximum accepted fall damage");
        regInt("maxNodes", () -> maxNodes, v -> maxNodes = v, 1000, 20_000_000, "A* node budget");
        regInt("timeoutMs", () -> timeoutMs, v -> timeoutMs = v, 50, 60_000, "A* time budget");

        regDouble("walkCost", () -> walkCost, v -> walkCost = v, 0.01, 100, "cost of a walk step");
        regDouble("diagonalCost", () -> diagonalCost, v -> diagonalCost = v, 0.01, 100, "cost of a diagonal step");
        regDouble("sprintMultiplier", () -> sprintMultiplier, v -> sprintMultiplier = v, 0.1, 2, "sprint cost multiplier");
        regDouble("stepUpCost", () -> stepUpCost, v -> stepUpCost = v, 0, 100, "cost of stepping up");
        regDouble("fallCost", () -> fallCost, v -> fallCost = v, 0, 100, "cost per fallen block");
        regDouble("fallDamagePenalty", () -> fallDamagePenalty, v -> fallDamagePenalty = v, 0, 1000, "penalty per damage");
        regDouble("waterCost", () -> waterCost, v -> waterCost = v, 0, 100, "water movement cost");
        regDouble("swimUpCost", () -> swimUpCost, v -> swimUpCost = v, 0, 100, "swim up cost");
        regDouble("climbCost", () -> climbCost, v -> climbCost = v, 0, 100, "climbing cost");
        regDouble("breakPenalty", () -> breakPenalty, v -> breakPenalty = v, 0, 1000, "cost of breaking a block");
        regDouble("hardnessMultiplier", () -> hardnessMultiplier, v -> hardnessMultiplier = v, 0, 1000, "cost per hardness");
        regDouble("placePenalty", () -> placePenalty, v -> placePenalty = v, 0, 1000, "cost of placing a block");
        regDouble("parkourBase", () -> parkourBase, v -> parkourBase = v, 0, 1000, "base parkour cost");
        regDouble("parkourPerBlock", () -> parkourPerBlock, v -> parkourPerBlock = v, 0, 1000, "parkour cost per block");
        regDouble("hazardPenalty", () -> hazardPenalty, v -> hazardPenalty = v, 0, 10000, "hazard avoidance penalty");
        regDouble("sensorPenalty", () -> sensorPenalty, v -> sensorPenalty = v, 0, 10000, "sculk sensor penalty");
        regDouble("noxiousPenalty", () -> noxiousPenalty, v -> noxiousPenalty = v, 0, 10000, "sulfur gas penalty");
        regDouble("geyserCost", () -> geyserCost, v -> geyserCost = v, 0, 1000, "geyser launch cost");
        regDouble("bounceBonus", () -> bounceBonus, v -> bounceBonus = v, -1000, 1000, "shelf mushroom bonus");
        regDouble("cushionBonus", () -> cushionBonus, v -> cushionBonus = v, -1000, 1000, "cushion landing bonus");
        regDouble("unknownPenalty", () -> unknownPenalty, v -> unknownPenalty = v, 0, 10000, "unknown chunk penalty");

        regInt("pathRadius", () -> pathRadius, v -> pathRadius = v, 16, 160, "horizontal snapshot radius");
        regInt("verticalDown", () -> verticalDown, v -> verticalDown = v, 8, 128, "snapshot depth below player");
        regInt("verticalUp", () -> verticalUp, v -> verticalUp = v, 8, 160, "snapshot height above player");
        regBool("renderPath", () -> renderPath, v -> renderPath = v, "draw the current path");
        regBool("renderPathThroughWalls", () -> renderPathThroughWalls, v -> renderPathThroughWalls = v, "show the route through blocks");
        regBool("renderHud", () -> renderHud, v -> renderHud = v, "draw the NovaPath HUD");
        regBool("renderTrail", () -> renderTrail, v -> renderTrail = v, "draw the recently travelled route");
        regInt("trailEveryTicks", () -> trailEveryTicks, v -> trailEveryTicks = v, 1, 40, "trail spawn interval");
        regBool("notifyChat", () -> notifyChat, v -> notifyChat = v, "print status messages in chat");
        regBool("debug", () -> debug, v -> debug = v, "verbose debug logging");
        regBool("autoTool", () -> autoTool, v -> autoTool = v, "select the best tool automatically");
        regBool("legitMine", () -> legitMine, v -> legitMine = v, "only mine visible blocks");
        regInt("followRadius", () -> followRadius, v -> followRadius = v, 1, 16, "follow distance");
        regInt("mineScanRadius", () -> mineScanRadius, v -> mineScanRadius = v, 8, 96, "mining scan radius");
        regInt("buildRadius", () -> buildRadius, v -> buildRadius = v, 1, 16, "build placement radius");
        regDouble("stuckSeconds", () -> stuckSeconds, v -> stuckSeconds = v, 0.2, 10, "stuck detection time");
        regInt("replanTicks", () -> replanTicks, v -> replanTicks = v, 1, 100, "minimum ticks between replans");
        regBool("geyserBoost", () -> geyserBoost, v -> geyserBoost = v, "use sulfur geysers for vertical travel");
        regBool("cushionSafe", () -> cushionSafe, v -> cushionSafe = v, "prefer cushion landings");
        regBool("sensorStealth", () -> sensorStealth, v -> sensorStealth = v, "sneak near sculk sensors");
        regBool("noxiousAvoid", () -> noxiousAvoid, v -> noxiousAvoid = v, "avoid sulfur gas clouds");
        regBool("autoEat", () -> autoEat, v -> autoEat = v, "eat when hungry during processes");
    }

    private void regBool(String name, java.util.function.BooleanSupplier get,
                         Consumer<Boolean> set, String desc) {
        entries.put(name, new Entry(name, Type.BOOLEAN, desc,
                () -> get.getAsBoolean(), v -> set.accept((Boolean) v), 0, 1));
    }

    private void regInt(String name, java.util.function.IntSupplier get,
                        java.util.function.IntConsumer set, int min, int max, String desc) {
        entries.put(name, new Entry(name, Type.INTEGER, desc,
                () -> get.getAsInt(), v -> set.accept((Integer) v), min, max));
    }

    private void regDouble(String name, java.util.function.DoubleSupplier get,
                           java.util.function.DoubleConsumer set, double min, double max, String desc) {
        entries.put(name, new Entry(name, Type.DOUBLE, desc,
                () -> get.getAsDouble(), v -> set.accept((Double) v), min, max));
    }

    public Entry entry(String name) {
        return entries.get(name);
    }

    public Iterable<Entry> all() {
        return entries.values();
    }

    public List<String> names() {
        return new ArrayList<>(entries.keySet());
    }

    public boolean set(String name, String value) {
        Entry e = entries.get(name);
        return e != null && e.setFromString(value);
    }

    public String get(String name) {
        Entry e = entries.get(name);
        return e == null ? null : e.stringValue();
    }

    public PathSettings toPathSettings() {
        PathSettings p = new PathSettings();
        p.allowBreak = allowBreak;
        p.allowPlace = allowPlace;
        p.allowSprint = allowSprint;
        p.allowParkour = allowParkour;
        p.allowParkourPlace = allowParkourPlace;
        p.allowDiagonal = allowDiagonal;
        p.allowWater = allowWater;
        p.allowLava = allowLava;
        p.allowClimb = allowClimb;
        p.allowBoat = allowBoat;
        p.allowElytra = allowElytra;
        p.allowGeyser = allowGeyser && geyserBoost;
        p.allowBounce = allowBounce;
        p.avoidHazards = avoidHazards;
        p.avoidSensors = avoidSensors && sensorStealth;
        p.avoidNoxious = avoidNoxious && noxiousAvoid;
        p.safeFall = safeFall;
        p.maxFall = maxFall;
        p.maxFallDamage = maxFallDamage;
        p.maxNodes = maxNodes;
        p.timeoutMs = timeoutMs;
        p.walkCost = walkCost;
        p.diagonalCost = diagonalCost;
        p.sprintMultiplier = sprintMultiplier;
        p.stepUpCost = stepUpCost;
        p.fallCost = fallCost;
        p.fallDamagePenalty = fallDamagePenalty;
        p.waterCost = waterCost;
        p.swimUpCost = swimUpCost;
        p.climbCost = climbCost;
        p.breakPenalty = breakPenalty;
        p.hardnessMultiplier = hardnessMultiplier;
        p.placePenalty = placePenalty;
        p.parkourBase = parkourBase;
        p.parkourPerBlock = parkourPerBlock;
        p.hazardPenalty = hazardPenalty;
        p.sensorPenalty = sensorPenalty;
        p.noxiousPenalty = noxiousPenalty;
        p.geyserCost = geyserCost;
        p.bounceBonus = bounceBonus;
        p.cushionBonus = cushionBonus;
        p.unknownPenalty = unknownPenalty;
        return p;
    }

    public void save(Path file) throws IOException {
        Properties props = new Properties();
        for (Entry e : entries.values()) {
            props.setProperty(e.name, e.stringValue());
        }
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file)) {
            props.store(out, "NovaPath settings");
        }
    }

    public void load(Path file) throws IOException {
        if (!Files.exists(file)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            props.load(in);
        }
        for (String key : props.stringPropertyNames()) {
            Entry e = entries.get(key);
            if (e != null) {
                e.setFromString(props.getProperty(key));
            }
        }
    }
}
