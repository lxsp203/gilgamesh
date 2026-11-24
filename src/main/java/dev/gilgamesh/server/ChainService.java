package dev.gilgamesh.server;

import dev.gilgamesh.network.ChainPacket;
import dev.gilgamesh.network.TapGatesPacket;
import dev.gilgamesh.network.ModNetwork;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 天之锁：把目标钉在原地。
 *
 * <p>设定上它是「束缚神明的锁」，对目标的神性越强效果越好，这里用生物类型标签近似：
 * 末影龙、凋灵、监守者这类 boss 视为高神性，束缚时间翻倍。
 *
 * <p>束缚的实现分两种：
 * <ul>
 *   <li>普通生物 —— 直接 {@code setNoAi(true)} 并每 tick 清零速度，连转身都做不了；</li>
 *   <li>玩家 —— 不能关 AI，改用极重的缓慢 + 挖掘疲劳 + 跳跃抑制。</li>
 * </ul>
 */
public final class ChainService {
    /** 锁链最大射程。 */
    private static final double RANGE = 32.0D;
    /** 束缚时长（tick）：40 秒，所有目标统一，不做神性判定。 */
    private static final int BIND_TICKS = 800;

    /**
     * 一条束缚记录。
     *
     * <p>存维度 + 位置是因为：玩家走远导致区块卸载时 {@code level.getEntity()} 会返回 null，
     * 那时候既不能当作“实体已消失”（否则 noAi 永远改不回去，怪就永久卡住），
     * 也不能每 tick 去遍历所有维度找它。有了位置就能先判断区块是否加载。
     */
    private record Bind(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                        Vec3 pos, long until) {
    }

    /** 目标 UUID → 束缚记录。 */
    private static final Map<UUID, Bind> BOUND = new HashMap<>();
    /** 目标 UUID → 束缚前的 noAi 状态，用来恢复。 */
    private static final Map<UUID, Boolean> PREVIOUS_NO_AI = new HashMap<>();
    /** 下一次播放锁链氛围音的 tick。 */
    private static final Map<UUID, Long> NEXT_RATTLE = new HashMap<>();

    /** 每次释放开几扇门、射出几条锁链。 */
    private static final int GATES = 16;
    /** 门所在球面的半径。 */
    private static final double GATE_RADIUS = 8.0D;

    private ChainService() {
    }

