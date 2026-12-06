package dev.novapath.mixin;

import dev.novapath.client.ClientRuntime;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.ThreadLocalRandom;

@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
    @Unique private LocalPlayer novapath$animatedPlayer;
    @Unique private long novapath$lastFrame;
    @Unique private double novapath$motionTime;
    @Unique private double novapath$phase;
    @Unique private float novapath$bodyYaw;
    @Unique private float novapath$headPitch;

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"))
    private void novaPathPose(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        ClientRuntime runtime = ClientRuntime.get();
        if (runtime == null || runtime.isPaused() || !(avatar instanceof LocalPlayer player)
                || player.isPassenger() || player.isSleeping() || player.isFallFlying() || !player.isAlive()) {
            novapath$animatedPlayer = null;
            return;
        }

        float targetYaw = runtime.pathing().visualYaw(player);
        float targetPitch = state.xRot;
        var block = runtime.visualBreakingTarget();
        if (block != null) {
            Vec3 offset = Vec3.atCenterOf(block).subtract(player.getEyePosition());
            double horizontal = Math.hypot(offset.x, offset.z);
            targetYaw = horizontal < 0.001 ? state.bodyRot
                    : (float) (Math.toDegrees(Math.atan2(offset.z, offset.x)) - 90.0);
            targetPitch = (float) -Math.toDegrees(Math.atan2(offset.y, horizontal));
        }
        boolean navigating = Float.isFinite(targetYaw);
        if (!navigating && novapath$animatedPlayer != player) {
            return;
        }
        long now = System.nanoTime();
        if (novapath$animatedPlayer != player || now - novapath$lastFrame > 500_000_000L) {
            novapath$animatedPlayer = player;
            novapath$bodyYaw = state.bodyRot;
            novapath$headPitch = state.xRot;
            novapath$motionTime = 0.0;
            novapath$phase = ThreadLocalRandom.current().nextDouble(2.0 * Math.PI);
            novapath$lastFrame = now;
        }
        double elapsed = Math.min(0.05, (now - novapath$lastFrame) * 1.0e-9);
        novapath$lastFrame = now;
        novapath$motionTime += elapsed;

        if (!navigating) {
            targetYaw = state.bodyRot;
        }
        float error = Mth.wrapDegrees(targetYaw - novapath$bodyYaw);
        float blend = (float) -Math.expm1(-12.0 * elapsed);
        novapath$bodyYaw = Mth.wrapDegrees(novapath$bodyYaw + error * blend);
        novapath$headPitch = Mth.lerp(blend, novapath$headPitch, targetPitch);
        if (!navigating && Math.abs(error) < 0.5F && Math.abs(targetPitch - novapath$headPitch) < 0.5F) {
            novapath$animatedPlayer = null;
            return;
        }
        float sway = navigating ? (float) (0.65 * Math.sin(2.4 * novapath$motionTime + novapath$phase)
                + 0.25 * Math.sin(4.1 * novapath$motionTime)) : 0.0F;
        float vanillaHeadYaw = state.bodyRot + state.yRot;
        state.bodyRot = novapath$bodyYaw + sway;
        state.xRot = novapath$headPitch;
        state.yRot = navigating ? 0.0F : Mth.clamp(Mth.wrapDegrees(vanillaHeadYaw - state.bodyRot), -75.0F, 75.0F);
    }
}
