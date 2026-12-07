package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.mc.FlightTerrain;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/** Manages takeoff, obstacle avoidance, limited rocket use and landing in loaded terrain. */
public final class ElytraProcess extends Process {
    private static final int ROCKET_RESERVE = 2;
    private static final int DURABILITY_RESERVE = 10;
    private static final int[] TURN_OPTIONS = {0, 25, -25, 50, -50, 80, -80, 120, -120};
    private final int targetX;
    private final int targetZ;
    private int takeoffTicks;
    private int flightTicks;
    private int glideEndTicks;
    private int rocketsUsed;
    private int boostCooldown;
    private int landingScanDelay;
    private int obstructedTicks;
    private int lastTurn;
    private boolean landing;
    private boolean localLanding;
    private boolean flew;
    private BlockPos touchdown;
    private float yaw;
    private float pitch;

    public ElytraProcess(ClientRuntime rt, int targetX, int targetZ) {
        super(rt);
        this.targetX = targetX;
        this.targetZ = targetZ;
    }

    @Override
    public String name() {
        return landing ? "elytra landing" : flew ? "elytra cruise" : "elytra takeoff";
    }

    public static String plan(LocalPlayer player, int x, int z) {
        double distance = Math.hypot(x + 0.5 - player.getX(), z + 0.5 - player.getZ());
        BlockPos landing = FlightTerrain.landingNear(player, x, z, false);
        boolean loaded = player.level().hasChunkAt(new BlockPos(x, player.getBlockY(), z));
        return String.format(Locale.ROOT, "%.0f blocks | plain rockets %d | elytra durability %d | %s",
                distance, rockets(player), durability(player),
                landing != null ? "landing near " + landing.toShortString()
                        : loaded ? "no clear landing area found" : "destination terrain not loaded");
    }

    @Override
    public void onStart() {
        LocalPlayer player = mc().player;
        if (player == null || !settings().allowElytra) {
            finish();
            return;
        }
        if (!LivingEntity.canGlideUsing(player.getItemBySlot(EquipmentSlot.CHEST), EquipmentSlot.CHEST)) {
            notify("equip a usable elytra in the chest slot");
            finish();
            return;
        }
        if (!player.isFallFlying() && (durability(player) <= DURABILITY_RESERVE || rockets(player) <= ROCKET_RESERVE)) {
            notify("takeoff requires more than " + ROCKET_RESERVE + " plain rockets and "
                    + DURABILITY_RESERVE + " durability");
            finish();
            return;
        }
        yaw = player.getYRot();
        pitch = player.getXRot();
        pathing().manualStart(yaw);
    }

    public void landHere() {
        if (!flew) {
            notify("takeoff cancelled");
            onStop();
            finish();
            return;
        }
        requestLanding(true, "looking for a landing site nearby");
    }

