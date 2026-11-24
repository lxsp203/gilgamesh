package dev.gilgamesh.client.key;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

public final class ModKeys {
    public static final KeyMapping FIRE = new KeyMapping(
            "key.gilgamesh.fire", GLFW.GLFW_KEY_F, "key.categories.gameplay");
    public static final KeyMapping CHAIN = new KeyMapping(
            "key.gilgamesh.chain", GLFW.GLFW_KEY_X, "key.categories.gameplay");
    public static final KeyMapping TREASURY = new KeyMapping(
            // G 被 Curios 的「打开饰品栏」占着，这里改用 V，避免两个界面互相顶掉。
            "key.gilgamesh.treasury", GLFW.GLFW_KEY_V, "key.categories.gameplay");

    private ModKeys() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(FIRE);
        event.register(TREASURY);
        event.register(CHAIN);
    }
}
