package com.afkfarm;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side AFK Farm Helper v1.1.0 for Minecraft Fabric 26.2 (Java 25, Mojang mappings).
 *
 * - Auto-Attack (default key: K): attacks the entity under crosshair when attack cooldown is 100%.
 * - Auto-Bow    (default key: L): draws a held bow until full charge (20 ticks) and releases automatically.
 * - Auto-Aim    (default key: O): cycles OFF -> ZOMBIE ONLY -> ALL HOSTILE MOBS with arrow drop compensation.
 */
public class AfkFarmClient implements ClientModInitializer {
    public static final String MOD_ID = "afkfarm";

    private static final int BOW_FULL_CHARGE_TICKS = 20;
    private static final int BOW_REFIRE_DELAY_TICKS = 2;
    private static final double AIM_RANGE = 32.0;

    // Vanilla full-charge bow arrow speed & gravity per tick
    private static final double ARROW_VELOCITY = 3.0;
    private static final double ARROW_GRAVITY = 0.05;

    private enum AimMode {
        OFF("msg.afkfarm.aim_off"),
        ZOMBIE("msg.afkfarm.aim_zombie"),
        ALL_HOSTILE("msg.afkfarm.aim_hostile");

        final String translationKey;

        AimMode(String translationKey) {
            this.translationKey = translationKey;
        }

        AimMode next() {
            AimMode[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    private static boolean autoAttackEnabled = false;
    private static boolean autoBowEnabled = false;
    private static AimMode aimMode = AimMode.ZOMBIE;
    private static boolean bowKeyHeldByMod = false;
    private static int bowDelayTicks = 0;

    private static KeyMapping toggleAttackKey;
    private static KeyMapping toggleBowKey;
    private static KeyMapping cycleAimKey;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(MOD_ID, "main")
        );

        toggleAttackKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.afkfarm.toggle_attack",
                InputConstants.KEY_K,
                category
        ));

        toggleBowKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.afkfarm.toggle_bow",
                InputConstants.KEY_L,
                category
        ));

        cycleAimKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.afkfarm.cycle_aim",
                InputConstants.KEY_O,
                category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(this::onEndClientTick);
    }

    private void onEndClientTick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null || client.gameMode == null) {
            releaseBowKey(client);
            return;
        }

        // Toggle hotkeys (consumed only when no GUI screen is open)
        while (toggleAttackKey.consumeClick()) {
            autoAttackEnabled = !autoAttackEnabled;
            player.sendOverlayMessage(Component.translatable(
                    autoAttackEnabled ? "msg.afkfarm.attack_on" : "msg.afkfarm.attack_off"
            ));
        }

        while (toggleBowKey.consumeClick()) {
            autoBowEnabled = !autoBowEnabled;
            if (!autoBowEnabled) {
                releaseBowKey(client);
            }
            bowDelayTicks = 0;
            player.sendOverlayMessage(Component.translatable(
                    autoBowEnabled ? "msg.afkfarm.bow_on" : "msg.afkfarm.bow_off"
            ));
        }

        while (cycleAimKey.consumeClick()) {
            aimMode = aimMode.next();
            player.sendOverlayMessage(Component.translatable(aimMode.translationKey));
        }

        // Pause automation safely whenever a GUI/menu screen is open
        if (client.gui.screen() != null) {
            releaseBowKey(client);
            return;
        }

        if (autoAttackEnabled) {
            tickAutoAttack(client, player);
        }

        if (autoBowEnabled) {
            tickAutoBow(client, player);
        } else if (bowKeyHeldByMod) {
            releaseBowKey(client);
        }
    }

    /**
     * Attacks the targeted entity only when sword/weapon cooldown reaches 100%.
     * Skips other players to avoid accidental friendly fire while AFK.
     */
    private void tickAutoAttack(Minecraft client, LocalPlayer player) {
        if (player.getAttackStrengthScale(0.0F) < 1.0F) {
            return;
        }
        if (!(client.hitResult instanceof EntityHitResult entityHit)) {
            return;
        }

        Entity target = entityHit.getEntity();
        if (!target.isAlive() || !target.isAttackable() || target instanceof Player) {
            return;
        }

        client.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND);
    }

    /**
     * Draws a bow in main hand (or off hand). When Auto-Aim is enabled, scans for the closest
     * visible Zombie (or any hostile mob), aims with gravity drop compensation, and only shoots
     * when a valid target exists so arrows are not wasted.
     */
    private void tickAutoBow(Minecraft client, LocalPlayer player) {
        ItemStack bowStack = findHeldBow(player);
        if (bowStack.isEmpty()) {
            releaseBowKey(client);
            return;
        }

        boolean hasArrows = player.getAbilities().instabuild || !player.getProjectile(bowStack).isEmpty();
        if (!hasArrows) {
            releaseBowKey(client);
            return;
        }

        LivingEntity target = null;
        if (aimMode != AimMode.OFF) {
            target = findBestTarget(client, player);
            if (target == null) {
                releaseBowKey(client);
                return;
            }
            aimAtEntity(player, target);
        }

        if (bowDelayTicks > 0) {
            bowDelayTicks--;
            return;
        }

        if (player.isUsingItem()) {
            if (player.getUseItem().getItem() instanceof BowItem
                    && player.getTicksUsingItem() >= BOW_FULL_CHARGE_TICKS) {
                if (target != null) {
                    aimAtEntity(player, target);
                }
                client.gameMode.releaseUsingItem(player);
                releaseBowKey(client);
                bowDelayTicks = BOW_REFIRE_DELAY_TICKS;
            }
        } else {
            client.options.keyUse.setDown(true);
            bowKeyHeldByMod = true;
        }
    }

    private LivingEntity findBestTarget(Minecraft client, LocalPlayer player) {
        AABB searchBox = player.getBoundingBox().inflate(AIM_RANGE);
        List<LivingEntity> candidates = client.level.getEntitiesOfClass(
                LivingEntity.class,
                searchBox,
                entity -> isValidTarget(player, entity)
        );

        return candidates.stream()
                .min(Comparator.comparingDouble(player::distanceToSqr))
                .orElse(null);
    }

    private boolean isValidTarget(LocalPlayer player, LivingEntity entity) {
        if (entity == player || !entity.isAlive() || !entity.isAttackable()) {
            return false;
        }
        if (entity instanceof Player) {
            return false;
        }
        if (player.distanceToSqr(entity) > AIM_RANGE * AIM_RANGE) {
            return false;
        }
        boolean matchesType = switch (aimMode) {
            case ZOMBIE -> entity instanceof Zombie;
            case ALL_HOSTILE -> entity instanceof Enemy;
            case OFF -> false;
        };
        return matchesType && player.hasLineOfSight(entity);
    }

    private void aimAtEntity(LocalPlayer player, LivingEntity target) {
        Vec3 eyePos = player.getEyePosition();
        double targetX = target.getX();
        double targetY = target.getY() + target.getBbHeight() * 0.65;
        double targetZ = target.getZ();

        double dx = targetX - eyePos.x;
        double dy = targetY - eyePos.y;
        double dz = targetZ - eyePos.z;
        double horizontalDist = Math.sqrt(dx * dx + dz * dz);

        if (horizontalDist < 0.001) {
            return;
        }

        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);

        // Ballistic pitch with arrow gravity compensation
        double v2 = ARROW_VELOCITY * ARROW_VELOCITY;
        double v4 = v2 * v2;
        double discriminant = v4 - ARROW_GRAVITY * (ARROW_GRAVITY * horizontalDist * horizontalDist + 2.0 * dy * v2);

        float pitch;
        if (discriminant >= 0.0) {
            double theta = Math.atan((v2 - Math.sqrt(discriminant)) / (ARROW_GRAVITY * horizontalDist));
            pitch = (float) -Math.toDegrees(theta);
        } else {
            pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontalDist));
        }

        player.setYRot(yaw);
        player.setXRot(Mth.clamp(pitch, -90.0F, 90.0F));
    }

    private ItemStack findHeldBow(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof BowItem) {
            return main;
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof BowItem) {
            return off;
        }
        return ItemStack.EMPTY;
    }

    private void releaseBowKey(Minecraft client) {
        if (bowKeyHeldByMod) {
            client.options.keyUse.setDown(false);
            bowKeyHeldByMod = false;
        }
    }
}