    @Override
    public void tick() {
        LocalPlayer player = mc().player;
        if (player == null || mc().level == null || player.isPassenger() || player.isInLiquid()) {
            finish();
            return;
        }
        if (!player.isFallFlying()) {
            if (flew) {
                if (player.onGround()) {
                    double miss = Math.hypot(targetX + 0.5 - player.getX(), targetZ + 0.5 - player.getZ());
                    notify(String.format(Locale.ROOT, "landed at %s | %.1f s | rockets used %d%s",
                            player.blockPosition().toShortString(), flightTicks / 20.0, rocketsUsed,
                            localLanding ? "" : String.format(Locale.ROOT, " | %.1f blocks from target", miss)));
                } else if (++glideEndTicks < 6) {
                    return;
                } else {
                    notify("glide ended before touchdown");
                }
                finish();
            } else {
                takeOff(player);
            }
            return;
        }
        flew = true;
        glideEndTicks = 0;
        flightTicks++;
        if (boostCooldown > 0) {
            boostCooldown--;
        }
        double remaining = Math.hypot(targetX + 0.5 - player.getX(), targetZ + 0.5 - player.getZ());
        if (!landing && (durability(player) <= DURABILITY_RESERVE || rockets(player) <= ROCKET_RESERVE)) {
            requestLanding(true, "reserve reached, looking for a landing site");
        } else if (!landing && remaining <= 44 && flightTicks > 12
                && remaining < 9 + Math.max(0, player.getY() - FlightTerrain.terrainHeight(
                        player.level(), targetX, targetZ, player.getBlockY())) * 2.8) {
            requestLanding(false, "approaching the destination");
        }
        if (landing && landingScanDelay-- <= 0) {
            if (touchdown == null || player.getY() < touchdown.getY() - 0.5) {
                int x = localLanding ? player.getBlockX() : targetX;
                int z = localLanding ? player.getBlockZ() : targetZ;
                touchdown = FlightTerrain.landingNear(player, x, z, localLanding);
            }
            landingScanDelay = 12;
        }

        double x = touchdown == null ? targetX + 0.5 : touchdown.getX() + 0.5;
        double z = touchdown == null ? targetZ + 0.5 : touchdown.getZ() + 0.5;
        Vec3 velocity = player.getDeltaMovement();
        double speed = velocity.horizontalDistance();
        float course = yawTo(player, x, z);
        float wantedPitch;
        if (touchdown != null) {
            double distance = Math.hypot(x - player.getX(), z - player.getZ());
            double height = player.getY() - touchdown.getY();
            if (height > 6 && distance < height * 1.65) {
                course += 70.0F;
            }
            wantedPitch = height < 3.2 ? (speed > 0.65 ? -14.0F : 9.0F)
                    : Mth.clamp((float) Math.toDegrees(Math.atan2(height - 0.8, Math.max(8, distance))), 6, 32);
        } else if (landing && localLanding) {
            // Search nearby while maintaining a gentle descent.
            course = yaw + 2.0F;
            wantedPitch = 9.0F;
        } else {
            var level = player.level();
            int current = player.getBlockY();
            int ground = FlightTerrain.terrainHeight(level, player.getX(), player.getZ(), current - 12);
            double clearance = current - ground;
            if (!level.dimensionType().hasCeiling() || clearance > 3) {
                Vec3 ahead = Vec3.directionFromRotation(0, course).scale(24);
                int aheadGround = FlightTerrain.terrainHeight(level, player.getX() + ahead.x, player.getZ() + ahead.z, ground);
                double desiredHeight = Math.max(ground, aheadGround) + 18.0;
                wantedPitch = (float) Mth.clamp((player.getY() - desiredHeight) * 1.75, -28, 12);
            } else {
                wantedPitch = -4.0F;
            }
        }

        if (!steer(player, course, wantedPitch, velocity, touchdown != null)) {
            if (++obstructedTicks >= 12) {
                notify("no clear flight corridor nearby; control returned");
                finish();
            }
            return;
        }
        obstructedTicks = 0;
        if (!landing && boostCooldown == 0 && rockets(player) > ROCKET_RESERVE
                && (speed < 0.66 || pitch < -12.0F && speed < 1.0)
                && FlightTerrain.clear(player, Vec3.directionFromRotation(pitch, yaw).scale(20))) {
            boost(player);
        }
    }

