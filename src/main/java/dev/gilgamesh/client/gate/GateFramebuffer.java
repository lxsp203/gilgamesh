package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;

/**
 * 门的离屏目标。
 *
 * <p>门不直接画进主画面，而是先画到这张 RGBA 图里，再由 {@link GateComposite} 统一做暗角 + gamma。
 *
 * <p>为了保留遮挡关系，每帧把主画面的深度缓冲拷过来（{@link RenderTarget#copyDepthFrom}）：
 * 门会被方块和实体正常挡住。万一驱动不支持/格式不匹配，就退化成「不遮挡」，但不会崩。
 *
 * <p>1.20.1 里 {@code RenderTarget} 是抽象类，能直接 new 的是 {@code TextureTarget}。
 */
public final class GateFramebuffer {
    private static RenderTarget target;
    private static int width;
    private static int height;
    private static boolean depthCopyDisabled;

    private GateFramebuffer() {
    }

    public static boolean ensure(Minecraft minecraft) {
        int w = minecraft.getWindow().getWidth();
        int h = minecraft.getWindow().getHeight();
        if (w <= 0 || h <= 0) return false;
        if (target == null || width != w || height != h) {
            if (target != null) target.destroyBuffers();
            target = new GateTarget(w, h, true, Minecraft.ON_OSX);
            target.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            width = w;
            height = h;
        }
        return true;
    }

    public static RenderTarget target() {
        return target;
    }

    public static void begin(Minecraft minecraft) {
        target.bindWrite(true);
        target.clear(Minecraft.ON_OSX);

        if (!depthCopyDisabled) {
            try {
                target.copyDepthFrom(minecraft.getMainRenderTarget());
            } catch (RuntimeException failure) {
                depthCopyDisabled = true;
            }
            // copyDepthFrom 内部会切换帧缓冲，这里把写入目标与视口重新定回来。
            target.bindWrite(true);
        }
    }

    public static void end() {
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
    }

    /**
     * 读**当前绑定**帧缓冲中心的一个像素（含 alpha）。
     *
     * <p>调试用：门层 pass 结束时还绑在离屏图上，读到的就是着色器真正写进去的颜色 —
     * 拿它和主画面对比，就能分清「门层本身就是黄的」还是「合成把它洗白了」。
     */
    public static int[] readCenter() {
        int[] viewport = new int[4];
        org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
        java.nio.ByteBuffer pixel = org.lwjgl.BufferUtils.createByteBuffer(4);
        org.lwjgl.opengl.GL11.glReadPixels(Math.max(0, viewport[2] / 2), Math.max(0, viewport[3] / 2),
                1, 1, org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, pixel);
        return new int[]{pixel.get(0) & 0xFF, pixel.get(1) & 0xFF, pixel.get(2) & 0xFF, pixel.get(3) & 0xFF};
    }
}
