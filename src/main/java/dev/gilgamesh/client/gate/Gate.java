package dev.gilgamesh.client.gate;

import dev.gilgamesh.client.render.EffectClock;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 一扇王之财宝的门。
 *
 * <p>门只有数据，不含任何渲染状态：中心点、半径、随机种子、变体、出生时间、寿命。
 * 曲延迟由 {@link #age01(long)} 与 {@link #alpha(long)} 计算，渲染时再烘焙进顶点。
 */
public final class Gate {
    /** 门心。取物动画的门要跟着手走，所以可写（每帧 moveTo，而不是每帧新建）。 */
    public Vec3 center;
    public final float radius;
    /** 0~1，决定涟漪相位、光丝角偏移等，每扇门不同。 */
    public final float seed;
    /** 0~1，颜色/亮度变体。 */
    public final float variant;
    public final long bornMs;
    /** 寿命（可改）：常驻门离场时用 {@link #expireIn(long)} 立刻缩短，而不是干等。 */
    public long lifeMs;
    /** 常驻门（饰品背后的 150 扇），不做存活时间衰减。 */
    public final boolean persistent;
    /**
     * 门面朝向的目标点。
     *
     * <p>null 表示跟着相机（billboard）；非 null 时门面法线指向这个点 ——
     * 轻点围杀的那 32 扇门用球心（生物）作为目标，所以门是冲着猎物开的。
     */
    public Vec3 facing;
    /**
     * 「依次出现」的起始时间（毫秒）。0 表示不做错开，整批同时出现。
     *
     * <p>轻点/天之锁的 32 扇门要求同时出现，所以用 0；
     * 玩家背后那 150 扇门要求一扇接一扇，用它做 1.4 秒的错开。
     */
    public final long appearMs;
    /**
     * 前景门：跳过「离镜头太近就淡出」那条规则。
     *
     * <p>取物动画的门就开在手边（0.8 格），正常规则会把它整扇淡成透明。
     */
    public final boolean foreground;

    public Gate(Vec3 center, float radius, float seed, float variant, long bornMs, long lifeMs) {
        this(center, radius, seed, variant, bornMs, lifeMs, false, null, 0L, false);
    }

    public Gate(Vec3 center, float radius, float seed, float variant, long bornMs, long lifeMs, boolean persistent) {
        this(center, radius, seed, variant, bornMs, lifeMs, persistent, null, 0L, false);
    }

    public Gate(Vec3 center, float radius, float seed, float variant, long bornMs, long lifeMs,
                boolean persistent, Vec3 facing) {
        this(center, radius, seed, variant, bornMs, lifeMs, persistent, facing, 0L, false);
    }

    public Gate(Vec3 center, float radius, float seed, float variant, long bornMs, long lifeMs,
                boolean persistent, Vec3 facing, long appearMs) {
        this(center, radius, seed, variant, bornMs, lifeMs, persistent, facing, appearMs, false);
    }

    public Gate(Vec3 center, float radius, float seed, float variant, long bornMs, long lifeMs,
                boolean persistent, Vec3 facing, long appearMs, boolean foreground) {
        this.center = center;
        this.radius = radius;
        this.seed = seed;
        this.variant = variant;
        this.bornMs = bornMs;
        this.lifeMs = lifeMs;
        this.persistent = persistent;
        this.facing = facing;
        this.appearMs = appearMs;
        this.foreground = foreground;
    }

    /** 把门挪到新位置并重新朝向（取物动画每帧调用，让门跟着手走）。 */
    public void moveTo(Vec3 newCenter, Vec3 lookAt) {
        this.center = newCenter;
        this.facing = lookAt;
    }

    /**
     * 立刻开始收束：把剩余寿命改成 {@code ms} 毫秒。
     *
     * <p>撤销一扇常驻门时用这个，否则它要按原本的寿命（几百秒）一直挂着。
     */
    public void expireIn(long ms) {
        this.lifeMs = (EffectClock.millis() - this.bornMs) + Math.max(1L, ms);
    }

    /**
     * 0 = 刚张开，1 = 完全关闭。
     *
     * <p>固定返回 0.5：门着色器里用这个值做“张开/收合”动画，
     * 而它按生命周期的百分比算 —— 40 秒的门会被拉成 8 秒才张开完，看着像慢慢浮现。
     * 现在开合统一交给 {@link #alpha(long)}（绝对毫秒）负责，这里恒为“展开完成”。
     */
    public float age01(long now) {
        return 0.5F;
    }

    /** 淡入淡出用绝对时间（毫秒），不能用生命周期的百分比 —— 40 秒的门会淡入 4 秒。 */
    private static final long FADE_IN_MS = 140L;
    private static final long FADE_OUT_MS = 320L;

    /** 张开快、收束稍慢的透明度包络。 */
    public float alpha(long now) {
        if (persistent) return 1.0F;
        long age = now - bornMs;
        long remain = lifeMs - age;
        float opening = Mth.clamp(age / (float) FADE_IN_MS, 0.0F, 1.0F);
        float closing = Mth.clamp(remain / (float) FADE_OUT_MS, 0.0F, 1.0F);
        return Math.min(opening, closing);
    }

    public boolean expired(long now) {
        return !persistent && now - bornMs >= lifeMs;
    }
}
