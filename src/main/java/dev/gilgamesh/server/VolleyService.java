package dev.gilgamesh.server;

import dev.gilgamesh.core.GateLayout;
import dev.gilgamesh.core.WeaponDamage;
import dev.gilgamesh.entity.ModEntities;
import dev.gilgamesh.entity.ThrownWeaponEntity;
import dev.gilgamesh.item.GoldenTreasuryItem;
import dev.gilgamesh.item.TreasuryApi;
import dev.gilgamesh.network.ModNetwork;
import dev.gilgamesh.network.TapGatesPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 开火逻辑。
 *
 * <p>长按：每 {@link #HOLD_INTERVAL} tick，从身后的 150 扇门里随机挑 {@link #HOLD_GATES} 扇齐射。
 * <p>轻点：在准星生物周围的上半球生成 {@link #TAP_GATES} 扇门，同时向该生物齐射。
 */
public final class VolleyService {
    /** 0 = 每一 tick 都齐射，按住就是连续不断。 */
    private static final int HOLD_INTERVAL = 1;
    /**
     * 每 tick 从门里打出的数量。
     *
     * <p>长按没有冷却，所以这个数字直接决定屏幕上有多少条拖尾：
     * 30 → 稳态约 360 条，整屏会被叠成金色；降到 10 后约 120 条，能看清单个弹道。
     */
    private static final int HOLD_GATES = 10;
    private static final int TAP_GATES = 32;
    private static final double TAP_RADIUS = 2.7D;
    /** 轻点第二段：门分布在这个半径的球壳上。 */
    private static final double SPHERE_RADIUS = 8.0D;
    private static final double AIM_RANGE = 48.0D;
    /**
     * 同一玩家同时在**飞行中**的弹体上限。
     *
     * <p>稳态数量 ≈ 每 tick 发数 × 寿命 tick。当前 30 × 12 = 360，所以上限设 420，
     * 留出余量后长按就不会再出现“打满额度→停火→等腾位”的断续感。
     */
    private static final int MAX_LIVE = 420;
    /** 统计弹体存活数时的搜索半径。 */
    private static final double LIVE_RADIUS = 96.0D;

    /** 每名玩家在场弹体数。用计数器代替每 tick 扫描 192³ 的实体盒。 */
    private static final Map<UUID, Integer> LIVE = new HashMap<>();
    /** 上次对账的 tick。 */
    private static final Map<UUID, Long> LAST_RECONCILE = new HashMap<>();

    /** 弹体被移除时回调（由 {@code ThrownWeaponEntity.remove} 触发）。 */
    public static void onProjectileRemoved(UUID ownerUuid) {
        Integer current = LIVE.get(ownerUuid);
        if (current != null && current > 0) {
            LIVE.put(ownerUuid, current - 1);
        }
    }
    private static final Random RANDOM = new Random();
    /** 每玩家的发射模式状态。 */
    private static final Map<UUID, State> STATES = new HashMap<>();
    /** 诊断用：开火日志的节流时间戳。 */
    private static long lastVolleyLog;

    private static void logVolley(String what, int count) {
        long now = System.currentTimeMillis();
        if (now - lastVolleyLog < 1000L) return;
        lastVolleyLog = now;
        dev.gilgamesh.util.Debug.log("volley: {} x{}", what, count);
    }

    private static final class State {
        boolean fireMode;
        boolean holding;
        int cooldown;
        /** 上一次提示「宝库是空的」的时间，避免长按时刷屏。 */
        long lastEmptyMessage;
    }

    private VolleyService() {
    }

    private static State state(ServerPlayer player) {
        return STATES.computeIfAbsent(player.getUUID(), ignored -> new State());
    }

    public static boolean isFireMode(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        return state != null && state.fireMode;
    }

    public static void toggleFireMode(ServerPlayer player) {
        State state = state(player);
        state.fireMode = !state.fireMode;
        if (!state.fireMode) state.holding = false;
        player.displayClientMessage(Component.translatable(
                state.fireMode ? "message.gilgamesh.fire_on" : "message.gilgamesh.fire_off"), true);
    }

    public static void handle(ServerPlayer player, byte action, int targetId) {
        State state = state(player);
        if (!state.fireMode) return;
        if (!TreasuryApi.equipped(player)) return;

        List<ItemStack> weapons = GoldenTreasuryItem.weapons(TreasuryApi.find(player));
        if (weapons.isEmpty()) {
            long now = System.currentTimeMillis();
            if (now - state.lastEmptyMessage > 2000L) {
                state.lastEmptyMessage = now;
                player.displayClientMessage(Component.translatable("message.gilgamesh.empty"), true);
            }
            return;
        }

        switch (action) {
            case 0 -> state.holding = true;
            case 1 -> state.holding = false;
            case 2 -> {
                // 轻点：沿准星打出一把武器；它命中生物后会就地开门围杀
                fireMarker(player, weapons, true);
            }
            default -> {
            }
        }
    }

    /** 每服务器 tick 调一次。 */
    public static void tick(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state == null || !state.fireMode || !state.holding) return;
        if (!TreasuryApi.equipped(player)) {
            state.holding = false;
            return;
        }
        if (--state.cooldown > 0) return;
        state.cooldown = HOLD_INTERVAL;

        List<ItemStack> weapons = GoldenTreasuryItem.weapons(TreasuryApi.find(player));
        if (weapons.isEmpty()) return;
        fireHold(player, weapons);
    }

    // ------------------------------------------------------------------ 长按

    private static void fireHold(ServerPlayer player, List<ItemStack> weapons) {
        ServerLevel level = player.serverLevel();
        // 长按也完全按准星射线，不再吸附实体
        Vec3 aim = aimAlongLook(player, AIM_RANGE);
        float yaw = player.getYRot();

        int budget = remainingBudget(level, player);
        if (budget <= 0) return;
        int volley = Math.min(HOLD_GATES, budget);

        // 出膛点必须和客户端画出来的那 150 扇门**完全一致**：
        // 两边共用 GateLayout.scatter()，改布局会同时改掉两边的位置。
        Set<Integer> chosen = new HashSet<>();
        while (chosen.size() < volley) {
            chosen.add(RANDOM.nextInt(GateLayout.COUNT));
        }

        for (int index : chosen) {
            Vec3 origin = GateLayout.position(player.position(), yaw, index, GateLayout.COUNT);
            spawn(level, player, weapons, origin, aim);
        }
        logVolley("hold", volley);
    }

    /** 球面**上半球**均匀随机的单位向量：门只会出现在生物头顶那半个球壳上。 */
    private static Vec3 randomOnSphere() {
        double z = RANDOM.nextDouble();               // 0..1 → 只取上半球
        double phi = RANDOM.nextDouble() * Math.PI * 2.0D;
        double r = Math.sqrt(Math.max(0.0D, 1.0D - z * z));
        return new Vec3(Math.cos(phi) * r, z, Math.sin(phi) * r);
    }

    /**
     * 这名玩家还能再放出多少飞行中的弹体。
     *
     * <p>用计数器（spawn +1 / 移除 -1），不再每 tick 扫描 192³ 的实体盒；
     * 每 20 tick 做一次真实对账，防止计数器漂移。
     */
    private static int remainingBudget(ServerLevel level, ServerPlayer player) {
        UUID id = player.getUUID();
        long now = level.getGameTime();
        Long last = LAST_RECONCILE.get(id);
        if (last == null || now - last >= 20L) {
            LAST_RECONCILE.put(id, now);
            AABB area = player.getBoundingBox().inflate(LIVE_RADIUS);
            List<ThrownWeaponEntity> live = level.getEntitiesOfClass(ThrownWeaponEntity.class, area,
                    entity -> id.equals(entity.getOwnerUuid()) && !entity.isStuck());
            LIVE.put(id, live.size());
        }
        return MAX_LIVE - LIVE.getOrDefault(id, 0);
    }

    // ------------------------------------------------------------------ 轻点

    /** 当前宝库的总伤害（所有武器攻击力之和 ÷ 5），每一发都用这个固定值。 */
    private static float volleyDamage(ServerPlayer player) {
        return dev.gilgamesh.core.WeaponDamage.simulate(
                GoldenTreasuryItem.totalAttackDamage(TreasuryApi.find(player)));
    }

    /**
     * 轻点：打出一把武器。
     *
     * <p>方向**完全按准星射线**（{@code eye + look * range}），不做任何实体吸附，
     * 所以武器一定沿着你看的方向笔直飞出去。命中生物时由武器自己回调开门。
     */
    private static void fireMarker(ServerPlayer player, List<ItemStack> weapons, boolean opensVault) {
        ServerLevel level = player.serverLevel();
        // 直接从准星前方出膛：不经过身后的门，避免起点偏移导致弹道乱
        Vec3 look = player.getLookAngle();
        Vec3 origin = player.getEyePosition().add(look.scale(1.2D));
        Vec3 aim = aimAlongLook(player, AIM_RANGE);
        ItemStack weapon = weapons.get(RANDOM.nextInt(weapons.size()));

        ThrownWeaponEntity marker = new ThrownWeaponEntity(level, player, weapon, origin, aim.subtract(origin),
                volleyDamage(player), false, opensVault);
        marker.setAim(aim);
        level.addFreshEntity(marker);
        logVolley("tap", 1);
    }

    /**
     * 轻点第二段：在目标上半球开 {@link #TAP_GATES} 扇门，一起向它射。
     *
     * <p>由命中的那发武器回调触发（见 {@code ThrownWeaponEntity#damageAlong}）。
     */
    public static void openVaultAround(ServerPlayer player, LivingEntity target) {
        List<ItemStack> weapons = GoldenTreasuryItem.weapons(TreasuryApi.find(player));
        if (weapons.isEmpty()) return;

        ServerLevel level = player.serverLevel();
        Vec3 center = target.getBoundingBox().getCenter();
        int budget = remainingBudget(level, player);
        if (budget <= 0) return;
        int count = Math.min(TAP_GATES, budget);
        List<Vec3> origins = new ArrayList<>(count);

        // 以生物为球心、半径 8 格的球面：门随机撒在球壳上，不再围成一个水平圈。
        for (int i = 0; i < count; i++) {
            Vec3 dir = randomOnSphere();
            Vec3 origin = center.add(dir.scale(SPHERE_RADIUS));
            origins.add(origin);
            spawn(level, player, weapons, origin, center);
        }

        // 让附近客户端真的把这 32 扇门画出来
        logVolley("vault", count);
        TapGatesPacket packet = new TapGatesPacket(origins, center, 60);        for (ServerPlayer nearby : level.players()) {
            if (nearby.distanceToSqr(center) < 96.0D * 96.0D) {
                ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> nearby), packet);
            }
        }
    }

    // ------------------------------------------------------------------ 生成

    private static void spawn(ServerLevel level, ServerPlayer player, List<ItemStack> weapons,
                              Vec3 origin, Vec3 aim) {
        ItemStack weapon = weapons.get(RANDOM.nextInt(weapons.size()));

        Vec3 direction = aim.subtract(origin);
        if (direction.lengthSqr() < 1.0E-4D) direction = player.getLookAngle();

        // 伤害按宝库总量算：所有武器攻击力之和 ÷ 5，每一发都一样
        ThrownWeaponEntity projectile = new ThrownWeaponEntity(level, player, weapon, origin, direction,
                volleyDamage(player), false);
        // 追踪点：长按/围杀统一收敛到这里，让从不同门出来的剑都能打到同一个位置
        projectile.setAim(aim);
        level.addFreshEntity(projectile);
        LIVE.merge(player.getUUID(), 1, Integer::sum);
    }

    /** 原版暴击条件：下落中、不在地面/梯子/水里、没有失明。 */
    private static boolean isCritical(ServerPlayer player) {
        return player.fallDistance > 0.0F
                && !player.onGround()
                && !player.onClimbable()
                && !player.isInWaterRainOrBubble()
                && !player.hasEffect(MobEffects.BLINDNESS);
    }

    /**
     * 准星射线上的一点。
     *
     * <p>刻意**不做**实体拾取：一旦吸附到生物中心，弹道就会偏离准星。
     * 现在所有弹道都以这条射线为基准，只看你瞄哪儿。
     */
    private static Vec3 aimAlongLook(ServerPlayer player, double range) {
        return player.getEyePosition().add(player.getLookAngle().scale(range));
    }
}
