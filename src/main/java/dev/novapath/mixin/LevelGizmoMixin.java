package dev.novapath.mixin;

import dev.novapath.client.ClientRuntime;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
abstract class LevelGizmoMixin {
    @Inject(method = "extractGizmos", at = @At("HEAD"))
    private void novaPathDrawRoute(CallbackInfo ci) {
        var runtime = ClientRuntime.get();
        if (runtime != null) {
            runtime.renderer().extract(runtime.mc().level,
                    runtime.mc().getDeltaTracker().getGameTimeDeltaPartialTick(false));
        }
    }
}
