package dev.gilgamesh.client;

import dev.gilgamesh.GilgameshVfx;
import dev.gilgamesh.client.fire.FireModeClient;
import dev.gilgamesh.client.gate.GateRenderer;
import dev.gilgamesh.client.gate.TreasuryGates;
import dev.gilgamesh.client.key.ModKeys;
import dev.gilgamesh.client.render.TrailClient;
import dev.gilgamesh.network.ModNetwork;
import dev.gilgamesh.network.OpenTreasuryPacket;
import dev.gilgamesh.network.ToggleFireModePacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.Commands;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端输入与渲染入口。
 *
 * <p>F：切换发射模式；G：打开宝库；模式内右键区分长按与轻点。
 */
@Mod.EventBusSubscriber(modid = GilgameshVfx.ID, value = Dist.CLIENT)
public final class ClientEvents {
    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        GateRenderer.tick();
        TreasuryGates.tick();
        FireModeClient.tick();
        TrailClient.tick(Minecraft.getInstance());
        dev.gilgamesh.client.render.ChainClient.tick();
        dev.gilgamesh.client.render.SparkleClient.tick(Minecraft.getInstance());
        dev.gilgamesh.client.render.TakeOutAnimation.tick();
        captureTick();
        pollKeys();
    }

    /**
     * 在主循环里轮询按键。
     *
     * <p>不要写在 {@link InputEvent.Key} 回调里：那个回调在打开界面时会被提前 return，
     * 而且按键事件的时机依赖 KeyboardHandler 的内部顺序，容易出现「按了没反应」。
     */
    private static void pollKeys() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) {
            // 界面开着时把积压的点击消费掉，免得关掉界面后突然触发
            while (ModKeys.FIRE.consumeClick()) {
                // ignore
            }
            while (ModKeys.TREASURY.consumeClick()) {
                // ignore
            }
            while (ModKeys.CHAIN.consumeClick()) {
                // ignore
            }
            return;
        }

        while (ModKeys.FIRE.consumeClick()) {
            dev.gilgamesh.util.Debug.log("key: fire toggled");
            FireModeClient.toggle();
            ModNetwork.CHANNEL.sendToServer(new ToggleFireModePacket());
        }
        while (ModKeys.TREASURY.consumeClick()) {
            dev.gilgamesh.util.Debug.log("key: requesting treasury");
            ModNetwork.CHANNEL.sendToServer(new OpenTreasuryPacket());
        }
        while (ModKeys.CHAIN.consumeClick()) {
            dev.gilgamesh.util.Debug.log("key: chain cast");
            ModNetwork.CHANNEL.sendToServer(new dev.gilgamesh.network.ChainCastPacket());
        }
    }

    // ---------------------------------------------------------------- 自动截图（开发用）

    /**
     * 自动截图开关。默认关；开发时用两种方式打开：
     * <ul>
     *   <li>JVM 参数 {@code -Dgilgamesh.capture=true}；</li>
     *   <li>在 run/ 下放一个空文件 {@code capture.flag}。</li>
     * </ul>
     * 打开后会自动强制显示门阵、切到第三人称，并各存一张 back/front 截图。
     */
    private static int visibleTicks;
    private static int captureState;
    private static boolean captureForced;
    private static net.minecraft.client.CameraType savedCameraType;

    private static boolean captureEnabled(Minecraft minecraft) {
        if (Boolean.getBoolean("gilgamesh.capture")) return true;
        return java.nio.file.Files.exists(minecraft.gameDirectory.toPath().resolve("capture.flag"));
    }

    private static void captureTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!captureEnabled(minecraft)) return;
        if (minecraft.player == null || minecraft.level == null) return;

        // 捕捉时不管有没有饰品，都强制把门阵显示出来
        if (!captureForced) {
            captureForced = true;
            TreasuryGates.toggleForced();
        }

        switch (captureState) {
            case 0 -> {
                if (TreasuryGates.alpha(1.0F) > 0.9F) visibleTicks++;
                else visibleTicks = 0;
                if (visibleTicks > 40) {
                    savedCameraType = minecraft.options.getCameraType();
                    minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                    captureState = 1;
                    visibleTicks = 0;
                }
            }
            // 1：等一帧让相机切过去；2：这一帧由渲染回调截图
            case 1 -> captureState = 2;
            case 3 -> {
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
                captureState = 4;
            }
            case 4 -> captureState = 5;
            // 8/9：故意放一轮星芒，确认出膛粒子确实出现（也用来回归"不要把画面弄白"）
            case 8 -> {
                net.minecraft.world.phys.Vec3 eye = minecraft.player.getEyePosition();
                net.minecraft.world.phys.Vec3 dir = minecraft.player.getLookAngle();
                net.minecraft.world.phys.Vec3 at = eye.add(dir.scale(4.0D));
                for (int i = 0; i < 8; i++) {
                    minecraft.level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIT,
                            at.x, at.y, at.z,
                            (Math.random() - 0.5D) * 0.12D, Math.random() * 0.08D,
                            (Math.random() - 0.5D) * 0.12D);
                }
                if (++visibleTicks > 4) {
                    visibleTicks = 0;
                    captureState = 9;
                }
            }
            case 9 -> {
                // 这一帧由渲染回调拍第三张
            }
            case 6 -> {
                minecraft.options.setCameraType(savedCameraType == null
                        ? net.minecraft.client.CameraType.FIRST_PERSON : savedCameraType);
                captureState = 7;
            }
            default -> {
                // 其余状态等渲染回调推进
            }
        }
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            // 这个阶段的 PoseStack 里装的是**视图矩阵**，取物动画要用它把世界坐标投到相机空间
            dev.gilgamesh.client.render.TakeOutAnimation.captureView(event);
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // 只接 AFTER_PARTICLES：这一阶段 PoseStack 还停在摄像机视图矩阵上。
            // 取物动画的门跟着手走，先更新它的位置，再交给 GateRenderer 统一提交。
            dev.gilgamesh.client.render.TakeOutAnimation.renderGate(event);
            GateRenderer.render(event);
            // 手臂/武器画在门之后：门不写深度，后画才压在门前面；且与世界层同投影
            dev.gilgamesh.client.render.FirstPersonArm.renderWorld(event);
            // 金光最后画：加色混合盖在剑刃上，看起来才是剑自己在发亮
            dev.gilgamesh.client.render.TakeOutGlow.render(event);
            TrailClient.render(event);
            dev.gilgamesh.client.render.ChainClient.render(event);
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (captureState == 2) {
            net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "gate_back.png",
                    minecraft.getMainRenderTarget(), message -> { });
            captureState = 3;
        } else if (captureState == 5) {
            net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "gate_front.png",
                    minecraft.getMainRenderTarget(), message -> { });
            // 接着做星芒实验，而不是直接收工
            captureState = 8;
        } else if (captureState == 9) {
            net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "gate_sparkle.png",
                    minecraft.getMainRenderTarget(), message -> { });
            captureState = 6;
        }
    }

    /**
     * 第一人称手臂：动画期间**只改原版骨骼的角度**，手臂仍由原版渲染。
     *
     * <p>自己拼盒子画出来的手臂贴图对不上（实测整条是黑的），而原版画的本来就是玩家自己的手，
     * 只要在它渲染前把 {@code PlayerModel.rightArm} 转一下就有动作了。
     */
    @SubscribeEvent
    public static void onRenderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        dev.gilgamesh.client.render.FirstPersonArm.poseVanillaArm(event);
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        // 按键统一在 pollKeys()（客户端 tick）里处理，这里不再轮询。
    }

    @SubscribeEvent
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return;
        if (!FireModeClient.isActive()) return;
        if (Minecraft.getInstance().screen != null) return;

        // 发射模式下右键不再触发原版使用物品
        event.setCanceled(true);
        if (event.getAction() == GLFW.GLFW_PRESS) FireModeClient.press();
        else FireModeClient.release();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("gg")
                .then(Commands.literal("gate")
                        .executes(context -> spawnArc(9))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 32))
                                .executes(context -> spawnArc(IntegerArgumentType.getInteger(context, "count")))))
                .then(Commands.literal("clear").executes(context -> {
                    GateRenderer.clear();
                    return 1;
                }))
                .then(Commands.literal("curio").executes(context -> reportCurio()))
                .then(Commands.literal("equip").executes(context -> {
                    ModNetwork.CHANNEL.sendToServer(new dev.gilgamesh.network.EquipTreasuryPacket());
                    return 1;
                }))
                .then(Commands.literal("anchor").executes(context -> {
                    TreasuryGates.reanchor();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                "门阵朝向已按当前视角重新锚定"), true);
                    }
                    return 1;
                }))
                .then(Commands.literal("direct").executes(context -> {
                    boolean on = GateRenderer.toggleDirect();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                on ? "门：直接绘制（跳过离屏+合成）" : "门：离屏+合成"), true);
                    }
                    return on ? 1 : 0;
                }))
                .then(Commands.literal("bloom").executes(context -> {
                    boolean on = GateRenderer.toggleBloom();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                on ? "门：泛光开" : "门：泛光关（只画门层）"), true);
                    }
                    return on ? 1 : 0;
                }))
                .then(Commands.literal("off").executes(context -> {
                    boolean off = GateRenderer.toggleDisabled();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                off ? "门：整段渲染已关闭（应恢复原版画面）" : "门：渲染已恢复"), true);
                    }
                    return 0;
                }))
                .then(Commands.literal("depth").executes(context -> {
                    boolean on = GateRenderer.toggleNoDepth();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                on ? "门：忽略深度（穿墙可见）" : "门：参与深度测试"), true);
                    }
                    return on ? 1 : 0;
                }))
                .then(Commands.literal("solid").executes(context -> {
                    boolean on = GateRenderer.toggleSolid();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                on ? "门：纯色方块（原版着色器）" : "门：自定义着色器"), true);
                    }
                    return on ? 1 : 0;
                }))
                .then(Commands.literal("hud").executes(context -> {
                    boolean on = GateRenderer.toggleHud();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                on ? "门：镜头前探针方块 开" : "门：镜头前探针方块 关"), true);
                    }
                    return on ? 1 : 0;
                }))
                .then(Commands.literal("bag").executes(context -> {
                    // 不依赖按键直接请求开界面：用来区分「键位没触发」和「菜单没打开」
                    ModNetwork.CHANNEL.sendToServer(new OpenTreasuryPacket());
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                "请求打开宝库"), true);
                    }
                    return 1;
                }))
                .then(Commands.literal("anim").executes(context -> {
                    // 直接播一遍取物动画，不用走「开界面 → 拿东西 → 关界面」
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player == null) return 0;
                    net.minecraft.world.item.ItemStack stack = player.getMainHandItem();
                    if (stack.isEmpty()) {
                        stack = new net.minecraft.world.item.ItemStack(
                                net.minecraft.world.item.Items.DIAMOND_SWORD);
                    }
                    dev.gilgamesh.client.render.TakeOutAnimation.start(stack, 1);
                    player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                            "取物动画：" + stack.getHoverName().getString()), true);
                    return 1;
                }))
                .then(Commands.literal("static").executes(context -> {
                    // 静态摆位：手臂 + 门 + 武器 定格在最终状态，用来核对构图
                    dev.gilgamesh.client.render.TakeOutAnimation.toggleStatic();
                    LocalPlayer player = Minecraft.getInstance().player;
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                dev.gilgamesh.client.render.TakeOutAnimation.isStatic()
                                        ? "静态摆位：开" : "静态摆位：关"), true);
                    }
                    return 1;
                }))
                .then(Commands.literal("treasury").executes(context -> {
                    LocalPlayer player = Minecraft.getInstance().player;
                    boolean on = TreasuryGates.toggleForced();
                    if (player != null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                on ? "王财门阵：强制显示" : "王财门阵：跟饰品走"), true);
                    }
                    return on ? 1 : 0;
                })));
    }

    /** 打印 Curios 究竟怎么认手上这个物品：所属槽位、是否有 curio 能力、是否在 tag 里。 */
    private static int reportCurio() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return 0;

        net.minecraft.world.item.ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("主手没有物品"), false);
            return 0;
        }

        String id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem()).toString();
        java.util.Map<String, ?> slots = top.theillusivec4.curios.api.CuriosApi
                .getItemStackSlots(stack, true);
        boolean capability = top.theillusivec4.curios.api.CuriosApi.getCurio(stack).isPresent();
        boolean inTag = stack.is(net.minecraft.tags.ItemTags.create(
                new net.minecraft.resources.ResourceLocation("curios", "charm")));
        boolean inCurioTag = stack.is(net.minecraft.tags.ItemTags.create(
                new net.minecraft.resources.ResourceLocation("curios", "curio")));

        java.util.Map<String, ?> playerSlots = top.theillusivec4.curios.api.CuriosApi.getPlayerSlots(player);

        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                "物品: " + id
                        + " | 槽位: " + slots.keySet()
                        + " | curio能力: " + capability
                        + " | curios:charm=" + inTag
                        + " | curios:curio=" + inCurioTag
                        + " | 玩家槽: " + playerSlots.keySet()), false);
        org.slf4j.LoggerFactory.getLogger("gilgamesh").info(
                "curio report: item={} slots={} capability={} charmTag={} curioTag={} playerSlots={}",
                id, slots.keySet(), capability, inTag, inCurioTag, playerSlots.keySet());
        return 1;
    }

    private static int spawnArc(int count) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return 0;

        Vec3 look = player.getLookAngle();
        double base = Math.atan2(look.z, look.x);
        double spread = Math.toRadians(78.0);
        double distance = 2.6;
        float phase = (float) (System.currentTimeMillis() % 100000L) * 0.001F;

        for (int i = 0; i < count; i++) {
            double t = count == 1 ? 0.0 : (i / (double) (count - 1) - 0.5) * 2.0;
            double angle = base + Math.PI + t * spread;
            double x = player.getX() + Math.cos(angle) * distance;
            double z = player.getZ() + Math.sin(angle) * distance;
            double y = player.getY() + 1.15 + (1.0 - Math.abs(t)) * 0.55 + (Math.random() - 0.5) * 0.18;
            float seed = (phase + i * 0.137F) % 1.0F;
            float variant = (float) Math.random();
            GateRenderer.add(new Vec3(x, y, z), 0.62F + (float) Math.random() * 0.16F, seed, variant, 8000L);
        }
        return count;
    }
}
