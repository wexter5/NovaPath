package dev.novapath.mixin;

import dev.novapath.client.ClientRuntime;
import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Camera.class)
abstract class FlightCameraMixin {
    @Redirect(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float novaPathViewYaw(Entity entity, float partialTick) {
        var runtime = ClientRuntime.get();
        return runtime != null && entity instanceof LocalPlayer player && runtime.flightLook().controls(player)
                ? runtime.flightLook().yaw() : entity.getViewYRot(partialTick);
    }

    @Redirect(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private float novaPathViewPitch(Entity entity, float partialTick) {
        var runtime = ClientRuntime.get();
        return runtime != null && entity instanceof LocalPlayer player && runtime.flightLook().controls(player)
                ? runtime.flightLook().pitch() : entity.getViewXRot(partialTick);
    }
}