    private void takeOff(LocalPlayer player) {
        if (++takeoffTicks > 45) {
            notify("could not take off; try starting while already gliding");
            finish();
            return;
        }
        yaw = yawTo(player, targetX + 0.5, targetZ + 0.5);
        pitch = -16;
        rt.flightLook().begin(player);
        player.setYRot(yaw);
        player.setXRot(pitch);
        if (player.onGround()) {
            if (!FlightTerrain.clear(player, new Vec3(0, 1.15, 0))) {
                notify("not enough headroom to take off");
                finish();
                return;
            }
            pathing().manualMove(yaw, false, true, false, false);
        } else {
            pathing().manualMove(yaw, false, false, false, false);
            if (player.tryToStartFallFlying()) {
                player.connection.send(new ServerboundPlayerCommandPacket(player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            }
        }
    }

    private boolean steer(LocalPlayer player, float course, float wantedPitch, Vec3 velocity, boolean finalApproach) {
        double lookAhead = Math.min(finalApproach ? 10 : 24, 5 + velocity.length() * 13);
        for (int turn : TURN_OPTIONS) {
            int side = turn == 0 ? 0 : (lastTurn < 0 ? -turn : turn);
            float desiredYaw = course + side;
            Vec3 preview = Vec3.directionFromRotation(wantedPitch, desiredYaw).scale(lookAhead);
            if (side != 0 && !FlightTerrain.clear(player, preview)) {
                continue;
            }
            float nextYaw = yaw + Mth.clamp(Mth.wrapDegrees(desiredYaw - yaw), -14, 14);
            float nextPitch = Mth.approach(pitch, wantedPitch, 4.0F);
            Vec3 direction = Vec3.directionFromRotation(nextPitch, nextYaw);
            Vec3 forecast = direction.scale(0.78);
            if (velocity.lengthSqr() > 0.01) {
                forecast = forecast.add(velocity.normalize().scale(0.22));
            }
            if (FlightTerrain.clear(player, forecast.scale(lookAhead))) {
                applyRotation(player, nextYaw, nextPitch);
                lastTurn = side;
                return true;
            }
        }

        // Try climbing over the obstacle only if the immediate space is clear.
        float up = Mth.approach(pitch, -30.0F, 7.0F);
        if (FlightTerrain.clear(player, Vec3.directionFromRotation(up, yaw).scale(6))) {
            applyRotation(player, yaw, up);
            return true;
        }
        if (finalApproach && touchdown != null && player.getY() - touchdown.getY() < 3.5) {
            float flare = Mth.approach(pitch, -12.0F, 6.0F);
            applyRotation(player, yaw, flare);
            return true;
        }
        return false;
    }

    private void applyRotation(LocalPlayer player, float heading, float tilt) {
        yaw = Mth.wrapDegrees(heading);
        pitch = tilt;
        rt.flightLook().begin(player);
        player.setYRot(yaw);
        player.setXRot(pitch);
        pathing().manualMove(yaw, false, false, false, false);
    }

    private void requestLanding(boolean local, String reason) {
        landing = true;
        localLanding = local;
        touchdown = null;
        landingScanDelay = 0;
        notify(reason);
    }

    private void boost(LocalPlayer player) {
        if (mc().gameMode == null || mc().gui.screen() != null || player.containerMenu != player.inventoryMenu) {
            return;
        }
        var inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();
        int slot = -1;
        if (!isPlainRocket(player.getOffhandItem())) {
            for (int i = 0; i < 36; i++) {
                if (isPlainRocket(inventory.getItem(i))) {
                    slot = i;
                    break;
                }
            }
            if (slot < 0) {
                return;
            }
        }
        boolean swap = slot >= 9;
        if (swap) {
            mc().gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, selected, ContainerInput.SWAP, player);
        } else if (slot >= 0) {
            inventory.setSelectedSlot(slot);
        }
        try {
            ItemStack rocket = slot < 0 ? player.getOffhandItem() : player.getMainHandItem();
            var firework = rocket.get(DataComponents.FIREWORKS);
            if (isPlainRocket(rocket) && firework != null
                    && mc().gameMode.useItem(player, slot < 0 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).consumesAction()) {
                boostCooldown = 20 + firework.flightDuration() * 10;
                rocketsUsed++;
            }
        } finally {
            if (swap) {
                mc().gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, selected, ContainerInput.SWAP, player);
            } else if (slot >= 0) {
                inventory.setSelectedSlot(selected);
            }
        }
    }

    private static boolean isPlainRocket(ItemStack stack) {
        var firework = stack.get(DataComponents.FIREWORKS);
        return stack.is(Items.FIREWORK_ROCKET) && firework != null && firework.explosions().isEmpty();
    }

    private static int rockets(LocalPlayer player) {
        int count = isPlainRocket(player.getOffhandItem()) ? player.getOffhandItem().getCount() : 0;
        for (int i = 0; i < 36; i++) {
            var stack = player.getInventory().getItem(i);
            if (isPlainRocket(stack)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static int durability(LocalPlayer player) {
        var elytra = player.getItemBySlot(EquipmentSlot.CHEST);
        return elytra.isEmpty() ? 0 : elytra.isDamageableItem() ? elytra.getMaxDamage() - elytra.getDamageValue() : Integer.MAX_VALUE;
    }

    private static float yawTo(LocalPlayer p, double x, double z) {
        return (float) Math.toDegrees(Math.atan2(p.getX() - x, z - p.getZ()));
    }

    @Override
    public void onStop() {
        rt.flightLook().end(mc().player);
        pathing().manualStop();
    }
}
