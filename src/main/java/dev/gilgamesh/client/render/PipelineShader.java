package dev.gilgamesh.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL33;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 私有着色器实例。
 *
 * <p>思路来自 Jujutsu-Cats 的 EffectShader：Minecraft 只在 apply() 里按缓存设置采样器，
 * 一旦别的渲染器用裸 GL 动过纹理单元，后续 pass 就会采样到错误的贴图。
 * 这里把每个 sampler 的真实 uniform 位置记下来，apply() 时自己重新绑定一遍。
 */
public final class PipelineShader extends ShaderInstance {
    private final Map<String, Binding> bindings = new LinkedHashMap<>();

    private static final class Binding {
        final int location;
        Object image;

        Binding(int location, Object image) {
            this.location = location;
            this.image = image;
        }
    }

    public PipelineShader(ResourceProvider provider, ResourceLocation name, VertexFormat format) throws IOException {
        super(provider, name, format);
    }

    @Override
    public void setSampler(String name, Object image) {
        super.setSampler(name, image);
        Binding binding = bindings.get(name);
        if (binding == null) bindings.put(name, new Binding(GL20.glGetUniformLocation(getId(), name), image));
        else binding.image = image;
    }

    @Override
    public void apply() {
        // uniform 上传也需要真实的 program，而不只是 ShaderInstance 记录的 id。
        GL20.glUseProgram(getId());
        super.apply();
        GL20.glUseProgram(getId());

        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int unit = 0;
        boolean samplers = GL.getCapabilities().glBindSampler != 0;
        for (Binding binding : bindings.values()) {
            if (binding.location < 0) continue;
            Object image = binding.image;
            int texture = image instanceof RenderTarget target ? target.getColorTextureId()
                    : image instanceof AbstractTexture target ? target.getId()
                    : image instanceof Integer id ? id
                    : 0;
            GL20.glUniform1i(binding.location, unit);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0 + unit);
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            RenderSystem.bindTexture(texture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            if (samplers) GL33.glBindSampler(unit, 0);
            unit++;
        }
        RenderSystem.activeTexture(active);
        GL13.glActiveTexture(active);
    }
}
