package dev.novapath.mixin;

import dev.novapath.client.ClientRuntime;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftAttackMixin {
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void novaPathKeepBreakProgress(boolean down, CallbackInfo ci) {
        ClientRuntime runtime = ClientRuntime.get();
        if (!down && runtime != null && runtime.isAutomatedMining()) {
            ci.cancel();
        }
    }
}
