package dev.gilgamesh.client.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

/** 1.20.1 的 BufferBuilder 是复用的单例，每批必须显式 begin/end。 */
public final class RenderBuffers {
    private RenderBuffers() {
    }

    public static BufferBuilder begin(VertexFormat.Mode mode, VertexFormat format) {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(mode, format);
        return buffer;
    }
}
