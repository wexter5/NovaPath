package dev.novapath.api;

import dev.novapath.client.ClientRuntime;
import dev.novapath.core.Goal;
import dev.novapath.core.Path;
import dev.novapath.process.GotoProcess;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Public client API. Calls must run on the Minecraft client thread. */
public final class NovaPathApi {
    private NovaPathApi() {
    }

    public static boolean isReady() {
        return ClientRuntime.get() != null && Minecraft.getInstance().player != null
                && Minecraft.getInstance().level != null;
    }

    public static void navigate(Goal goal) {
        ClientRuntime runtime = requireWorld();
        runtime.processes().start(new GotoProcess(runtime, Objects.requireNonNull(goal)));
    }

    public static void execute(String command) {
        requireWorld().commands().dispatch(Objects.requireNonNull(command));
    }

    public static void cancel() {
        execute("#stop");
    }

    public static Optional<Path> currentPath() {
        return isReady() ? Optional.ofNullable(ClientRuntime.get().pathing().currentPath()) : Optional.empty();
    }

    public static List<String> suggest(String prefix) {
        ClientRuntime runtime = ClientRuntime.get();
        return runtime != null && prefix.startsWith("#") ? runtime.commands().suggest(prefix) : List.of();
    }

    private static ClientRuntime requireWorld() {
        if (!Minecraft.getInstance().isSameThread() || !isReady()) {
            throw new IllegalStateException("NovaPath requires an active world on the client thread");
        }
        return ClientRuntime.get();
    }
}
