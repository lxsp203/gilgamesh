package dev.gilgamesh.client.gate;

import dev.gilgamesh.core.GateLayout;
import dev.gilgamesh.item.TreasuryApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 饰品背后的 150 扇门。
 *
 * <p>状态机照抄参考项目 {@code KingsGateRenderer} 的做法：
 * <ul>
 *   <li>SHOWN —— 门挂在「冻结朝向」的正后方，玩家不动它就一直在；</li>
 *   <li>转头超过 12° → FADING_OUT，0.25 s 内淡出；</li>
 *   <li>HOLDING —— 隐藏 1 s；</li>
 *   <li>FADING_IN —— 以新的朝向重新排布，0.35 s 淡入。</li>
 * </ul>
 *
 * <p>朝向只在「重新排布」那一刻采样，之后的一整段时间都冻结，所以门不会跟着鼠标抖。
 * 位置每 tick 用玩家当前坐标重算，所以走动时门跟着人走。
 */
public final class TreasuryGates {
    private enum Phase { SHOWN, FADING_OUT, HOLDING, FADING_IN }

    private static final int COUNT = GateLayout.COUNT;
    /**
     * 转向速度硬限制（度/刻）。
     *
     * <p>20 tick/s 下 6°/刻 = 120°/s。正常环顾大约 1~3°/刻，甩头能到 20~40°/刻。
     * 超过这个速度就**当帧停止渲染门墙**：命中时你才偏了几度，门墙还在正后方，
     * 所以不存在「墙被甩到侧面又被看见」的窗口。
     */
    private static final float SPEED_LIMIT = 14.0F;
    /** 缓速转身的兜底：累计偏出这么多度也收墙（速度判据抓不到的慢速大角度转身）。 */
    private static final float TURN_THRESHOLD = 40.0F;
    /**
     * 转头之后墙的淡出时长。**0 = 当帧就藏**。
     *
     * <p>门墙是世界坐标、锚在 {@link #poseYaw} 上的。原来淡出要 0.25 秒，而鼠标甩 90°
     * 只要 100~150ms —— 那 250ms 里墙还停在原位、还是全不透明，于是就出现在了你侧边
     * （也就是「视角外冒出大量门」）。压到 0 之后，跨过阈值的同一帧就不再绘制，
     * 一帧都不会露出来。
     */
    private static final float FADE_OUT_SECONDS = 0.0F;
    /** 隐藏后停多久再按新朝向重新张开。原来 1.0 秒，瞄个准墙就一直空着，这里缩短。 */
    private static final float HOLD_SECONDS = 0.35F;
    private static final float FADE_IN_SECONDS = 0.35F;

    private static final List<Gate> GATES = new ArrayList<>(COUNT);

    private static Phase phase = Phase.SHOWN;
    private static int phaseTicks;
    /** 上一刻的朝向（算角速度用）；NaN 表示还没有样本。 */
    private static float lastYaw = Float.NaN;
    /** 上一刻的角速度与偏角，只给日志用。 */
    private static float lastSpeed;
    private static float lastOffset;
    /** 排布时冻结的朝向：门面永远正对这个方向。 */
    private static float poseYaw;
    private static float alpha;
    private static float previousAlpha;
    private static boolean wasEquipped;
    private static boolean lastShown;
    /** 门墙「开始依次出现」的时刻；重建时保持不变，所以走动不会重播动画。 */
    private static long wallAppearMs;
    /** 上次重建时的脚底位置与朝向，用来避免每 tick 白重建 150 个对象。 */
    private static Vec3 lastFeet;
    private static float lastBuildYaw = Float.NaN;
    /** 调试用：不依赖饰品，强制显示门阵。 */
    private static boolean forced;

    private TreasuryGates() {
    }

    public static boolean toggleForced() {
        forced = !forced;
        return forced;
    }

    /** 当前透明度（含两 tick 之间的插值），渲染时用。 */
    public static float alpha(float partialTick) {
        return Mth.lerp(partialTick, previousAlpha, alpha);
    }

    public static float poseYaw() {
        return poseYaw;
    }

    private static int ticks(float seconds) {
        return Math.max(1, Math.round(seconds * 20.0F));
    }

    private static void logState(boolean shown, boolean equipped) {
        if (shown == lastShown) return;
        lastShown = shown;
        // 带上转速和偏角：出问题时一眼能分清「真甩头」还是「阈值没生效」
        org.slf4j.LoggerFactory.getLogger("gilgamesh").info(
                "treasury gates {} (equipped={}, count={}, speed={}°/tick, offset={}°)",
                shown ? "shown" : "hidden", equipped, COUNT,
                String.format("%.1f", lastSpeed), String.format("%.1f", lastOffset));
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            reset();
            logState(false, false);
            return;
        }

