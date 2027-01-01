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

public class AfkFarmClient implements ClientModInitializer {
    public static final String MOD_ID = "afkfarm";

    private static final int BOW_FULL_CHARGE_TICKS = 20;
    private static final int BOW_REFIRE_DELAY_TICKS = 2;
    private static final double AIM_RANGE = 32.0;

    // Vanilla full-charge bow arrow speed & gravity per tick
    private static final double ARROW_VELOCITY = 3.0;
    private static final double ARROW_GRAVITY = 0.05;

    private enum AimMode {
        OFF("§cNgắm: TẮT"),
        ZOMBIE("§aNgắm: CHỈ ZOMBIE"),
        ALL_HOSTILE("§eNgắm: TẤT CẢ QUÁI THÙ ĐỊCH");

        final String fullLabel;

        AimMode(String fullLabel) {
            this.fullLabel = fullLabel;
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
    private static int noTargetMsgCooldown = 0;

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

        while (toggleAttackKey.consumeClick()) {
            autoAttackEnabled = !autoAttackEnabled;
            player.sendOverlayMessage(Component.literal(autoAttackEnabled
                    ? "§a[AFK Farm] Tự động chém: BẬT"
                    : "§c[AFK Farm] Tự động chém: TẮT"));
        }

        while (toggleBowKey.consumeClick()) {
            autoBowEnabled = !autoBowEnabled;
            if (!autoBowEnabled) {
                releaseBowKey(client);
            }
            bowDelayTicks = 0;
            noTargetMsgCooldown = 0;
            player.sendOverlayMessage(Component.literal(autoBowEnabled
                    ? "§a[AFK Farm] Tự động bắn cung: BẬT"
                    : "§c[AFK Farm] Tự động bắn cung: TẮT"));
        }

        while (cycleAimKey.consumeClick()) {
            aimMode = aimMode.next();
            noTargetMsgCooldown = 0;
            player.sendOverlayMessage(Component.literal("[AFK Farm] " + aimMode.fullLabel));
        }

        if (noTargetMsgCooldown > 0) {
            noTargetMsgCooldown--;
        }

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

    private void tickAutoAttack(Minecraft client, LocalPlayer player) {
        if (player.getAttackStrengthScale(0.0F) < 1.0F) {
            return;
        }
        if (!(client.hitResult instanceof EntityHitResult entityHit)) {
            return;
        }

        Entity target = entityHit.getEntity();
        if (!target.isAlive() || target.isRemoved() || target instanceof Player) {
            return;
        }

        client.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND);
    }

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
                if (noTargetMsgCooldown == 0) {
                    String name = (aimMode == AimMode.ZOMBIE) ? "Zombie" : "quái thù địch";
                    player.sendOverlayMessage(Component.literal("§7[AFK Farm] Chưa thấy " + name + " trong 32 block"));
                    noTargetMsgCooldown = 100;
                }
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

    /**
     * Uu tien muc tieu nhin thay truc tiep (line of sight).
     * Neu khong co (vd: mob dung sau slab/trapdoor/kinh/co trong farm),
     * tu dong lay muc tieu gan nhat trong ban kinh 32 block thay vi dung im.
     */
    private LivingEntity findBestTarget(Minecraft client, LocalPlayer player) {
        AABB searchBox = player.getBoundingBox().inflate(AIM_RANGE);
        List<LivingEntity> candidates = client.level.getEntitiesOfClass(
                LivingEntity.class,
                searchBox,
                entity -> isValidTarget(player, entity)
        );

        if (candidates.isEmpty()) {
            return null;
        }

        return candidates.stream()
                .filter(player::hasLineOfSight)
                .min(Comparator.comparingDouble(player::distanceToSqr))
                .orElseGet(() -> candidates.stream()
                        .min(Comparator.comparingDouble(player::distanceToSqr))
                        .orElse(null));
    }

    private boolean isValidTarget(LocalPlayer player, LivingEntity entity) {
        if (entity == player || !entity.isAlive() || entity.isRemoved()) {
            return false;
        }
        if (entity instanceof Player) {
            return false;
        }
        if (player.distanceToSqr(entity) > AIM_RANGE * AIM_RANGE) {
            return false;
        }
        return switch (aimMode) {
            case ZOMBIE -> entity instanceof Zombie;
            case ALL_HOSTILE -> entity instanceof Enemy;
            case OFF -> false;
        };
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
