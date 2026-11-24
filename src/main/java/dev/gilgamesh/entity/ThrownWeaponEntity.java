package dev.gilgamesh.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.gilgamesh.core.WeaponDamage;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 从门里射出去的武器。
 *
 * <p>行为：直线飞行 → 穿过生物（每个目标只结算一次伤害） → 命中地面后插住 → 3 秒消失。
 * 拖尾是纯客户端的：每 tick 记录位置，渲染时连成 ribbon。
 */
public class ThrownWeaponEntity extends Entity {
    private static final EntityDataAccessor<ItemStack> DATA_ITEM =
            SynchedEntityData.defineId(ThrownWeaponEntity.class, EntityDataSerializers.ITEM_STACK);
    /**
     * 飞行方向，显式同步给客户端。
     *
     * <p>自定义实体的 {@code getDeltaMovement()} 默认不会同步，客户端读到的常常是 0，
     * 渲染时就无法把剑尖对准飞行方向。所以这里用三个 float 把方向同步过去。
     */
    private static final EntityDataAccessor<Float> DATA_DIR_X =
            SynchedEntityData.defineId(ThrownWeaponEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_DIR_Y =
            SynchedEntityData.defineId(ThrownWeaponEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_DIR_Z =
            SynchedEntityData.defineId(ThrownWeaponEntity.class, EntityDataSerializers.FLOAT);

    /** 插地后停留的时间。 */
    private static final int STICK_TICKS = 60;
    /** 单 tick 最大位移，避免穿透检测漏判。 */
    private static final double MAX_STEP = 1.2D;
    /** 最大飞行距离：超过就消失。速度 4 格/tick，所以寿命约 24 tick。 */
    private static final double MAX_TRAVEL = 96.0D;
    /** 飞行速度（格/tick）。 */
    public static final double SPEED = 4.0D;
    /** 刚出膛时的速度：从门里被“推”出来的那一段。 */
    private static final double LAUNCH_SPEED = 0.55D;
    /** 每 tick 的速度增长系数：0.55 → 4.0 大约需要 6 tick，看起来是从门里射出来的。 */
    private static final double ACCELERATION = 1.45D;
    /**
     * 每 tick 把速度方向朝目标点偏转的比例。
     *
     * <p>从 150 扇门里射出来的剑起点各不相同，如果完全直线飞，只有正对目标的那几把能命中。
     * 给一点追踪（12%/tick）就能让它们在飞行中收拢到准星那一点，既保持“飞出去”的观感，
     * 又能让大部分命中。
     */
    private static final double HOMING = 0.12D;

    private UUID ownerUuid;
    /** 武器本身的面板攻击力（含主手修饰符），命中时再叠加针对性附魔并按 ÷5 结算。 */
    private float baseDamage;
    /** 出手瞬间玩家是否满足原版暴击条件。 */
    private boolean critical;
    /** 命中生物后是否就地开宝库（轻点的第一段：先把这发打出去，命中后再围杀）。 */
    private boolean opensVault;
    private int stuckTicks = -1;
    private final Set<Integer> hitTargets = new HashSet<>();
    /** 已经飞过的总距离。 */
    private double traveled;
    /** 当前速度：出膛时慢，随后加速到 {@link #SPEED}。 */
    private double speed = LAUNCH_SPEED;
    /** 追踪目标点。 */
    private Vec3 aim = Vec3.ZERO;

    public ThrownWeaponEntity(EntityType<? extends ThrownWeaponEntity> type, Level level) {
        super(type, level);
        this.noCulling = true;
    }

    public ThrownWeaponEntity(Level level, LivingEntity owner, ItemStack weapon, Vec3 from, Vec3 direction,
                             float baseDamage, boolean critical) {
        this(level, owner, weapon, from, direction, baseDamage, critical, false);
    }

    public ThrownWeaponEntity(Level level, LivingEntity owner, ItemStack weapon, Vec3 from, Vec3 direction,
                             float baseDamage, boolean critical, boolean opensVault) {
        this(ModEntities.THROWN_WEAPON.get(), level);
        this.ownerUuid = owner.getUUID();
        setItem(weapon);
        setPos(from.x, from.y, from.z);
        Vec3 dir = direction.normalize();
        setDeltaMovement(dir.scale(SPEED));
        syncDirection(dir);
        this.baseDamage = baseDamage;
        this.critical = critical;
        this.opensVault = opensVault;
        // 追踪点：沿发射方向推出去，等于“这把剑想去的那个点”
        this.aim = from.add(dir.scale(48.0D));
    }

    /** 指定追踪点（围杀时指向目标身体中心）。 */
    public void setAim(Vec3 point) {
        this.aim = point;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(DATA_ITEM, ItemStack.EMPTY);
        entityData.define(DATA_DIR_X, 0.0F);
        entityData.define(DATA_DIR_Y, 0.0F);
        entityData.define(DATA_DIR_Z, 0.0F);
    }

    /** 飞行方向（客户端也能拿到）。 */
    public Vec3 flightDirection() {
        return new Vec3(entityData.get(DATA_DIR_X), entityData.get(DATA_DIR_Y), entityData.get(DATA_DIR_Z));
    }

    private void syncDirection(Vec3 dir) {
        entityData.set(DATA_DIR_X, (float) dir.x);
        entityData.set(DATA_DIR_Y, (float) dir.y);
        entityData.set(DATA_DIR_Z, (float) dir.z);
    }

    public void setItem(ItemStack stack) {
        entityData.set(DATA_ITEM, stack.copy());
    }

    public ItemStack getItem() {
        return entityData.get(DATA_ITEM);
    }

    public float getBaseDamage() {
        return baseDamage;
    }

    /** 主人 UUID，用于统计同一玩家在场的弹体数量。 */
    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public boolean isCritical() {
        return critical;
    }

    public boolean isStuck() {
        return stuckTicks >= 0;
    }

    public int getStuckTicks() {
        return stuckTicks;
    }

    @Override
    public void tick() {
        super.tick();

        if (isStuck()) {
            if (++stuckTicks > STICK_TICKS) {
                discard();
            }
            return;
        }

        // 出膛加速：几 tick 内从 LAUNCH_SPEED 加到 SPEED
        speed = Math.min(SPEED, speed * ACCELERATION + 0.10D);

        // 轻微追踪：把速度方向每 tick 朝目标点偏一点，速度大小用上面算的
        steer();

        Vec3 motion = getDeltaMovement();
        Vec3 start = position();
        Vec3 end = start.add(motion);
        double length = motion.length();

        if (length > MAX_STEP) {
            // 拆成多段，逐段检测
            int steps = (int) Math.ceil(length / MAX_STEP);
            Vec3 step = motion.scale(1.0D / steps);
            Vec3 cursor = start;
            for (int i = 0; i < steps; i++) {
                Vec3 next = cursor.add(step);
                if (step(cursor, next)) return;
                cursor = next;
            }
            return;
        }

        step(start, end);
    }

    /**
     * 朝目标点做有限转向。
     *
     * <p>只在**最后 10 格**才开始掰方向：中段完全是直线，不会被看出拐弯；
     * 临近目标时才收拢，把“从不同门出发、方向各异”的弹道并到同一个点上。
     */
    private void steer() {
        Vec3 motion = getDeltaMovement();
        if (speed < 1.0E-4D) return;

        Vec3 toAim = aim.subtract(position());
        double distance = toAim.length();

        // 已经飞过目标点（速度方向与目标方向相反）：不再回追，
        // 否则剑会在生物附近来回绕圈，看起来像贴在它身上。
        if (motion.lengthSqr() > 1.0E-8D && motion.dot(toAim) < 0.0D) {
            Vec3 dir = motion.normalize();
            setDeltaMovement(dir.scale(speed));
            syncDirection(dir);
            return;
        }

        // 中段完全不转向，只在最后 10 格收拢
        if (distance < 1.0E-4D || distance > 10.0D) {
            if (motion.lengthSqr() > 1.0E-8D) {
                Vec3 dir = motion.normalize();
                setDeltaMovement(dir.scale(speed));
                syncDirection(dir);
            }
            return;
        }

        Vec3 current = motion.lengthSqr() > 1.0E-8D ? motion.normalize() : toAim.normalize();
        Vec3 wanted = toAim.scale(1.0D / distance);
        double strength = HOMING * (1.0D - distance / 10.0D) + 0.02D;
        Vec3 blended = current.scale(1.0D - strength).add(wanted.scale(strength));
        if (blended.lengthSqr() < 1.0E-6D) return;
        Vec3 dir = blended.normalize();
        setDeltaMovement(dir.scale(speed));
        syncDirection(dir);
    }

    /** 返回 true 表示已经插进地面，本 tick 结束。 */
    private boolean step(Vec3 from, Vec3 to) {
        if (!level().isClientSide) {
            // 只结算伤害，不因为命中生物而停下：宝具会穿过去继续飞
            damageAlong(from, to);
        }

        setPos(to.x, to.y, to.z);
        Vec3 motion = getDeltaMovement();

        if (!level().isClientSide) {
            traveled += from.distanceTo(to);
            if (traveled > MAX_TRAVEL) {
                // 到了极限距离就消失，不停在半空中
                discard();
                return true;
            }
            // 只有碰到方块才停下来插住
            if (!level().noCollision(this, getBoundingBox().move(motion))) {
                stick();
                return true;
            }
        }
        if (tickCount > 200) discard();
        return false;
    }

    private void damageAlong(Vec3 from, Vec3 to) {
        List<Entity> candidates = level().getEntities(this, new AABB(from, to).inflate(1.0D));
        for (Entity entity : candidates) {
            if (!(entity instanceof LivingEntity target)) continue;
            if (target instanceof Player player && player.isCreative()) continue;
            if (!target.isAlive() || target.isSpectator()) continue;
            if (ownerUuid != null && ownerUuid.equals(target.getUUID())) continue;
            if (distanceToSegment(target.getBoundingBox().getCenter(), from, to) > 0.85D) continue;
            if (!hitTargets.add(target.getId())) continue;

            // 伤害在发射时就已经定好了：宝库里所有武器攻击力之和 ÷ 5。
            // 所以不管这一发是从哪件武器里射出来的，每一发打出的数字都相同。
            float damage = baseDamage;

            DamageSource source = level().damageSources().thrown(this, owner());
            target.hurt(source, damage);
            target.invulnerableTime = 0;

            // 让这把武器“像在主手挥了一下”那样跑一遍钩子，纯粹是为了模组武器的特效，
            // 不再额外加伤害数值。
            if (owner() instanceof Player player) {
                ItemStack weaponStack = getItem();
                weaponStack.getItem().onLeftClickEntity(weaponStack, player, target);
                EnchantmentHelper.doPostHurtEffects(target, player);
                EnchantmentHelper.doPostDamageEffects(player, target);
            }

            if (opensVault && !level().isClientSide) {
                // 轻点第一段命中：在这个生物周围开门，再向它齐射
                opensVault = false;
                if (owner() instanceof net.minecraft.server.level.ServerPlayer player) {
                    dev.gilgamesh.server.VolleyService.openVaultAround(player, target);
                }
            }
        }
    }

    private static double distanceToSegment(Vec3 point, Vec3 from, Vec3 to) {
        Vec3 ab = to.subtract(from);
        double denominator = ab.lengthSqr();
        if (denominator < 1.0E-6D) return point.distanceTo(from);
        double t = Math.max(0.0D, Math.min(1.0D, point.subtract(from).dot(ab) / denominator));
        return point.distanceTo(from.add(ab.scale(t)));
    }

    private Entity owner() {
        return ownerUuid == null ? null : level().getPlayerByUUID(ownerUuid);
    }

    private void stick() {
        stuckTicks = 0;
        setDeltaMovement(Vec3.ZERO);
        noPhysics = true;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.put("Item", getItem().save(new CompoundTag()));
        tag.putFloat("BaseDamage", baseDamage);
        tag.putBoolean("Critical", critical);
        tag.putBoolean("OpensVault", opensVault);
        tag.putDouble("AimX", aim.x);
        tag.putDouble("AimY", aim.y);
        tag.putDouble("AimZ", aim.z);
        tag.putInt("Stuck", stuckTicks);
        if (ownerUuid != null) tag.putUUID("Owner", ownerUuid);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setItem(ItemStack.of(tag.getCompound("Item")));
        baseDamage = tag.getFloat("BaseDamage");
        critical = tag.getBoolean("Critical");
        opensVault = tag.getBoolean("OpensVault");
        aim = new Vec3(tag.getDouble("AimX"), tag.getDouble("AimY"), tag.getDouble("AimZ"));
        stuckTicks = tag.getInt("Stuck");
        if (tag.hasUUID("Owner")) ownerUuid = tag.getUUID("Owner");
    }

    @Override
    public void remove(RemovalReason reason) {
        // 通知服务端计数器：这个弹体腾出了额度
        if (!level().isClientSide && ownerUuid != null) {
            dev.gilgamesh.server.VolleyService.onProjectileRemoved(ownerUuid);
        }
        super.remove(reason);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 96.0D * 96.0D;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }
}
