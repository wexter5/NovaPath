package dev.novapath.client;

import com.mojang.logging.LogUtils;
import dev.novapath.command.CommandManager;
import dev.novapath.extras.GoalQueue;
import dev.novapath.extras.MacroManager;
import dev.novapath.mc.PlayerVitals;
import dev.novapath.pathing.PathingBehavior;
import dev.novapath.process.GotoProcess;
import dev.novapath.process.MineProcess;
import dev.novapath.process.ProcessManager;
import dev.novapath.process.TunnelProcess;
import dev.novapath.settings.Settings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;

/** Shared client services. One instance per game session. */
public final class ClientRuntime {
    private static final Logger LOG = LogUtils.getLogger();
    private static ClientRuntime instance;

    private final Minecraft mc;
    private final Settings settings;
    private final PathingBehavior pathing;
    private final ProcessManager processes;
    private final MacroManager macros;
    private final GoalQueue queue;
    private final CommandManager commands;
    private final HudRenderer hud;
    private final PathRenderer renderer;
    private final Path configFile;

    private final FlightLook flightLook = new FlightLook();
    private final FluidEscape fluidEscape = new FluidEscape(this);
    private PlayerVitals vitals;
    private boolean paused;
    public KeyMapping keyToggle;

    public static ClientRuntime create() {
        instance = new ClientRuntime();
        return instance;
    }

    public static ClientRuntime get() {
        return instance;
    }

    private ClientRuntime() {
        this.mc = Minecraft.getInstance();
        this.settings = new Settings();
        this.configFile = mc.gameDirectory.toPath().resolve("config").resolve("novapath.properties");
        try {
            settings.load(configFile);
        } catch (IOException e) {
            LOG.warn("Could not load NovaPath settings", e);
        }
        this.pathing = new PathingBehavior(mc, settings);
        this.processes = new ProcessManager(this);
        this.macros = new MacroManager(this);
        this.queue = new GoalQueue();
        this.commands = new CommandManager(this);
        this.hud = new HudRenderer(this);
        this.renderer = new PathRenderer(this);
    }

    public Minecraft mc() {
        return mc;
    }

    public Settings settings() {
        return settings;
    }

    public PathingBehavior pathing() {
        return pathing;
    }

    public ProcessManager processes() {
        return processes;
    }

    public MacroManager macros() {
        return macros;
    }

    public GoalQueue queue() {
        return queue;
    }

    public CommandManager commands() {
        return commands;
    }

    public HudRenderer hud() {
        return hud;
    }

    public PathRenderer renderer() {
        return renderer;
    }

    // event entry points

    public void onClientTick() {
        if (mc.player == null || mc.level == null) {
            fluidEscape.reset();
            vitals = null;
            return;
        }
        vitals = PlayerVitals.read(mc.player);
        if (keyToggle != null && keyToggle.consumeClick()) {
            if (pathing.isActive() || pathing.isManual() || processes.isBusy()) {
                commands.dispatch("cancel");
            } else {
                notify("NovaPath idle. Type #help for commands.", ChatFormatting.AQUA);
            }
        }
        if (paused) {
            return;
        }
        pathing.attachInput();
        boolean controlling = pathing.isActive() || pathing.isManual() || processes.isBusy();
        if (controlling && !vitals.mounted()) {
            if (fluidEscape.update(vitals)) {
                flightLook.end(mc.player);
                return;
            }
        } else if (fluidEscape.active()) {
            fluidEscape.reset();
        }
        if (controlling && vitals.criticalHealth()) {
            setPaused(true);
            notify("Automation paused at critical health.", ChatFormatting.RED);
            return;
        }
        pathing.tick();
        processes.tick();
        macros.tick();
        commands.tickQueue();
        renderer.tick();
    }

    public void onMovementInput() {
        if (!paused) {
            if (!fluidEscape.apply() && !(processes.current() instanceof GotoProcess go && go.applyBoatInput())) {
                pathing.applyMovement();
            }
        }
    }

    public FlightLook flightLook() {
        return flightLook;
    }

    public PlayerVitals vitals() {
        return vitals;
    }

    public BlockPos visualBreakingTarget() {
        BlockPos obstacle = pathing.breakingTarget();
        if (obstacle != null) {
            return obstacle;
        }
        return processes.current() instanceof MineProcess mine ? mine.breakingTarget() : null;
    }

    public boolean isAutomatedMining() {
        return !paused && !fluidEscape.active() && mc.player != null && (pathing.isBreaking()
                || processes.current() instanceof MineProcess mine && mine.isBreaking()
                || processes.current() instanceof TunnelProcess tunnel && tunnel.isBreaking());
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        if (paused) {
            flightLook.end(mc.player);
        }
        fluidEscape.reset();
        if (paused) {
            if (mc.gameMode != null) {
                mc.gameMode.stopDestroyBlock();
            }
        }
        notify(paused ? "paused" : "resumed");
    }

    public void onLogout() {
        flightLook.end(mc.player);
        processes.cancel();
        queue.clear();
        macros.cancelPlayback();
        commands.resetSession();
        renderer.clearTrail();
        fluidEscape.reset();
        vitals = null;
        paused = false;
        saveSettingsQuietly();
    }

    public void onChat(String message) {
        commands.handleChat(message);
    }

    public void onRenderGui(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
        hud.render(graphics);
    }

    public void notify(String message, ChatFormatting color) {
        if (mc.gui == null) {
            return;
        }
        mc.gui.hud.getChat().addClientSystemMessage(
                Component.literal("[NovaPath] ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal(message).withStyle(color)));
    }

    public void notify(String message) {
        notify(message, ChatFormatting.GRAY);
    }

    public void saveSettings() {
        try {
            settings.save(configFile);
            notify("settings saved", ChatFormatting.GREEN);
        } catch (IOException e) {
            notify("could not save settings: " + e.getMessage(), ChatFormatting.RED);
        }
    }

    /** Writes settings without chat feedback; used by #set and on logout. */
    public void saveSettingsQuietly() {
        try {
            settings.save(configFile);
        } catch (IOException e) {
            LOG.warn("Could not save NovaPath settings", e);
        }
    }

    public void reloadSettings() {
        try {
            settings.load(configFile);
            notify("settings reloaded", ChatFormatting.GREEN);
        } catch (IOException e) {
            notify("could not reload settings: " + e.getMessage(), ChatFormatting.RED);
        }
    }
}
