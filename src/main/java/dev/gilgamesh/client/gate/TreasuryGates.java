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
    private static final float TURN_THRESHOLD = 12.0F;
    private static final float FADE_OUT_SECONDS = 0.25F;
    private static final float HOLD_SECONDS = 1.0F;
    private static final float FADE_IN_SECONDS = 0.35F;

    private static final List<Gate> GATES = new ArrayList<>(COUNT);

    private static Phase phase = Phase.SHOWN;
    private static int phaseTicks;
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
        org.slf4j.LoggerFactory.getLogger("gilgamesh").info(
                "treasury gates {} (equipped={}, count={})", shown ? "shown" : "hidden", equipped, COUNT);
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

        switch (phase) {
            case SHOWN -> {
                alpha = 1.0F;
                if (Math.abs(Mth.wrapDegrees(player.getYRot() - poseYaw)) > TURN_THRESHOLD) {
                    phase = Phase.FADING_OUT;
                    phaseTicks = 0;
                }
            }
            case FADING_OUT -> {
                phaseTicks++;
                alpha = 1.0F - phaseTicks / (float) ticks(FADE_OUT_SECONDS);
                if (phaseTicks >= ticks(FADE_OUT_SECONDS)) {
                    alpha = 0.0F;
                    phase = Phase.HOLDING;
                    phaseTicks = 0;
                }
            }
            case HOLDING -> {
                alpha = 0.0F;
                phaseTicks++;
                if (phaseTicks >= ticks(HOLD_SECONDS)) {
                    // 以新朝向重新排布，再淡入；同时让门墙重新一扇接一扇出现
                    poseYaw = player.getYRot();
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
            GATES.add(new Gate(GateLayout.position(feet, poseYaw, i, COUNT),
                    (float) GateLayout.HALF_SIZE, (i * 0.37F) % 1.0F, 0.5F,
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
        phase = Phase.SHOWN;
        phaseTicks = 0;
        alpha = 0.0F;
        previousAlpha = 0.0F;
        wasEquipped = false;
    }
}
