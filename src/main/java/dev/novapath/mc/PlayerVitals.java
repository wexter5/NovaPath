package dev.novapath.mc;

import dev.novapath.core.PathSettings;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Per-tick player state used by the HUD and to configure each route search. */
public record PlayerVitals(float health, float maxHealth, float absorption, int armor,
                           double armorToughness, int food, float saturation, int air, int maxAir,
                           double speed, double verticalSpeed, double movementSpeed, float fallDistance,
                           double safeFallDistance, double fallDamageMultiplier, double waterEfficiency,
                           boolean inWater, boolean submerged, boolean inLava, boolean onFire,
                           boolean freezing, boolean onGround, boolean swimming, boolean sprinting,
                           boolean mounted, boolean gliding, boolean waterBreathing, boolean fireResistance,
                           boolean invulnerable) {
    public static PlayerVitals read(LocalPlayer player) {
        var velocity = player.getDeltaMovement();
        var food = player.getFoodData();
        return new PlayerVitals(player.getHealth(), player.getMaxHealth(), player.getAbsorptionAmount(),
                player.getArmorValue(), player.getAttributeValue(Attributes.ARMOR_TOUGHNESS),
                food.getFoodLevel(), food.getSaturationLevel(), player.getAirSupply(), player.getMaxAirSupply(),
                velocity.horizontalDistance() * 20.0, velocity.y * 20.0,
                player.getAttributeValue(Attributes.MOVEMENT_SPEED), (float) player.fallDistance,
                player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
                player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER),
                player.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY),
                player.isInWater(), player.isUnderWater(), player.isInLava(), player.isOnFire(),
                player.isFreezing(), player.onGround(), player.isSwimming(), player.isSprinting(),
                player.isPassenger(), player.isFallFlying(),
                player.hasEffect(MobEffects.WATER_BREATHING) || player.hasEffect(MobEffects.CONDUIT_POWER),
                player.hasEffect(MobEffects.FIRE_RESISTANCE), player.getAbilities().invulnerable);
    }

    public boolean canSprint() {
        return invulnerable || food > 6;
    }

    public boolean criticalHealth() {
        return !invulnerable && health + absorption <= 4.0F;
    }

    public boolean lowAir() {
        return !invulnerable && !waterBreathing && air <= Math.min(100, maxAir / 3);
    }

    public boolean protectedFromLava() {
        return invulnerable || fireResistance;
    }

    public void adapt(PathSettings options) {
        options.allowSprint &= canSprint();
        options.allowLava &= protectedFromLava();
        options.allowSubmerged &= !lowAir();
        options.waterCost += Math.max(0.25, 3.0 - 2.0 * waterEfficiency);
        double breath = Math.clamp((double) air / Math.max(1, maxAir), 0.0, 1.0);
        options.submergedCost = invulnerable || waterBreathing ? 0.25
                : options.allowSprint && breath >= 0.65 ? 0.5 + (1.0 - breath) * 3.0
                : 4.0 + (1.0 - breath) * 8.0;
        if (!invulnerable) {
            double vulnerability = Math.max(0.0, 1.0 - (health + absorption) / Math.max(1.0, maxHealth));
            options.hazardPenalty *= 1.0 + vulnerability + (20.0 - Math.min(20.0, armor)) / 20.0;
            if (options.safeFall && fallDamageMultiplier > 0) {
                options.maxFallDamage = Math.min(options.maxFallDamage, safeFallDistance
                        + Math.max(0.0, health + absorption - 12.0) / (4.0 * fallDamageMultiplier));
            }
        }
        if (criticalHealth()) {
            options.allowParkour = false;
        }
    }
}