        boolean equipped = forced || TreasuryApi.equipped(player);
        if (equipped && !wasEquipped) {
            // 刚戴上：以当前朝向为新的一组门重新张开
            poseYaw = player.getYRot();
            phase = Phase.FADING_IN;
            phaseTicks = 0;
            alpha = 0.0F;
            previousAlpha = 0.0F;
            wallAppearMs = dev.gilgamesh.client.render.EffectClock.millis();
        }
        wasEquipped = equipped;

        previousAlpha = alpha;
        if (!equipped) {
            reset();
            logState(false, false);
            return;
        }

        // 每刻的转向速度（度/刻）。20 tick/s 下，6°/刻 ≈ 120°/s：正常环顾大约 1~3°/刻，
        // 甩头能到 20~40°/刻。用速度判，甩头的**第一帧**就命中，那时你才偏了几度，墙来不及露。
        float yaw = player.getYRot();
        float speed = Float.isNaN(lastYaw) ? 0.0F : Math.abs(Mth.wrapDegrees(yaw - lastYaw));
        lastYaw = yaw;
        float offset = Math.abs(Mth.wrapDegrees(yaw - poseYaw));
        lastSpeed = speed;
        lastOffset = offset;

        switch (phase) {
            case SHOWN -> {
                alpha = 1.0F;
                // 两条硬限制：转得太快（甩头）或者已经偏出太多（慢速转身兜底）
                if (speed > SPEED_LIMIT || offset > TURN_THRESHOLD) {
                    // 直接切到「不渲染」：不进 FADING_OUT，当帧生效
                    phase = Phase.HOLDING;
                    phaseTicks = 0;
                    alpha = 0.0F;
                }
            }
            case FADING_OUT -> {
                // 现在没有人会进入这个阶段（保留分支只是为了不改动状态机形状）
                phase = Phase.HOLDING;
                phaseTicks = 0;
                alpha = 0.0F;
            }
            case HOLDING -> {
                alpha = 0.0F;
                // 还在甩头就继续等，等停下来再重排，避免「停下→重排→又甩」的闪
                if (speed > SPEED_LIMIT) {
                    phaseTicks = 0;
                } else {
                    phaseTicks++;
                }
                if (phaseTicks >= ticks(HOLD_SECONDS)) {
                    // 以新朝向重新排布，再淡入；同时让门墙重新一扇接一扇出现
                    poseYaw = yaw;
                    phase = Phase.FADING_IN;
                    phaseTicks = 0;
                    wallAppearMs = dev.gilgamesh.client.render.EffectClock.millis();
                }
            }
            case FADING_IN -> {
                phaseTicks++;
                alpha = phaseTicks / (float) ticks(FADE_IN_SECONDS);
                if (phaseTicks >= ticks(FADE_IN_SECONDS)) {
                    alpha = 1.0F;
                    phase = Phase.SHOWN;
                    phaseTicks = 0;
                }
            }
        }
        alpha = Mth.clamp(alpha, 0.0F, 1.0F);

        rebuild(player);
        logState(alpha > 0.05F, true);
    }

    /** 立刻按当前朝向重排（调试用）。 */
    public static void reanchor() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            poseYaw = minecraft.player.getYRot();
            phase = Phase.SHOWN;
            phaseTicks = 0;
            alpha = 1.0F;
            previousAlpha = 1.0F;
        }
    }

    /**
     * 位置每 tick 重算：门跟随玩家移动，但朝向冻结在 {@link #poseYaw}。
     *
     * <p>只有玩家真的移动了（>0.05 格）或朝向变了才重建，否则复用上一帧的对象 ——
     * 每 tick 新建 150 个 Gate 会产生 3000 个对象/秒的垃圾。
     */
    private static void rebuild(LocalPlayer player) {
        Vec3 feet = player.position();
        if (lastFeet != null && lastBuildYaw == poseYaw
                && lastFeet.distanceToSqr(feet) < 0.0025D) {
            return;
        }
        lastFeet = feet;
        lastBuildYaw = poseYaw;

        GATES.clear();
        for (int i = 0; i < COUNT; i++) {
            // facing = null：门阵挂在玩家身后，朝向交给相机 billboard。
            // 如果让它们朝玩家，从背后的相机看过去就是每扇门都在背对我们。
            GATES.add(new Gate(GateLayout.position(feet, poseYaw, i, COUNT),
                    GateLayout.size(i), (i * 0.37F) % 1.0F, 0.5F,
                    0L, Long.MAX_VALUE, true, null, wallAppearMs));
        }
        GateRenderer.setTreasury(GATES);
    }

    private static void reset() {
        GATES.clear();
        GateRenderer.setTreasury(List.of());
        // 清空缓存，下次显示时会重新按当前位置生成
        lastFeet = null;
        lastBuildYaw = Float.NaN;
        lastYaw = Float.NaN;
        phase = Phase.SHOWN;
        phaseTicks = 0;
        alpha = 0.0F;
        previousAlpha = 0.0F;
        wasEquipped = false;
    }
}
