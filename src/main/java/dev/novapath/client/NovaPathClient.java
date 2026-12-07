package dev.novapath.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.novapath.NovaPath;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client entry point: owns the single {@link ClientRuntime} and forwards the
 * handful of NeoForge events the pathfinder needs.
 */
@Mod(value = NovaPath.MOD_ID, dist = Dist.CLIENT)
public final class NovaPathClient {
    public static final KeyMapping.Category CATEGORY =
            new KeyMapping.Category(Identifier.fromNamespaceAndPath(NovaPath.MOD_ID, "main"));

    private static NovaPathClient instance;

    private ClientRuntime runtime;
    private KeyMapping keyToggle;

    public NovaPathClient(IEventBus modBus, ModContainer container) {
        instance = this;
        modBus.addListener(this::registerKeys);
        NeoForge.EVENT_BUS.addListener(this::onChat);
        NeoForge.EVENT_BUS.addListener(this::onMovementInput);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onRenderGui);
        NeoForge.EVENT_BUS.addListener(this::onExtractLevel);
        NeoForge.EVENT_BUS.addListener(this::onLoggingOut);
        NovaPath.LOG.info("NovaPath client hooks registered");
    }

    private void registerKeys(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        keyToggle = new KeyMapping(
                "key.novapath.toggle",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G,
                CATEGORY);
        event.register(keyToggle);
    }

    /** Lazily creates the runtime so it never runs before {@code Minecraft.instance} exists. */
    private ClientRuntime runtime() {
        if (runtime == null) {
            runtime = ClientRuntime.create();
            if (keyToggle != null) {
                runtime.keyToggle = keyToggle;
            }
        }
        return runtime;
    }

    private void onChat(ClientChatEvent event) {
        String message = event.getMessage();
        if (message == null || !message.startsWith("#")) {
            return;
        }
        event.setCanceled(true);
        runtime().onChat(message);
    }

    private void onMovementInput(MovementInputUpdateEvent event) {
        runtime().onMovementInput();
    }

    private void onClientTick(ClientTickEvent.Post event) {
        runtime().onClientTick();
    }

    private void onExtractLevel(ExtractLevelRenderStateEvent event) {
        if (runtime != null) {
            runtime.renderer().extract(event);
        }
    }

    private void onRenderGui(RenderGuiEvent.Post event) {
        runtime().onRenderGui(event.getGuiGraphics());
    }

    private void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (runtime != null) {
            runtime.onLogout();
        }
    }

    public static NovaPathClient instance() {
        return instance;
    }
}
