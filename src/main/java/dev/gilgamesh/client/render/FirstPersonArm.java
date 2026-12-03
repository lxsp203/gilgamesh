package dev.gilgamesh.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderHandEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 第一人称手臂管线（L2）。
 *
 * <p>动画期间接管主手：取消 {@link RenderHandEvent}，自己画 手臂 + 武器 + 手持物。
 * 原版那只手是刚体、变换链写死，做不了「伸手接住」；这里换成两段骨架（上臂/前臂），
 * 用两骨 IK 从「肩 → 手」解出肘的位置。
 *
 * <h2>全部算世界坐标</h2>
 * 锚点用相机的世界基向量算成**世界点**：
 * <pre>world = eye + forward*dist + right*x + up*y</pre>
 * 绘制时顶点写 {@code 世界 − 相机}，并把 {@code ModelViewMat} 设成这一帧真正的**视图矩阵**
 * （{@link TakeOutAnimation#captureView} 在 {@code AFTER_SOLID_BLOCKS} 抓的）。
 * 不再依赖「视图空间 + 单位矩阵」那套假设。
 *
 * <h2>为什么能压在世界上面</h2>
 * 原版渲染手之前已经清过深度缓冲，所以这一层天然在最上面；遮挡顺序靠绘制顺序：
 * 武器 → 手臂 → 手持物。
 */
public final class FirstPersonArm {
    /** 两段骨长（格），合计 = 原版手臂的 12px = 0.75 格。 */
    private static final double UPPER = 0.375D;
    private static final double FORE = 0.375D;
    /** 手臂横截面。模型里是 2px = 0.125 格，但那样在屏幕上只有 20 多像素、几乎看不见，取 0.18。 */
    private static final float THICK = 0.18F;
    /** 世界空间的主光方向（左上前方）：逐面明暗用它算 N·L，手臂才有体积感。 */
    private static final Vec3 LIGHT_DIR = new Vec3(0.25D, 0.82D, 0.5D).normalize();
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("gilgamesh");
    /** 每次动画只打印一次「手事件有没有来」。 */
    private static boolean loggedHand;
    /** 模型诊断只打印一次。 */
    private static boolean loggedModel;

    /**
     * 手 → 肩膀的方向（视图基下的分量：右 / 上 / 前）。
     *
     * <p>和 tools/preview_fp_arm.py 的 DIR_SHOULDER 保持一致（用户认可的 B 档）。
     */
    private static final Vec3 SHOULDER_DIR = new Vec3(0.55D, -0.70D, -0.45D);
    /**
     * 静止时肩到手有多远。
     *
     * <p>两段骨各 0.375，加起来 0.75 —— 取 0.62 意味着手比「完全伸直」近了 0.13 格，
     * IK 会把肘顶出去 0.22 格，手臂就有了明显的弯。取 0.70 时只弯 0.13 格，看着几乎是一条直线。
     */
    private static final double REST_REACH = 0.62D;

    /** 皮肤贴图里右臂的位置（px）：4×12×4，袖子在上 6px、皮肤在下 6px。 */
    private static final int ARM_U = 40;
    private static final int ARM_V = 16;
    private static final int ARM_W = 4;
    private static final int SLEEVE_H = 6;
    private static final int SKIN_H = 6;

    private FirstPersonArm() {
    }

    // ------------------------------------------------------------ 入口

    /**
     * 不再自己造手臂：**让原版画**，我们只改骨骼角度。
     *
     * <p>自己拼的盒子不管 UV 怎么取，都可能采到皮肤上的杂色（上一版整条是黑的）。
     * 原版 {@code ItemInHandRenderer.renderPlayerArm → PlayerRenderer.renderRightHand}
     * 用的就是 {@code PlayerModel.rightArm}，只要在它渲染之前改这个 ModelPart 的旋转，
     * 画出来的就是**玩家自己的手臂**，贴图/光照/UV 全部由原版负责。
     */
    public static void poseVanillaArm(RenderHandEvent event) {
        if (!TakeOutAnimation.active()) return;
        if (event.getHand() != InteractionHand.MAIN_HAND) return;

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) return;

        var renderer = minecraft.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer playerRenderer)) return;

        double grip = TakeOutAnimation.grip();
        var arm = playerRenderer.getModel().rightArm;
        // 抬手 + 向内收，抓握时幅度更大
        arm.xRot = (float) (-0.55D - 0.25D * grip);
        arm.yRot = (float) (0.15D + 0.20D * grip);
        arm.zRot = (float) (0.10D + 0.18D * grip);
    }

    /**
     * 真正画手臂：挂在 {@code AFTER_PARTICLES}，和门、武器用**同一个投影**。
     *
     * <p>之前在 {@code RenderHandEvent} 里画，那个阶段原版会
     * {@code resetProjectionMatrix(getProjectionMatrix(getFov(camera, partial, false)))}，
     * 冲刺/缩放时 fov 和关卡不一致，算出来的位置和画出来的对不上（实测手算在 76% 高、画到了 51%）。
     */
    public static void renderWorld(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (event.getStage() != net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (!TakeOutAnimation.active()) {
            loggedHand = false;
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) return;
        if (!minecraft.options.getCameraType().isFirstPerson()) return;

        Camera camera = minecraft.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        PoseStack pose = new PoseStack();
        int light = LightTexture.FULL_BRIGHT;
        ResourceLocation skin = player.getSkinTextureLocation();

        try (GlState ignored = new GlState()) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();

            PoseStack modelView = RenderSystem.getModelViewStack();
            modelView.pushPose();
            try {
                modelView.mulPoseMatrix(TakeOutAnimation.viewMatrix());
                RenderSystem.applyModelViewMatrix();

                drawWeapon(pose, buffers, minecraft, light, camera, eye);

                buffers.endBatch();
            } finally {
                modelView.popPose();
                RenderSystem.applyModelViewMatrix();
            }
        }
    }

    // ------------------------------------------------------------ 骨架（世界坐标）

    private static Vec3 shoulderWorld(Vec3 hand, Camera camera) {
        Vec3 dir = TakeOutAnimation.toWorld(camera, SHOULDER_DIR.x, SHOULDER_DIR.y, SHOULDER_DIR.z);
        dir = dir.normalize();
        double grip = TakeOutAnimation.grip();
        // 抓握时肩再往前送一点，手会自然往回收，肘弯更大
        return hand.add(dir.scale(REST_REACH - 0.06D * grip));
    }

    /** 两骨 IK：已知肩 S、手 H 与两段长度，解出肘 E（肘朝下外侧弯）。 */
    private static Vec3 elbow(Vec3 shoulder, Vec3 hand) {
        Vec3 axis = hand.subtract(shoulder);
        double d = axis.length();
        d = Math.max(Math.abs(UPPER - FORE) + 1.0E-3D, Math.min(UPPER + FORE - 1.0E-3D, d));

        Vec3 dir = axis.normalize();
        double a = (d * d + UPPER * UPPER - FORE * FORE) / (2.0D * d);
        double b = Math.sqrt(Math.max(0.0D, UPPER * UPPER - a * a));

        Vec3 perp = dir.cross(new Vec3(1.0D, 0.0D, 0.0D));
        if (perp.lengthSqr() < 1.0E-6D) perp = new Vec3(0.0D, 1.0D, 0.0D);
        perp = perp.normalize();
        if (perp.y > 0.0D) perp = perp.scale(-1.0D);   // 肘往下垂

        return shoulder.add(dir.scale(a)).add(perp.scale(b));
    }

    // ------------------------------------------------------------ 绘制

    /**
     * 手臂 = **连续的两段**（上臂 + 前臂），从画面外的右下伸到门心。
     *
     * <p>Blockbench 里那三个方块只是因为软件画不了斜线，用来表示"斜向、向下、朝镜头"这个方向；
     * 实际渲染必须是连续的一根，否则就是阶梯。方向沿用模型的 (0,−2,−2) 斜度。
     */
    private static void drawArm(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                ResourceLocation skin, int light, Camera camera, Vec3 eye) {
        double[] h = TakeOutAnimation.hand();
        Vec3 tip = world(camera, eye, h[0], h[1], h[2]);

        // 门心 → 肩：沿模型的斜向（下 + 朝镜头），再往右偏一点，手臂才从右下角进来
        Vec3 dir = TakeOutAnimation.toWorld(camera, 0.42D, -0.62D, -0.62D).normalize();
        Vec3 root = tip.add(dir.scale(0.95D));      // 手臂总长（够伸到画面外）
        Vec3 elbow = elbow(root, tip);

        VertexConsumer vc = buffers.getBuffer(RenderType.entitySolid(skin));
        Matrix4f m = pose.last().pose();
        segment(vc, m, root, elbow, eye, ARM_V, SLEEVE_H, light);
        segment(vc, m, elbow, tip, eye, ARM_V + SLEEVE_H, SKIN_H, light);
    }

    /** 一个轴对齐的小方块（视图基里的中心 + 边长），六个面都贴上手臂的皮肤。 */
    private static void cube(VertexConsumer vc, Matrix4f m, Vec3 eye, Camera camera,
                             double cx, double cy, double cd, float size, int light) {
        double h = size * 0.5D;
        Vec3 p000 = world(camera, eye, cx - h, cy - h, cd - h);
        Vec3 p001 = world(camera, eye, cx - h, cy - h, cd + h);
        Vec3 p010 = world(camera, eye, cx - h, cy + h, cd - h);
        Vec3 p011 = world(camera, eye, cx - h, cy + h, cd + h);
        Vec3 p100 = world(camera, eye, cx + h, cy - h, cd - h);
        Vec3 p101 = world(camera, eye, cx + h, cy - h, cd + h);
        Vec3 p110 = world(camera, eye, cx + h, cy + h, cd - h);
        Vec3 p111 = world(camera, eye, cx + h, cy + h, cd + h);

        Vec3 X = axis(camera, 1, 0, 0);
        Vec3 Y = axis(camera, 0, 1, 0);
        Vec3 Z = axis(camera, 0, 0, 1);

        float u0 = ARM_U / 64.0F;
        float u1 = (ARM_U + ARM_W) / 64.0F;
        float v0 = ARM_V / 64.0F;
        float v1 = (ARM_V + SLEEVE_H) / 64.0F;

        quad(vc, m, eye, p001, p101, p111, p011, u0, v1, u1, v1, u1, v0, u0, v0, X.scale(-1.0D), light);
        quad(vc, m, eye, p100, p000, p010, p110, u0, v1, u1, v1, u1, v0, u0, v0, X, light);
        quad(vc, m, eye, p000, p001, p011, p010, u0, v1, u1, v1, u1, v0, u0, v0, Z.scale(-1.0D), light);
        quad(vc, m, eye, p101, p100, p110, p111, u0, v1, u1, v1, u1, v0, u0, v0, Z, light);
        quad(vc, m, eye, p011, p111, p110, p010, u0, v0, u1, v0, u1, v1, u0, v1, Y, light);
        quad(vc, m, eye, p000, p100, p101, p001, u0, v0, u1, v0, u1, v1, u0, v1, Y.scale(-1.0D), light);
    }

    /** 视图基方向（右/上/前）→ 世界方向。 */
    private static Vec3 axis(Camera camera, double x, double y, double d) {
        return TakeOutAnimation.toWorld(camera, x, y, d).normalize();
    }

    /** 视图坐标 → 世界点。 */
    private static Vec3 world(Camera camera, Vec3 eye, double x, double y, double d) {
        return eye.add(TakeOutAnimation.toWorld(camera, x, y, d));
    }

    /** 一段手臂：沿 A→B 的方柱。UV 严格按原版 HumanoidModel 的右臂盒（texOffs 40,16）逐面取。 */
    private static void segment(VertexConsumer vc, Matrix4f m, Vec3 a, Vec3 b, Vec3 eye,
                                int ignoredV, int ignoredH, int light) {
        Vec3 axis = b.subtract(a);
        double len = axis.length();
        if (len < 1.0E-4D) return;
        Vec3 yAxis = axis.scale(1.0D / len);

        Vec3 center = a.add(b).scale(0.5D);
        Vec3 toEye = eye.subtract(center);
        Vec3 zAxis = toEye.subtract(yAxis.scale(toEye.dot(yAxis)));
        zAxis = zAxis.lengthSqr() < 1.0E-6D ? new Vec3(0.0D, 0.0D, 1.0D) : zAxis.normalize();
        Vec3 xAxis = yAxis.cross(zAxis).normalize();

        float hw = THICK * 0.5F;
        Vec3 ax = xAxis.scale(hw);
        Vec3 az = zAxis.scale(hw);
        Vec3 ay = yAxis.scale(len * 0.5D);

        Vec3 p000 = center.subtract(ax).subtract(ay).subtract(az);
        Vec3 p001 = center.subtract(ax).subtract(ay).add(az);
        Vec3 p010 = center.subtract(ax).add(ay).subtract(az);
        Vec3 p011 = center.subtract(ax).add(ay).add(az);
        Vec3 p100 = center.add(ax).subtract(ay).subtract(az);
        Vec3 p101 = center.add(ax).subtract(ay).add(az);
        Vec3 p110 = center.add(ax).add(ay).subtract(az);
        Vec3 p111 = center.add(ax).add(ay).add(az);

        // 皮肤贴图里右臂的竖条：v 20..32 是袖口→手腕，16..20 是顶盖
        float v0 = 20.0F / 64.0F;
        float v1 = 32.0F / 64.0F;
        float capV0 = 16.0F / 64.0F;
        float capV1 = 20.0F / 64.0F;

        side(vc, m, eye, p001, p101, p111, p011, 40, v0, v1, xAxis.scale(-1.0D), light);
        side(vc, m, eye, p100, p000, p010, p110, 44, v0, v1, xAxis, light);
        side(vc, m, eye, p000, p001, p011, p010, 48, v0, v1, zAxis.scale(-1.0D), light);
        side(vc, m, eye, p101, p100, p110, p111, 52, v0, v1, zAxis, light);
        cap(vc, m, eye, p011, p111, p110, p010, 44, capV0, capV1, yAxis, light);
        cap(vc, m, eye, p000, p100, p101, p001, 48, capV0, capV1, yAxis.scale(-1.0D), light);
    }

    /** 一个 4px 宽的侧面（u 起點給 40/44/48/52）。 */
    private static void side(VertexConsumer vc, Matrix4f m, Vec3 eye,
                             Vec3 a, Vec3 b, Vec3 c, Vec3 d, int uPx, float v0, float v1,
                             Vec3 normal, int light) {
        float u0 = uPx / 64.0F;
        float u1 = (uPx + 4) / 64.0F;
        quad(vc, m, eye, a, b, c, d, u0, v1, u1, v1, u1, v0, u0, v0, normal, light);
    }

    /** 4×4 的端盖。 */
    private static void cap(VertexConsumer vc, Matrix4f m, Vec3 eye,
                            Vec3 a, Vec3 b, Vec3 c, Vec3 d, int uPx, float v0, float v1,
                            Vec3 normal, int light) {
        float u0 = uPx / 64.0F;
        float u1 = (uPx + 4) / 64.0F;
        quad(vc, m, eye, a, b, c, d, u0, v0, u1, v0, u1, v1, u0, v1, normal, light);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Vec3 eye,
                             Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                             float ua, float va, float ub, float vb, float uc, float vc2, float ud, float vd,
                             Vec3 normal, int light) {
        // 逐面明暗：不乘的话六个面同亮度，手臂看着就是一张平板
        float shade = 0.42F + 0.58F * (float) Math.max(0.0D, normal.dot(LIGHT_DIR));
        vertex(vc, m, eye, a, ua, va, normal, light, shade);
        vertex(vc, m, eye, b, ub, vb, normal, light, shade);
        vertex(vc, m, eye, c, uc, vc2, normal, light, shade);
        vertex(vc, m, eye, d, ud, vd, normal, light, shade);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Vec3 eye, Vec3 p,
                               float u, float v, Vec3 n, int light, float shade) {
        Vec3 rel = p.subtract(eye);
        int c = Math.max(0, Math.min(255, (int) (shade * 255.0F)));
        vc.vertex(m, (float) rel.x, (float) rel.y, (float) rel.z)
                .color(c, c, c, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal((float) n.x, (float) n.y, (float) n.z)
                .endVertex();
    }

    private static void drawWeapon(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                   Minecraft minecraft, int light, Camera camera, Vec3 eye) {
        double[] w = TakeOutAnimation.weapon();
        if (w == null) return;
        ItemStack stack = TakeOutAnimation.stack();
        if (stack.isEmpty()) return;

        // w[0..2] 已经是世界坐标，w[3] 是这一帧的缩放
        Vec3 world = new Vec3(w[0], w[1], w[2]);
        Vec3 rel = world.subtract(eye);
        Vec3 toCamera = eye.subtract(world);

        // 剑要**笔直竖直**：模型长轴直接对齐到门面的「上」，再滚转让刃面朝相机。
        // 关键是 ItemDisplayContext.NONE：不套 display 变换，模型原始空间里长轴就是 geometric axis。
        Vec3 axis = dev.gilgamesh.client.render.WeaponAxis.forStack(stack);
        Vec3 center = dev.gilgamesh.client.render.WeaponAxis.centerOf(stack);
        if (!loggedModel) {
            loggedModel = true;
            // 诊断：模型空间到底是 [-0.5,0.5] 还是 [0,16]？看 center 的量级就知道
            LOGGER.info("weapon model: item={} axis=({}, {}, {}) center=({}, {}, {})",
                    stack.getItem(),
                    String.format("%.3f", axis.x), String.format("%.3f", axis.y), String.format("%.3f", axis.z),
                    String.format("%.3f", center.x), String.format("%.3f", center.y),
                    String.format("%.3f", center.z));
        }
        org.joml.Matrix4f align = dev.gilgamesh.client.entity.ThrownWeaponRenderer.alignAxis(
                axis, TakeOutAnimation.gateUp(), toCamera);

        pose.pushPose();
        // 变换顺序必须是「先摆正 → 再缩放 → 最后把质心放到锚点」：
        //   T(rel) · align · S · T(0.5 − center)
        // 其中那个 0.5 是**必须**补的：ItemRenderer.render() 自己会再 translate(-0.5,-0.5,-0.5)，
        // 把 [0,1] 的模型空间挪到原点。我们按模型质心 center 对齐，就要先把它加回去，
        // 否则剑会比锚点低半个模型（0.55 缩放下约 0.28 格），金光/剑尖就会错位。
        pose.translate((float) rel.x, (float) rel.y, (float) rel.z);
        pose.mulPoseMatrix(align);
        pose.scale((float) w[3], (float) w[3], (float) w[3]);
        pose.translate(0.5F - (float) center.x, 0.5F - (float) center.y, 0.5F - (float) center.z);
        minecraft.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buffers, minecraft.level, 0);
        pose.popPose();
    }

    /** 动画期间把玩家原本拿在手上的东西也画出来，不然它会消失一秒多。 */
    private static void drawHeldItem(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                     Minecraft minecraft, LocalPlayer player, int light,
                                     Camera camera, Vec3 eye) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) return;
        // 正在长大的那把由动画自己画；长完之后才交给"原版持剑姿势"
        if (ItemStack.isSameItemSameTags(held, TakeOutAnimation.stack()) && !TakeOutAnimation.handedOff()) return;

        Vec3 world = eye.add(TakeOutAnimation.toWorld(camera,
                TakeOutAnimation.ITEM_X, TakeOutAnimation.ITEM_Y, TakeOutAnimation.ITEM_DIST));
        Vec3 rel = world.subtract(eye);

        pose.pushPose();
        pose.translate((float) rel.x, (float) rel.y, (float) rel.z);
        // item/handheld 的 firstperson_righthand display 链
        pose.translate(1.13F / 16.0F, 3.20F / 16.0F, 1.13F / 16.0F);
        pose.mulPose(Axis.YP.rotationDegrees(-90.0F));
        pose.mulPose(Axis.ZP.rotationDegrees(25.0F));
        pose.scale(0.68F, 0.68F, 0.68F);
        pose.translate(-0.5F, -0.5F, -0.5F);
        minecraft.getItemRenderer().renderStatic(held, ItemDisplayContext.NONE,
                light, OverlayTexture.NO_OVERLAY, pose, buffers, minecraft.level, 0);
        pose.popPose();
    }
}