    /** 玩家按下天之锁：沿准星找目标并束缚。 */
    public static boolean cast(ServerPlayer player) {
        // 前提：天之锁必须在王之财宝里
        net.minecraft.world.item.ItemStack treasury = dev.gilgamesh.item.TreasuryApi.find(player);
        if (!dev.gilgamesh.item.GoldenTreasuryItem.hasEnkidu(treasury)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("message.gilgamesh.need_enkidu"), true);
            return false;
        }

        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(RANGE));

        AABB search = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, player, eye, end, search,
                entity -> entity instanceof LivingEntity && entity != player && entity.isAlive());
        if (hit == null || !(hit.getEntity() instanceof LivingEntity target)) {
            dev.gilgamesh.util.Debug.log("chain: no target within {} blocks", (int) RANGE);
            return false;
        }

        // 已经被锁住的生物不能再锁一次：既不叠加时长，也不刷新
        if (BOUND.containsKey(target.getUUID())) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("message.gilgamesh.already_bound"), true);
            dev.gilgamesh.util.Debug.log(
                    "chain: {} is already bound, ignored", target.getName().getString());
            return false;
        }

        int ticks = BIND_TICKS;
        bind(level, target, ticks);
        dev.gilgamesh.util.Debug.log(
                "chain: bound {} for {} ticks", target.getName().getString(), ticks);

        // 视觉：以目标为球心开 16 扇门，每扇门射出一条锁链
        Vec3 centre = target.getBoundingBox().getCenter();
        // 门的球面半径随体型放大：末影龙那种大体型，半径 8 会直接开在它身体里
        double half = target.getBoundingBox().getSize() * 0.5D;
        double gateRadius = Math.max(GATE_RADIUS, half * 2.2D + 1.5D);
        // 锁链要明显穿过身体、从另一侧透出来，而不是停在体表
        double pass = Math.max(4.0D, half * 1.2D);

        java.util.List<Vec3> gatePositions = new java.util.ArrayList<>(GATES);
        for (int i = 0; i < GATES; i++) {
            Vec3 dir = randomUpperHemisphere();
            Vec3 from = centre.add(dir.scale(gateRadius));
            gatePositions.add(from);

            // 终点落在球心另一侧，所以链身从门→穿过目标→从背面透出去
            Vec3 to = centre.subtract(dir.scale(pass));
            ChainPacket packet = new ChainPacket(from, to, centre, ticks);
            for (ServerPlayer nearby : level.players()) {
                if (nearby.distanceToSqr(centre) < 96.0D * 96.0D) {
                    ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> nearby), packet);
                }
            }
        }

        // 门要活到束缚结束，不能 3 秒就消失
        TapGatesPacket gates = new TapGatesPacket(gatePositions, centre, ticks);
        for (ServerPlayer nearby : level.players()) {
            if (nearby.distanceToSqr(centre) < 96.0D * 96.0D) {
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> nearby), gates);
            }
        }

        dev.gilgamesh.util.Debug.log(
                "chain: {} gates opened around {}", gatePositions.size(), target.getName().getString());

        level.playSound(null, target.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS,
                1.0F, 0.7F);
        return true;
    }

    /** 上半球均匀随机的单位向量：门只出现在目标头顶那半个球壳上。 */
    private static Vec3 randomUpperHemisphere() {
        double z = 0.15D + 0.85D * Math.random();       // 0.15~1，避开正侧面
        double phi = Math.random() * Math.PI * 2.0D;
        double r = Math.sqrt(Math.max(0.0D, 1.0D - z * z));
        return new Vec3(Math.cos(phi) * r, z, Math.sin(phi) * r);
    }

    private static void bind(ServerLevel level, LivingEntity target, int ticks) {
        long now = level.getGameTime();
        BOUND.put(target.getUUID(), new Bind(level.dimension(), target.position(), now + ticks));

        if (target instanceof Mob mob && !PREVIOUS_NO_AI.containsKey(target.getUUID())) {
            PREVIOUS_NO_AI.put(target.getUUID(), mob.isNoAi());
            mob.setNoAi(true);
        }
        if (target instanceof Player) {
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, 6, false, false));
            target.addEffect(new MobEffectInstance(MobEffects.JUMP, ticks, 128, false, false));
            target.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, ticks, 4, false, false));
        }
        target.setDeltaMovement(Vec3.ZERO);
        target.hurtMarked = true;
    }

    /** 每服务器 tick：维持束缚、到期恢复。 */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (BOUND.isEmpty()) return;
        long now = server.overworld().getGameTime();

        Iterator<Map.Entry<UUID, Bind>> iterator = BOUND.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Bind> entry = iterator.next();
            UUID id = entry.getKey();
            Bind bind = entry.getValue();

            ServerLevel level = server.getLevel(bind.dimension());
            if (level == null) {
                release(null, id);
                iterator.remove();
                continue;
            }

            // 区块没加载：实体既没死也没消失，保持记录、什么都不做，
            // 等玩家回来再继续计时/恢复。绝不在这里删记录，否则 noAi 永久卡死。
            if (!level.isLoaded(net.minecraft.core.BlockPos.containing(bind.pos()))) {
                continue;
            }

            var entity = level.getEntity(id);
            if (entity != null && entity.isRemoved()) {
                // 确认被移除（死亡/清除），不需要恢复
                release(null, id);
                iterator.remove();
                continue;
            }

            LivingEntity target = entity instanceof LivingEntity living ? living : null;
            if (target == null) {
                for (ServerLevel other : server.getAllLevels()) {
                    var found = other.getEntity(id);
                    if (found instanceof LivingEntity living) {
                        target = living;
                        break;
                    }
                }
            }

            if (target == null || !target.isAlive() || now >= bind.until()) {
                release(target, id);
                iterator.remove();
                continue;
            }

            // 钉住：每 tick 清零速度，避免被推挤或滑行
            target.setDeltaMovement(Vec3.ZERO);
            target.hurtMarked = true;

            // 氛围音：每 3 秒响一次锁链摩擦
            long next = NEXT_RATTLE.getOrDefault(id, 0L);
            if (now >= next) {
                NEXT_RATTLE.put(id, now + 60L);
                level.playSound(null, target.blockPosition(), SoundEvents.CHAIN_HIT,
                        SoundSource.PLAYERS, 0.5F, 1.4F);
            }

            // 金色尘埃：每 4 tick 在目标周围冒几颗，强化“被宝具锁住”的观感
            if (now % 4L == 0L) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                        target.getX(), target.getY() + target.getBbHeight() * 0.55D, target.getZ(),
                        2, 0.35D, 0.45D, 0.35D, 0.01D);
            }
        }
    }

    private static void release(LivingEntity target, UUID id) {
        NEXT_RATTLE.remove(id);
        Boolean previous = PREVIOUS_NO_AI.remove(id);
        if (previous != null && target instanceof Mob mob) {
            mob.setNoAi(previous);
        }
    }

    public static boolean isBound(LivingEntity entity) {
        return BOUND.containsKey(entity.getUUID());
    }
}
