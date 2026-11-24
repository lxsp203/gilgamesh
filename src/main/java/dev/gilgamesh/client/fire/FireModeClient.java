package dev.gilgamesh.client.fire;

import dev.gilgamesh.client.ClientEvents;
import dev.gilgamesh.network.ModNetwork;
import dev.gilgamesh.network.VolleyPacket;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;

/**
 * 客户端开火输入。
 *
 * <p>F 切模式；模式内右键：
 * 按住超过 {@link #TAP_MILLIS} 毫秒算长按，开始连续齐射，松手停止；
 * 不到阈值就算轻点，松手时朝准星生物打出半球齐射。
 */
public final class FireModeClient {
    private static final long TAP_MILLIS = 250L;

    private static boolean active;
    private static boolean pressed;
    private static boolean holding;
    private static long pressTime;

    private FireModeClient() {
    }

    public static boolean isActive() {
        return active;
    }

    public static void toggle() {
        active = !active;
        if (!active) {
            if (holding) ModNetwork.CHANNEL.sendToServer(new VolleyPacket(VolleyPacket.STOP_HOLD, -1));
            pressed = false;
            holding = false;
        }
    }

    public static void press() {
        if (!active) return;
        pressed = true;
        holding = false;
        pressTime = Util.getMillis();
    }

    public static void release() {
        if (!active || !pressed) return;
        pressed = false;

        if (holding) {
            holding = false;
            ModNetwork.CHANNEL.sendToServer(new VolleyPacket(VolleyPacket.STOP_HOLD, -1));
            return;
        }

        if (Util.getMillis() - pressTime < TAP_MILLIS) {
            // 不在客户端判断有没有瞄到怪：原版准星选中距离只有 4.5 格，远一点就选不中，
            // 目标由服务端沿视线自己做长距离判定（见 VolleyService.resolveTarget）。
            Minecraft minecraft = Minecraft.getInstance();
            int target = minecraft.crosshairPickEntity == null ? -1 : minecraft.crosshairPickEntity.getId();
            ModNetwork.CHANNEL.sendToServer(new VolleyPacket(VolleyPacket.TAP, target));
        }
    }

    /** 每客户端 tick：按住超过阈值就转成长按。 */
    public static void tick() {
        if (!active || !pressed || holding) {
            if (holding) fireFeedback();
            return;
        }
        if (Util.getMillis() - pressTime >= TAP_MILLIS) {
            holding = true;
            ModNetwork.CHANNEL.sendToServer(new VolleyPacket(VolleyPacket.START_HOLD, -1));
        }
    }

    /**
     * 连射时的视觉反馈（纯客户端，不发包）。
     *
     * <p>每隔两 tick 随机挑一扇门闪一下 —— 让 150 扇门的齐射
     * 有「从不同门里持续喷出武器」的感觉，而不是只在服务端算伤害。
     */
    private static void fireFeedback() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;

        if (minecraft.level.random.nextInt(2) == 0) {
            int index = minecraft.level.random.nextInt(dev.gilgamesh.core.GateLayout.COUNT);
            net.minecraft.world.phys.Vec3 pos = dev.gilgamesh.core.GateLayout.position(
                    minecraft.player.position(), minecraft.player.getYRot(), index,
                    dev.gilgamesh.core.GateLayout.COUNT);
            // 闪光做大一些，否则放在 150 扇门里完全看不出来
            dev.gilgamesh.client.render.ChainClient.flash(pos, 2.2F, 260L);
        }
    }
}
