package dev.gilgamesh.client.render;

import net.minecraft.Util;

/** 单调递增的特效时钟，不跟随游戏内时间、也不受暂停影响。 */
public final class EffectClock {
    private static final long ORIGIN = Util.getMillis();

    private EffectClock() {
    }

    public static long millis() {
        return Util.getMillis() - ORIGIN;
    }

    public static float seconds() {
        return (Util.getMillis() - ORIGIN) / 1000.0F;
    }
}
