package dev.novapath.mixin;

import dev.novapath.client.ClientRuntime;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MouseHandler.class)
abstract class FlightMouseMixin {
    @Redirect(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void novaPathTurnCamera(LocalPlayer player, double horizontal, double vertical) {
        var runtime = ClientRuntime.get();
        if (runtime != null && runtime.flightLook().controls(player)) {
            runtime.flightLook().turn(horizontal, vertical);
        } else {
            player.turn(horizontal, vertical);
        }
    }
}
