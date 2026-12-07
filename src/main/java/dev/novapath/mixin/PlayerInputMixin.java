package dev.novapath.mixin;

import dev.novapath.client.ClientRuntime;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class PlayerInputMixin {
    @Inject(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
    private void novaPathApplyInput(CallbackInfo ci) {
        var runtime = ClientRuntime.get();
        if (runtime != null) {
            runtime.onMovementInput();
        }
    }
}
