package dev.gilgamesh.client.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

/**
 * 全屏四边形：顶点直接给裁剪空间坐标，顶点着色器不做矩阵变换。
 *
 * <p>门层的合成和各种泛光 pass 共用，省得每处都写一遍四行 vertex()。
 */
public final class FullscreenQuad {
    private FullscreenQuad() {
    }

    public static void draw() {
        BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        vertex(buffer, -1.0F, -1.0F, 0.0F, 0.0F);
        vertex(buffer, -1.0F, 1.0F, 0.0F, 1.0F);
        vertex(buffer, 1.0F, 1.0F, 1.0F, 1.0F);
        vertex(buffer, 1.0F, -1.0F, 1.0F, 0.0F);
        BufferBuilder.RenderedBuffer mesh = buffer.end();
        if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
        else mesh.release();
    }

    private static void vertex(BufferBuilder buffer, float x, float y, float u, float v) {
        buffer.vertex(x, y, 0.0F).uv(u, v).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
    }
}
