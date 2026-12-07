package dev.novapath.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.novapath.NovaPath;
import dev.novapath.client.ClientRuntime;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class NovaPathFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        var category = KeyMapping.Category.register(id("main"));
        var key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.novapath.toggle",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_G, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            var runtime = ClientRuntime.get();
            if (runtime == null) {
                runtime = ClientRuntime.create();
                runtime.keyToggle = key;
            }
            runtime.onClientTick();
        });
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith("#")) {
                return true;
            }
            var runtime = ClientRuntime.get();
            if (runtime != null) {
                runtime.onChat(message);
            }
            return false;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            var runtime = ClientRuntime.get();
            if (runtime != null) {
                runtime.onLogout();
            }
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("hud"), (graphics, delta) -> {
            var runtime = ClientRuntime.get();
            if (runtime != null) {
                runtime.onRenderGui(graphics);
            }
        });
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(NovaPath.MOD_ID, path);
    }
}
