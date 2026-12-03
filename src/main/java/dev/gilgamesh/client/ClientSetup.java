package dev.gilgamesh.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.gilgamesh.GilgameshVfx;
import dev.gilgamesh.client.entity.ThrownWeaponRenderer;
import dev.gilgamesh.client.gate.GateBloom;
import dev.gilgamesh.client.gate.GateRenderer;
import dev.gilgamesh.client.gui.TreasuryScreen;
import dev.gilgamesh.client.key.ModKeys;
import dev.gilgamesh.client.render.PipelineShader;
import dev.gilgamesh.entity.ModEntities;
import dev.gilgamesh.menu.ModMenus;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * 客户端注册：着色器、实体渲染、菜单界面、按键。
 *
 * <p>资源重载会重新触发着色器注册，所以先把旧引用置空，避免用到已关闭的实例。
 */
@Mod.EventBusSubscriber(modid = GilgameshVfx.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientSetup {
    private static final Logger LOGGER = LoggerFactory.getLogger(GilgameshVfx.ID);

    private ClientSetup() {
    }

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) {
        GateRenderer.setShader(null);
        GateRenderer.setComposite(null);
        dev.gilgamesh.client.render.TakeOutGlow.setShader(null);

        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "portal"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    GateRenderer::setShader);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("王之财宝之门着色器加载失败，门将不会显示", failure);
        }

        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "gate_composite"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    GateRenderer::setComposite);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("门的合成着色器加载失败，将退回直接绘制", failure);
        }

        GateBloom.setShader(null);
        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "gate_bloom"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    GateBloom::setShader);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("门的泛光着色器加载失败，将没有辉光", failure);
        }

        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "tube"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    dev.gilgamesh.client.render.TrailClient::setShader);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("拖尾着色器加载失败，宝具将没有光尾", failure);
        }

        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "chain"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    dev.gilgamesh.client.render.ChainClient::setShader);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("天之锁着色器加载失败，锁链将不会显示", failure);
        }

        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "vortex"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    dev.gilgamesh.client.render.ChainClient::setVortexShader);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("锁链交汇点着色器加载失败，涡旋将不会显示", failure);
        }

        try {
            event.registerShader(
                    new PipelineShader(event.getResourceProvider(),
                            new ResourceLocation(GilgameshVfx.ID, "takeout_glow"),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    dev.gilgamesh.client.render.TakeOutGlow::setShader);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("取物金光着色器加载失败，剑将没有金光", failure);
        }
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.THROWN_WEAPON.get(), ThrownWeaponRenderer::new);
    }

    @SubscribeEvent
    public static void clientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(ModMenus.TREASURY.get(), TreasuryScreen::new));
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        ModKeys.register(event);
    }
}
