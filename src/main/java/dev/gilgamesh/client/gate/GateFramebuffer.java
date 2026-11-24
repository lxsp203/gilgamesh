package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;

/**
 * 门的离屏目标。
 *
 * <p>门不直接画进主画面，而是先画到这张 RGBA16F 图里（保住 >1 的高光），
 * 再由 {@link GateComposite} 做泛光 + 色调映射 + 暗角 + gamma。
 *
 * <p>为了保留遮挡关系，每帧把主画面的深度缓冲拷过来（{@link RenderTarget#copyDepthFrom}）：
 * 门会被方块和实体正常挡住。万一驱动不支持/格式不匹配，就退化成「不遮挡」，但不会崩。
 */
public final class GateFramebuffer {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("gilgamesh");
    private static RenderTarget target;
    private static int width;
    private static int height;
    private static boolean depthCopyDisabled;
    private static long lastBindWarn;

    private GateFramebuffer() {
    }

    public static boolean ensure(Minecraft minecraft) {
        int w = minecraft.getWindow().getWidth();
        int h = minecraft.getWindow().getHeight();
        if (w <= 0 || h <= 0) return false;
        if (target == null || width != w || height != h) {
            if (target != null) target.destroyBuffers();
            target = new HdrTarget(w, h, true);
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
        bind(target);

        // 清屏必须清在离屏图上；万一只绑上了主画面，这一步就会把世界刷黑。
        // 用裸 GL 回读确认一次，绑错了立刻在日志里报出来（每 5 秒最多一条）。
        int bound = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        if (bound != target.frameBufferId && System.currentTimeMillis() - lastBindWarn > 5000L) {
            lastBindWarn = System.currentTimeMillis();
            LOGGER.warn("gate fbo bind mismatch: want={} got={}", target.frameBufferId, bound);
        }

        target.clear(Minecraft.ON_OSX);

        if (!depthCopyDisabled) {
            try {
                target.copyDepthFrom(minecraft.getMainRenderTarget());
            } catch (RuntimeException failure) {
                depthCopyDisabled = true;
            }
            // copyDepthFrom 内部会切换帧缓冲，这里把写入目标与视口重新定回来。
            bind(target);
        }
    }

    /**
     * 强制绑定帧缓冲。
     *
     * <p>只调 {@code bindWrite} 不够：{@code GlStateManager} 会缓存当前绑定，
     * 而离屏目标是在别处用裸 GL 创建的，两边的缓存一旦不同步，绑定就会被"跳过"，
     * 紧接着的 clear 就落到主画面上 —— 表现正好是"门一出现整个屏幕就黑"。
     */
    private static void bind(RenderTarget renderTarget) {
        renderTarget.bindWrite(true);
        org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, renderTarget.frameBufferId);
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(
                org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, renderTarget.frameBufferId);
    }

    public static void end() {
        bind(Minecraft.getInstance().getMainRenderTarget());
    }

    /**
     * 读**当前绑定**帧缓冲中心的一个像素（含 alpha）。
     *
     * <p>调试用：门层 pass 结束时还绑在离屏图上，读到的就是着色器真正写进去的颜色。
     * 半浮点目标读回时按 0..1 截断，只用来判断「这里有没有门」和大概色相。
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
