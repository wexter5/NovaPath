package dev.novapath.command;

import dev.novapath.NovaPath;
import dev.novapath.client.ClientRuntime;
import dev.novapath.core.Goal;
import dev.novapath.core.Path;
import dev.novapath.core.goals.Goals;
import dev.novapath.extras.MacroManager;
import dev.novapath.mc.WorldScanner;
import dev.novapath.mc.PlayerVitals;
import dev.novapath.process.BuildProcess;
import dev.novapath.process.CushionProcess;
import dev.novapath.process.ElytraProcess;
import dev.novapath.process.ExploreProcess;
import dev.novapath.process.FarmProcess;
import dev.novapath.process.FollowProcess;
import dev.novapath.process.GotoProcess;
import dev.novapath.process.MineProcess;
import dev.novapath.process.Process;
import dev.novapath.process.TunnelProcess;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Parses {@code #commands} and wires them to processes. */
public final class CommandManager {
    @FunctionalInterface
    public interface Handler {
        void run(List<String> args);
    }

    private final ClientRuntime rt;
    private final Map<String, Handler> handlers = new LinkedHashMap<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();
    private final Map<String, String> help = new LinkedHashMap<>();
    private final Map<String, BlockPos> waypoints = new LinkedHashMap<>();
    private final Set<BlockPos> blacklist = new HashSet<>();
    private Goal stagedGoal;
    private BlockPos sel1;
    private BlockPos sel2;

    public CommandManager(ClientRuntime rt) {
        this.rt = rt;
        registerAll();
    }

    // parsing

    public void handleChat(String message) {
        if (message == null || !message.startsWith("#")) {
            return;
        }
        dispatch(message.substring(1).trim());
    }

    public void dispatch(String raw) {
        if (raw == null) {
            return;
        }
        String text = raw.trim();
        if (text.startsWith("#")) {
            text = text.substring(1).trim();
        }
        if (text.isEmpty()) {
            help(List.of());
            return;
        }
        List<String> tokens = tokenize(text);
        if (tokens.isEmpty()) {
            return;
        }
        String name = tokens.getFirst().toLowerCase(Locale.ROOT);
        String resolved = aliases.getOrDefault(name, name);
        List<String> args = tokens.subList(1, tokens.size());
        Handler handler = handlers.get(resolved);
        if (handler == null) {
            rt.notify("unknown command '" + name + "'. Try #help", ChatFormatting.RED);
            return;
        }
        if (!resolved.equals("macro")) {
            rt.macros().record(text);
        }
        try {
            handler.run(args);
        } catch (CommandError e) {
            rt.notify(e.getMessage(), ChatFormatting.RED);
        } catch (RuntimeException e) {
            rt.notify("error: " + e.getMessage(), ChatFormatting.RED);
        }
    }

    public List<String> suggest(String prefix) {
        String text = prefix.substring(1).toLowerCase(Locale.ROOT);
        String[] parts = text.split(" +", -1);
        String partial = parts[parts.length - 1];
        java.util.stream.Stream<String> candidates;
        if (parts.length == 1) {
            candidates = java.util.stream.Stream.concat(handlers.keySet().stream(), aliases.keySet().stream());
        } else {
            String command = aliases.getOrDefault(parts[0], parts[0]);
            candidates = switch (command) {
                case "mine", "find" -> BuiltInRegistries.BLOCK.keySet().stream()
                        .map(id -> partial.contains(":") || !id.getNamespace().equals("minecraft")
                                ? id.toString() : id.getPath());
                case "set", "settings" -> parts.length == 2 ? rt.settings().names().stream()
                        : java.util.stream.Stream.of("true", "false");
                case "goto", "route" -> waypoints.keySet().stream();
                case "goal" -> java.util.stream.Stream.of("clear", "~");
                case "path" -> java.util.stream.Stream.of("status");
                case "render" -> parts.length == 2 ? java.util.stream.Stream.of("path", "walls", "hud", "trail")
                        : java.util.stream.Stream.of("on", "off");
                case "elytra" -> parts.length == 2 ? java.util.stream.Stream.of("plan", "land")
                        : java.util.stream.Stream.empty();
                case "cushion" -> java.util.stream.Stream.of("sit");
                case "wp" -> parts.length == 2 ? java.util.stream.Stream.of("save", "goto", "list", "del")
                        : waypoints.keySet().stream();
                default -> java.util.stream.Stream.empty();
            };
        }
        return candidates.filter(candidate -> candidate.startsWith(partial)).distinct().sorted().limit(100).toList();
    }

    public void resetSession() {
        stagedGoal = null;
        waypoints.clear();
        blacklist.clear();
        sel1 = null;
        sel2 = null;
    }

    public void tickQueue() {
        if (rt.queue().isEmpty()) {
            return;
        }
        if (rt.processes().isBusy() || rt.pathing().isActive() || rt.pathing().isManual()) {
            return;
        }
        String next = rt.queue().poll();
        if (next != null) {
            dispatch(next);
        }
    }

    private static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = null;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    cur.append(c);
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                if (cur == null) {
                    cur = new StringBuilder();
                }
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (cur != null) {
                    out.add(cur.toString());
                    cur = null;
                }
            } else {
                if (cur == null) {
                    cur = new StringBuilder();
                }
                cur.append(c);
            }
        }
        if (cur != null) {
            out.add(cur.toString());
        }
        return out;
    }

    private void reg(String name, String description, Handler handler) {
        handlers.put(name, handler);
        help.put(name, description);
    }

    private void alias(String alias, String target) {
        aliases.put(alias, target);
    }

    // helpers

    private Minecraft mc() {
        return rt.mc();
    }

    private LocalPlayer player() {
        LocalPlayer p = mc().player;
        if (p == null) {
            throw new CommandError("no player");
        }
        return p;
    }

    private double coord(String raw, double base) {
        if (raw.startsWith("~")) {
            String rest = raw.substring(1);
            double off = rest.isEmpty() ? 0.0 : Double.parseDouble(rest);
            return base + off;
        }
        return Double.parseDouble(raw);
    }

    private int intCoord(String raw, double base) {
        return (int) Math.floor(coord(raw, base) + 1.0E-7);
    }

    private int integer(String raw) {
        return (int) Math.floor(Double.parseDouble(raw));
    }

    private void start(Process process) {
        rt.processes().start(process);
        rt.notify("started " + process.name(), ChatFormatting.AQUA);
    }

    private Goal waypointGoal(String name) {
        BlockPos pos = waypoints.get(name.toLowerCase(Locale.ROOT));
        if (pos == null) {
            throw new CommandError("unknown waypoint '" + name + "'");
        }
        return Goals.near(pos.getX(), pos.getY(), pos.getZ(), 2.0);
    }

    private Goal playerGoal(String name) {
        LocalPlayer me = player();
        for (Player p : mc().level.players()) {
            if (p != me && p.getName().getString().equalsIgnoreCase(name)) {
                return Goals.near((int) Math.floor(p.getX()), (int) Math.floor(p.getY()),
                        (int) Math.floor(p.getZ()), 2.0);
            }
        }
        throw new CommandError("player '" + name + "' not found");
    }

    // registration

    private void registerAll() {
        alias("g", "goto");
        alias("stop", "cancel");
        alias("forcecancel", "cancel");
        alias("s", "set");
        alias("top", "surface");
        alias("boost", "geo");
        alias("m", "mine");
        alias("f", "follow");

        alias("waypoints", "wp");
        reg("pause", "pause automation", a -> rt.setPaused(true));
        reg("resume", "resume automation", a -> rt.setPaused(false));
        reg("paused", "show automation state", a -> rt.notify(rt.isPaused() ? "paused" : "not paused"));
        reg("sethome", "save home", a -> waypoint(List.of("save", "home")));
        reg("home", "walk home", a -> waypoint(List.of("goto", "home")));
        reg("help", "list commands, or #help <command>", this::help);
        reg("version", "show the NovaPath version", a ->
                rt.notify("NovaPath " + NovaPath.VERSION + " for Minecraft 26.3", ChatFormatting.AQUA));

        reg("goto", "#goto <x> <z> | <x> <y> <z> | <waypoint>", this::gotoCommand);
        reg("goal", "#goal [<y>|<x> <z>|<x> <y> <z>|clear]", this::goal);
        reg("path", "#path [status] - start a staged goal or show statistics", this::path);
        reg("cancel", "cancel the current process and path", a -> {
            rt.processes().cancel();
            rt.queue().clear();
            rt.macros().cancelPlayback();
            rt.setPaused(false);
            rt.notify("cancelled", ChatFormatting.YELLOW);
        });
        reg("thisway", "#thisway <blocks> - walk straight ahead", this::thisway);
        reg("come", "walk to the nearest other player", this::come);
        reg("surface", "walk to the surface at your x/z", this::surface);
        reg("axis", "#axis [<x> <z>] - walk to the world axis", this::axis);
        reg("invert", "invert the current goal", this::invert);
        reg("eta", "estimate time to the goal", this::eta);

        reg("set", "#set <setting> <value>", this::set);
        reg("settings", "#settings [name] - list settings", this::settings);
        reg("render", "#render <path|walls|hud|trail> <on|off>", this::render);
        reg("saveall", "save settings to disk", a -> rt.saveSettings());
        reg("reloadall", "reload settings from disk", a -> rt.reloadSettings());

        reg("mine", "#mine [count] <block> [<block>...] ", this::mine);
        reg("follow", "#follow [player <name>|entity <id>]", this::follow);
        reg("explore", "#explore [radius]", this::explore);
        reg("farm", "harvest mature crops nearby", a -> start(new FarmProcess(rt)));
        reg("tunnel", "#tunnel <height> <width> [length]", this::tunnel);
        reg("build", "#build fill|wall|bridge|tower ...", this::build);
        reg("elytra", "#elytra <x> <z> | plan <x> <z> | land", this::elytra);
        reg("proc", "show the running process", a ->
                rt.notify("process: " + rt.processes().status() + ", queued: " + rt.processes().queued()));
        reg("repack", "suggest a garbage collection", a -> {
            System.gc();
            rt.notify("gc requested", ChatFormatting.DARK_GRAY);
        });
        reg("gc", "same as #repack", a -> {
            System.gc();
            rt.notify("gc requested", ChatFormatting.DARK_GRAY);
        });
        reg("damn", "damn", a -> rt.notify("damn"));

        reg("find", "#find <block> [radius]", this::find);
        reg("survey", "survey 26.3 wilderness features nearby", this::survey);
        reg("camp", "walk to the nearest straw bed / camp", this::camp);
        reg("geo", "walk to the nearest sulfur geyser", this::geo);
        reg("cushion", "#cushion [sit] - walk to or sit on a nearby cushion", this::cushion);
        reg("wp", "#wp save|goto|list|del <name>", this::waypoint);
        reg("click", "#click <x> <y> <z> - right click a block", this::click);
        reg("sel", "#sel pos1|pos2|fill|clear", this::selection);
        reg("route", "#route <waypoint> <waypoint> [...] - visit waypoints in order", this::route);
        reg("queue", "#queue add <command>|list|clear", this::queue);
        reg("macro", "#macro record|stop|play|list|del|speed", this::macro);
        reg("blacklist", "show or clear the position blacklist", this::blacklist);
        reg("stats", "show player and path stats", this::stats);
    }

    // navigation commands

    private void gotoCommand(List<String> args) {
        if (args.isEmpty()) {
            throw new CommandError("usage: #goto <x> <z> | <x> <y> <z> | <waypoint>");
        }
        LocalPlayer p = player();
        Goal goal;
        if (args.size() == 1) {
            String arg = args.getFirst();
            try {
                int x = intCoord(arg, p.getX());
                goal = Goals.xz(x, intCoord("~", p.getZ()));
            } catch (NumberFormatException e) {
                if (waypoints.containsKey(arg.toLowerCase(Locale.ROOT))) {
                    goal = waypointGoal(arg);
                } else {
                    goal = playerGoal(arg);
                }
            }
        } else if (args.size() == 2) {
            int x = intCoord(args.get(0), p.getX());
            int z = intCoord(args.get(1), p.getZ());
            goal = Goals.xz(x, z);
        } else {
            int x = intCoord(args.get(0), p.getX());
            int y = intCoord(args.get(1), p.getY());
            int z = intCoord(args.get(2), p.getZ());
            goal = Goals.block(x, y, z);
        }
        start(new GotoProcess(rt, goal, true));
    }

    private void goal(List<String> args) {
        if (args.isEmpty()) {
            Goal goal = stagedGoal != null ? stagedGoal : rt.pathing().goal();
            rt.notify(goal == null ? "no goal" : "goal: " + goal.describe());
            return;
        }
        if (args.equals(List.of("clear"))) {
            stagedGoal = null;
            rt.processes().cancel();
            rt.notify("goal cleared");
            return;
        }
        LocalPlayer p = player();
        stagedGoal = switch (args.size()) {
            case 1 -> Goals.y(intCoord(args.getFirst(), p.getY()));
            case 2 -> Goals.xz(intCoord(args.get(0), p.getX()), intCoord(args.get(1), p.getZ()));
            case 3 -> Goals.block(intCoord(args.get(0), p.getX()), intCoord(args.get(1), p.getY()),
                    intCoord(args.get(2), p.getZ()));
            default -> throw new CommandError("usage: #goal [<y>|<x> <z>|<x> <y> <z>|clear]");
        };
        rt.notify("goal: " + stagedGoal.describe() + " | #path to start");
    }

    private void path(List<String> args) {
        if (args.isEmpty() && stagedGoal != null) {
            start(new GotoProcess(rt, stagedGoal));
            stagedGoal = null;
            return;
        }
        if (!args.isEmpty() && !args.equals(List.of("status"))) {
            throw new CommandError("usage: #path [status]");
        }
        Path path = rt.pathing().currentPath();
        if (path == null) {
            rt.notify("no path");
            return;
        }
        rt.notify(String.format(Locale.ROOT,
                "nodes=%d cost=%.2f length=%.1f complete=%s visited=%d",
                path.size(), path.totalCost(), path.horizontalLength(), path.complete(), path.visited()));
    }

    private void thisway(List<String> args) {
        int dist = args.isEmpty() ? 64 : integer(args.getFirst());
        LocalPlayer p = player();
        double rad = Math.toRadians(p.getYRot());
        int x = (int) Math.floor(p.getX() - Math.sin(rad) * dist);
        int z = (int) Math.floor(p.getZ() + Math.cos(rad) * dist);
        start(new GotoProcess(rt, Goals.xz(x, z)));
    }

    private void come(List<String> args) {
        LocalPlayer me = player();
        Player best = null;
        double bestD = Double.MAX_VALUE;
        for (Player p : mc().level.players()) {
            if (p == me) {
                continue;
            }
            double d = p.distanceToSqr(me);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        if (best == null) {
            throw new CommandError("no other players nearby");
        }
        start(new GotoProcess(rt, Goals.near((int) Math.floor(best.getX()),
                (int) Math.floor(best.getY()), (int) Math.floor(best.getZ()), 2.0)));
    }

    private void surface(List<String> args) {
        LocalPlayer p = player();
        int x = (int) Math.floor(p.getX());
        int z = (int) Math.floor(p.getZ());
        int y = mc().level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        start(new GotoProcess(rt, Goals.block(x, y, z)));
    }

    private void axis(List<String> args) {
        int x = args.size() >= 2 ? integer(args.get(0)) : 0;
        int z = args.size() >= 2 ? integer(args.get(1)) : 0;
        start(new GotoProcess(rt, Goals.axis(x, z, 64)));
    }

    private void invert(List<String> args) {
        Goal goal = rt.pathing().goal();
        if (goal == null) {
            throw new CommandError("no goal to invert");
        }
        rt.pathing().setGoal(Goals.inverted(goal));
        rt.notify("goal inverted");
    }

    private void eta(List<String> args) {
        Path path = rt.pathing().currentPath();
        if (path == null) {
            rt.notify("no active path");
            return;
        }
        var vitals = PlayerVitals.read(player());
        double speed = vitals.speed() >= 0.5 ? vitals.speed()
                : (rt.settings().allowSprint && vitals.canSprint() ? 5.4 : 4.3);
        double seconds = path.totalCost() / speed;
        rt.notify(String.format(Locale.ROOT, "eta ~%.1fs (%d nodes)", seconds, path.size()));
    }

    // settings

    private void set(List<String> args) {
        if (args.size() < 2) {
            throw new CommandError("usage: #set <name> <value>");
        }
        String name = args.get(0);
        String value = String.join(" ", args.subList(1, args.size()));
        if (rt.settings().entry(name) == null) {
            throw new CommandError("unknown setting '" + name + "'");
        }
        if (rt.settings().set(name, value)) {
            rt.notify(name + " = " + rt.settings().get(name), ChatFormatting.GREEN);
            rt.saveSettingsQuietly();
        } else {
            rt.notify("invalid value for " + name, ChatFormatting.RED);
        }
    }

    private void settings(List<String> args) {
        if (!args.isEmpty()) {
            String name = args.getFirst();
            var entry = rt.settings().entry(name);
            if (entry == null) {
                throw new CommandError("unknown setting '" + name + "'");
            }
            rt.notify(name + " = " + entry.stringValue() + "  // " + entry.description);
            return;
        }
        rt.notify("settings (" + rt.settings().names().size() + "): " + String.join(", ", rt.settings().names()),
                ChatFormatting.AQUA);
    }

    private void render(List<String> args) {
        if (args.isEmpty()) {
            rt.notify("render path=" + rt.settings().renderPath + " hud=" + rt.settings().renderHud
                    + " trail=" + rt.settings().renderTrail + " walls=" + rt.settings().renderPathThroughWalls);
            return;
        }
        String what = args.getFirst().toLowerCase(Locale.ROOT);
        boolean on = args.size() < 2 || !args.get(1).equalsIgnoreCase("off");
        switch (what) {
            case "path" -> rt.settings().set("renderPath", String.valueOf(on));
            case "hud" -> rt.settings().set("renderHud", String.valueOf(on));
            case "trail" -> rt.settings().set("renderTrail", String.valueOf(on));
            case "walls" -> rt.settings().set("renderPathThroughWalls", String.valueOf(on));
            default -> throw new CommandError("usage: #render <path|walls|hud|trail> <on|off>");
        }
        rt.saveSettingsQuietly();
        rt.notify("render " + what + " = " + on);
    }

    // processes

    private void mine(List<String> args) {
        if (args.isEmpty()) {
            throw new CommandError("usage: #mine [count] <block> [<block>...]");
        }
        int first = args.getFirst().matches("[0-9]+") ? 1 : 0;
        int end = args.size();
        int max = first == 1 ? integer(args.getFirst()) : -1;
        if (first == 0 && end == 2 && args.getLast().matches("[0-9]+")) {
            max = integer(args.getLast());
            end--;
        }
        if (first == end || max == 0) {
            throw new CommandError("specify at least one block and a positive count");
        }
        var queries = args.subList(first, end).stream().map(query -> query.toLowerCase(Locale.ROOT)).toList();
        var predicates = queries.stream().map(this::miningPredicate).toList();
        boolean diamond = queries.stream().allMatch(query ->
                isDiamondOreFamily(query) || query.equals("deepslate_diamond_ore")
                        || query.equals("minecraft:deepslate_diamond_ore"));
        start(new MineProcess(rt, state -> predicates.stream().anyMatch(predicate -> predicate.test(state)),
                String.join(" ", queries), max, diamond));
    }

    private static boolean isDiamondOreFamily(String query) {
        return query.equals("diamond") || query.equals("diamond_ore") || query.equals("minecraft:diamond_ore");
    }

    private java.util.function.Predicate<BlockState> miningPredicate(String query) {
        if (isDiamondOreFamily(query)) {
            return state -> state.is(Blocks.DIAMOND_ORE) || state.is(Blocks.DEEPSLATE_DIAMOND_ORE);
        }
        return blockPredicate(query);
    }
    private java.util.function.Predicate<BlockState> blockPredicate(String query) {
        Identifier id;
        try {
            id = Identifier.parse(query.contains(":") ? query : "minecraft:" + query);
        } catch (RuntimeException e) {
            id = null;
        }
        Block exact = id == null ? null : BuiltInRegistries.BLOCK.getValue(id);
        if (exact != null) {
            Block target = exact;
            return state -> state.getBlock() == target;
        }
        Set<Block> matches = new HashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            Identifier key = BuiltInRegistries.BLOCK.getKey(block);
            if (key == null) {
                continue;
            }
            String path = key.getPath();
            String display = block.getName().getString().toLowerCase(Locale.ROOT);
            if (path.contains(query) || display.contains(query)) {
                matches.add(block);
            }
        }
        if (matches.isEmpty()) {
            throw new CommandError("unknown block '" + query + "'");
        }
        return state -> matches.contains(state.getBlock());
    }

    private void follow(List<String> args) {
        if (args.isEmpty()) {
            LocalPlayer me = player();
            Player best = null;
            double bestD = Double.MAX_VALUE;
            for (Player p : mc().level.players()) {
                if (p == me) {
                    continue;
                }
                double d = p.distanceToSqr(me);
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            if (best == null) {
                throw new CommandError("no other players nearby");
            }
            start(new FollowProcess(rt, best.getName().getString()));
            return;
        }
        if (args.getFirst().equalsIgnoreCase("entity")) {
            if (args.size() < 2) {
                throw new CommandError("usage: #follow entity <id>");
            }
            Identifier id = Identifier.parse(args.get(1).contains(":") ? args.get(1) : "minecraft:" + args.get(1));
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(id);
            if (type == null) {
                throw new CommandError("unknown entity '" + args.get(1) + "'");
            }
            start(new FollowProcess(rt, type));
            return;
        }
        String name = args.getFirst().equalsIgnoreCase("player") && args.size() >= 2 ? args.get(1) : args.getFirst();
        start(new FollowProcess(rt, name));
    }

    private void explore(List<String> args) {
        int radius = args.isEmpty() ? 512 : integer(args.getFirst());
        start(new ExploreProcess(rt, Math.max(64, radius)));
    }

    private void tunnel(List<String> args) {
        int height = args.size() >= 1 ? integer(args.get(0)) : 3;
        int width = args.size() >= 2 ? integer(args.get(1)) : 1;
        int length = args.size() >= 3 ? integer(args.get(2)) : 128;
        start(new TunnelProcess(rt, height, width, length));
    }

    private void elytra(List<String> args) {
        LocalPlayer p = player();
        if (args.equals(List.of("land"))) {
            if (rt.processes().current() instanceof ElytraProcess flight) {
                flight.landHere();
            } else {
                throw new CommandError("no active elytra autopilot");
            }
            return;
        }
        boolean plan = args.size() == 3 && args.getFirst().equalsIgnoreCase("plan");
        if (!plan && args.size() != 2) {
            throw new CommandError("usage: #elytra <x> <z> | plan <x> <z> | land");
        }
        int first = plan ? 1 : 0;
        int x = intCoord(args.get(first), p.getX());
        int z = intCoord(args.get(first + 1), p.getZ());
        if (plan) {
            rt.notify(ElytraProcess.plan(p, x, z));
        } else if (rt.settings().allowElytra) {
            start(new ElytraProcess(rt, x, z));
        } else {
            throw new CommandError("elytra autopilot is disabled");
        }
    }
    // building

    private void build(List<String> args) {
        if (args.isEmpty()) {
            throw new CommandError("usage: #build fill <x1> <y1> <z1> <x2> <y2> <z2> | wall <len> <h> | bridge <len> | tower <h>");
        }
        LocalPlayer p = player();
        String kind = args.getFirst().toLowerCase(Locale.ROOT);
        List<BlockPos> targets = new ArrayList<>();
        switch (kind) {
            case "fill" -> {
                if (args.size() < 7) {
                    throw new CommandError("usage: #build fill <x1> <y1> <z1> <x2> <y2> <z2>");
                }
                int x1 = intCoord(args.get(1), p.getX());
                int y1 = intCoord(args.get(2), p.getY());
                int z1 = intCoord(args.get(3), p.getZ());
                int x2 = intCoord(args.get(4), p.getX());
                int y2 = intCoord(args.get(5), p.getY());
                int z2 = intCoord(args.get(6), p.getZ());
                int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
                int minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
                int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
                long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
                if (volume > 4096) {
                    throw new CommandError("fill too large (" + volume + " blocks, max 4096)");
                }
                for (int x = minX; x <= maxX; x++) {
                    for (int y = minY; y <= maxY; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            targets.add(new BlockPos(x, y, z));
                        }
                    }
                }
            }
            case "wall" -> {
                int len = args.size() >= 2 ? integer(args.get(1)) : 8;
                int h = args.size() >= 3 ? integer(args.get(2)) : 3;
                Direction dir = Direction.fromYRot(p.getYRot());
                BlockPos base = p.blockPosition().relative(dir, 2);
                for (int d = 0; d < len; d++) {
                    for (int y = 0; y < h; y++) {
                        targets.add(base.relative(dir, d).above(y));
                    }
                }
            }
            case "bridge" -> {
                int len = args.size() >= 2 ? integer(args.get(1)) : 16;
                Direction dir = Direction.fromYRot(p.getYRot());
                BlockPos base = p.blockPosition().relative(dir, 1).below();
                for (int d = 0; d < len; d++) {
                    targets.add(base.relative(dir, d));
                }
            }
            case "tower" -> {
                int h = args.size() >= 2 ? integer(args.get(1)) : 8;
                Direction dir = Direction.fromYRot(p.getYRot());
                BlockPos base = p.blockPosition().relative(dir, 2);
                for (int y = 0; y < h; y++) {
                    for (int dx = 0; dx < 2; dx++) {
                        for (int dz = 0; dz < 2; dz++) {
                            targets.add(base.offset(dx, y, dz));
                        }
                    }
                }
            }
            case "camp" -> {
                Direction dir = Direction.fromYRot(p.getYRot());
                BlockPos base = p.blockPosition().relative(dir, 3);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        targets.add(base.offset(dx, -1, dz));
                    }
                }
                targets.add(base.above(1));
                targets.add(base.above(2));
            }
            default -> throw new CommandError("unknown build type '" + kind + "'");
        }
        if (targets.isEmpty()) {
            throw new CommandError("nothing to build");
        }
        start(new BuildProcess(rt, targets));
    }

    // scanning / new mechanics

    private void find(List<String> args) {
        if (args.isEmpty()) {
            throw new CommandError("usage: #find <block> [radius]");
        }
        String query = args.getFirst().toLowerCase(Locale.ROOT);
        int radius = args.size() >= 2 ? integer(args.get(1)) : 32;
        var predicate = blockPredicate(query);
        List<WorldScanner.Found> found = WorldScanner.scan(mc().level, player().blockPosition(),
                radius, 256, 120, predicate);
        if (found.isEmpty()) {
            rt.notify("no " + query + " within " + radius);
            return;
        }
        StringBuilder sb = new StringBuilder("found " + found.size() + " " + query + ": ");
        for (int i = 0; i < Math.min(5, found.size()); i++) {
            BlockPos pos = found.get(i).pos();
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(pos.toShortString());
        }
        rt.notify(sb.toString(), ChatFormatting.AQUA);
    }

    private void survey(List<String> args) {
        int radius = args.isEmpty() ? 64 : integer(args.getFirst());
        List<WorldScanner.Found> found = WorldScanner.scan(mc().level, player().blockPosition(),
                radius, 512, 180, CommandManager::isWildernessFeature);
        if (found.isEmpty()) {
            rt.notify("no 26.3 wilderness features within " + radius);
            return;
        }
        int beds = 0, mushrooms = 0, camps = 0, logs = 0;
        for (WorldScanner.Found f : found) {
            BlockState state = mc().level.getBlockState(f.pos());
            if (state.getBlock() == Blocks.STRAW_BED) {
                beds++;
            } else if (state.getBlock() == Blocks.SHELF_MUSHROOM) {
                mushrooms++;
            } else if (state.getBlock() == Blocks.CAMPFIRE || state.getBlock() == Blocks.SOUL_CAMPFIRE) {
                camps++;
            } else if (state.getBlock() == Blocks.POPLAR_LOG) {
                logs++;
            }
        }
        rt.notify("survey: beds=" + beds + " mushrooms=" + mushrooms + " campfires=" + camps + " poplar=" + logs
                + " | nearest " + found.getFirst().pos().toShortString(), ChatFormatting.AQUA);
    }

    private static boolean isWildernessFeature(BlockState state) {
        Block b = state.getBlock();
        return b == Blocks.STRAW_BED || b == Blocks.SHELF_MUSHROOM || b == Blocks.CAMPFIRE
                || b == Blocks.SOUL_CAMPFIRE || b == Blocks.POPLAR_LOG;
    }

    private void camp(List<String> args) {
        List<WorldScanner.Found> found = WorldScanner.scan(mc().level, player().blockPosition(),
                96, 128, 120, state -> state.getBlock() == Blocks.STRAW_BED);
        if (found.isEmpty()) {
            throw new CommandError("no straw bed within 96 blocks");
        }
        BlockPos pos = found.getFirst().pos();
        start(new GotoProcess(rt, Goals.near(pos.getX(), pos.getY(), pos.getZ(), 2.0)));
    }

    private void geo(List<String> args) {
        List<WorldScanner.Found> found = WorldScanner.scan(mc().level, player().blockPosition(),
                96, 64, 120, state -> state.getBlock() == Blocks.POTENT_SULFUR);
        if (found.isEmpty()) {
            throw new CommandError("no potent sulfur within 96 blocks");
        }
        BlockPos pos = found.getFirst().pos();
        rt.notify("geyser at " + pos.toShortString() + " (depth " + (player().getBlockY() - pos.getY()) + ")");
        start(new GotoProcess(rt, Goals.near(pos.getX(), pos.getY() + 1, pos.getZ(), 2.0)));
    }

    private void cushion(List<String> args) {
        boolean sit = args.equals(List.of("sit"));
        if (!args.isEmpty() && !sit) {
            throw new CommandError("usage: #cushion [sit]");
        }
        LocalPlayer p = player();
        var list = mc().level.getEntitiesOfClass(Cushion.class, p.getBoundingBox().inflate(96.0));
        Cushion best = null;
        double bestD = Double.MAX_VALUE;
        for (Cushion c : list) {
            if (sit && c.isVehicle()) {
                continue;
            }
            double d = c.distanceToSqr(p);
            if (d < bestD) {
                bestD = d;
                best = c;
            }
        }
        if (best == null) {
            throw new CommandError("no cushion within 96 blocks");
        }
        if (sit) {
            start(new CushionProcess(rt, best));
            return;
        }
        BlockPos pos = best.blockPosition();
        rt.notify("cushion at " + pos.toShortString());
        start(new GotoProcess(rt, Goals.near(pos.getX(), pos.getY() + 1, pos.getZ(), 1.0)));
    }

    // waypoints, selection, misc

    private void route(List<String> args) {
        if (args.size() < 2) {
            throw new CommandError("usage: #route <waypoint> <waypoint> [...]");
        }
        player();
        var goals = args.stream().map(this::waypointGoal).toList();
        start(new GotoProcess(rt, goals.getFirst()));
        for (Goal goal : goals.subList(1, goals.size())) {
            rt.processes().enqueue(new GotoProcess(rt, goal));
        }
    }

    private void waypoint(List<String> args) {
        if (args.isEmpty()) {
            rt.notify("waypoints: " + (waypoints.isEmpty() ? "none" : String.join(", ", waypoints.keySet())));
            return;
        }
        String sub = args.getFirst().toLowerCase(Locale.ROOT);
        switch (sub) {
            case "save" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #wp save <name>");
                }
                String name = args.get(1).toLowerCase(Locale.ROOT);
                waypoints.put(name, player().blockPosition());
                rt.notify("saved waypoint '" + name + "' at " + player().blockPosition().toShortString());
            }
            case "goto" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #wp goto <name>");
                }
                start(new GotoProcess(rt, waypointGoal(args.get(1))));
            }
            case "del", "delete" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #wp del <name>");
                }
                if (waypoints.remove(args.get(1).toLowerCase(Locale.ROOT)) == null) {
                    throw new CommandError("unknown waypoint");
                }
                rt.notify("deleted");
            }
            case "list" -> rt.notify("waypoints: " + (waypoints.isEmpty() ? "none" : String.join(", ", waypoints.keySet())));
            default -> throw new CommandError("usage: #wp save|goto|list|del <name>");
        }
    }

    private void click(List<String> args) {
        if (args.size() < 3) {
            throw new CommandError("usage: #click <x> <y> <z>");
        }
        LocalPlayer p = player();
        int x = intCoord(args.get(0), p.getX());
        int y = intCoord(args.get(1), p.getY());
        int z = intCoord(args.get(2), p.getZ());
        BlockPos pos = new BlockPos(x, y, z);
        if (mc().gameMode == null) {
            return;
        }
        Vec3 hit = Vec3.atCenterOf(pos).add(0, 0.5, 0);
        mc().gameMode.useItemOn(p, InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, Direction.UP, pos, false));
    }

    private void selection(List<String> args) {
        String sub = args.isEmpty() ? "info" : args.getFirst().toLowerCase(Locale.ROOT);
        switch (sub) {
            case "pos1" -> {
                sel1 = player().blockPosition();
                rt.notify("pos1 = " + sel1.toShortString());
            }
            case "pos2" -> {
                sel2 = player().blockPosition();
                rt.notify("pos2 = " + sel2.toShortString());
            }
            case "clear" -> {
                sel1 = null;
                sel2 = null;
                rt.notify("selection cleared");
            }
            case "fill" -> {
                if (sel1 == null || sel2 == null) {
                    throw new CommandError("set pos1 and pos2 first");
                }
                List<BlockPos> targets = new ArrayList<>();
                int minX = Math.min(sel1.getX(), sel2.getX()), maxX = Math.max(sel1.getX(), sel2.getX());
                int minY = Math.min(sel1.getY(), sel2.getY()), maxY = Math.max(sel1.getY(), sel2.getY());
                int minZ = Math.min(sel1.getZ(), sel2.getZ()), maxZ = Math.max(sel1.getZ(), sel2.getZ());
                long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
                if (volume > 8192) {
                    throw new CommandError("selection too large (" + volume + ", max 8192)");
                }
                for (int x = minX; x <= maxX; x++) {
                    for (int y = minY; y <= maxY; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            targets.add(new BlockPos(x, y, z));
                        }
                    }
                }
                start(new BuildProcess(rt, targets));
            }
            default -> rt.notify(sel1 == null || sel2 == null ? "no selection"
                    : "sel " + sel1.toShortString() + " -> " + sel2.toShortString());
        }
    }

    private void queue(List<String> args) {
        if (args.isEmpty()) {
            rt.notify("queue: " + rt.queue().size() + " entries");
            return;
        }
        String sub = args.getFirst().toLowerCase(Locale.ROOT);
        switch (sub) {
            case "add" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #queue add <command>");
                }
                String command = String.join(" ", args.subList(1, args.size()));
                rt.queue().add(command);
                rt.notify("queued: " + command);
            }
            case "list" -> {
                List<String> list = rt.queue().list();
                rt.notify(list.isEmpty() ? "queue is empty" : String.join(" | ", list));
            }
            case "clear" -> {
                rt.queue().clear();
                rt.notify("queue cleared");
            }
            default -> throw new CommandError("usage: #queue add <command>|list|clear");
        }
    }

    private void macro(List<String> args) {
        MacroManager macros = rt.macros();
        if (args.isEmpty()) {
            rt.notify(macros.describe());
            return;
        }
        String sub = args.getFirst().toLowerCase(Locale.ROOT);
        switch (sub) {
            case "record" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #macro record <name>");
                }
                macros.startRecording(macros.normalize(args.get(1)));
            }
            case "stop" -> macros.stopRecording();
            case "play" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #macro play <name>");
                }
                macros.play(macros.normalize(args.get(1)));
            }
            case "list" -> rt.notify("macros: " + (macros.names().isEmpty() ? "none" : String.join(", ", macros.names())));
            case "del", "delete" -> {
                if (args.size() < 2 || !macros.delete(macros.normalize(args.get(1)))) {
                    throw new CommandError("unknown macro");
                }
                rt.notify("macro deleted");
            }
            case "speed" -> {
                if (args.size() < 2) {
                    throw new CommandError("usage: #macro speed <ticks>");
                }
                macros.setTickDelay(integer(args.get(1)));
                rt.notify("macro speed = " + integer(args.get(1)) + " ticks");
            }
            default -> throw new CommandError("usage: #macro record|stop|play|list|del|speed");
        }
    }

    private void blacklist(List<String> args) {
        if (!args.isEmpty() && args.getFirst().equalsIgnoreCase("clear")) {
            blacklist.clear();
            rt.notify("blacklist cleared");
            return;
        }
        rt.notify("blacklist: " + blacklist.size() + " positions");
    }

    private void stats(List<String> args) {
        LocalPlayer p = player();
        var vitals = PlayerVitals.read(p);
        rt.notify(String.format(Locale.ROOT,
                "HP %.1f/%.1f (+%.1f) | armor %d (toughness %.1f) | food %d (saturation %.1f) | air %d/%d",
                vitals.health(), vitals.maxHealth(), vitals.absorption(), vitals.armor(), vitals.armorToughness(),
                vitals.food(), vitals.saturation(), vitals.air(), vitals.maxAir()));
        rt.notify(String.format(Locale.ROOT,
                "speed %.2f b/s | vertical %.2f b/s | fall %.1f | water %s | submerged %s | lava %s | fire %s | freezing %s",
                vitals.speed(), vitals.verticalSpeed(), vitals.fallDistance(), vitals.inWater(), vitals.submerged(),
                vitals.inLava(), vitals.onFire(), vitals.freezing()));
        rt.notify(String.format(Locale.ROOT, "pos %d %d %d | %s",
                p.getBlockX(), p.getBlockY(), p.getBlockZ(), mc().level.dimension().identifier()));
    }
    private void help(List<String> args) {
        if (!args.isEmpty()) {
            String name = aliases.getOrDefault(args.getFirst().toLowerCase(Locale.ROOT),
                    args.getFirst().toLowerCase(Locale.ROOT));
            String desc = help.get(name);
            if (desc == null) {
                throw new CommandError("unknown command '" + name + "'");
            }
            rt.notify("#" + name + " - " + desc);
            return;
        }
        List<String> names = new ArrayList<>(help.keySet());
        names.sort(Comparator.naturalOrder());
        rt.notify("commands (" + names.size() + "): " + String.join(", ", names), ChatFormatting.AQUA);
        rt.notify("type #help <command> for details", ChatFormatting.DARK_AQUA);
    }

    private static final class CommandError extends RuntimeException {
        CommandError(String message) {
            super(message);
        }
    }
}
