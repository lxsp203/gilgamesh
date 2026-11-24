package dev.gilgamesh.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.gilgamesh.entity.ThrownWeaponEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * 飞出去的武器本体。
 *
 * <p>关键在于朝向：武器模型的刀刃是 +Y 方向，所以这里构造一个正交基，
 * 把模型的 +Y 对准**飞行方向**、+Z 对准**相机**，于是玩家看到的是
 * 「剑尖朝目标、剑身正对镜头」——而不是原地打转的一块贴图。
 *
 * <p>拖尾不在这里画，统一由 {@link dev.gilgamesh.client.render.TrailClient} 用专用着色器绘制。
 */
public class ThrownWeaponRenderer extends EntityRenderer<ThrownWeaponEntity> {

    private static final ResourceLocation TEXTURE =
            new ResourceLocation("minecraft", "textures/misc/white.png");

    public ThrownWeaponRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(ThrownWeaponEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        ItemStack stack = entity.getItem();
        if (stack.isEmpty()) return;

        poseStack.pushPose();
        poseStack.translate(0.0D, 0.0D, 0.0D);

        if (entity.isStuck()) {
            // 插在方块上：按实体朝向斜插
            poseStack.mulPose(Axis.YP.rotationDegrees(-entityYaw));
            poseStack.mulPose(Axis.XP.rotationDegrees(-72.0F));
        } else {
            // 方向用同步过来的值：自定义实体的 getDeltaMovement 在客户端常常是 0
            Vec3 direction = entity.flightDirection();
            if (direction.lengthSqr() < 1.0E-8D) direction = entity.getDeltaMovement();
            if (direction.lengthSqr() > 1.0E-8D) {
                // 这件武器的「长轴」（剑尖方向）从模型几何里自动算出来，
                // 所以原版剑、模组武器、枪、斧都能各自对准飞行方向。
                Vec3 axis = dev.gilgamesh.client.render.WeaponAxis.forStack(stack);
                poseStack.last().pose().mul(alignAxis(axis, direction.normalize(),
                        cameraPosition().subtract(entity.position())));
            }
        }

        poseStack.scale(0.85F, 0.85F, 0.85F);
        // NONE：不做任何 display 变换，直接用模型原始空间（刃 +Y、面 +Z）。
        // 光照给满亮度：宝具是发光的，用世界光照会在暗处渲染成一团黑影，
        // 看上去就像拖尾边上有一圈黑边。
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE,
                0xF000F0, OverlayTexture.NO_OVERLAY, poseStack, buffer, entity.level(), entity.getId());
        poseStack.popPose();
    }

    /**
     * 构造旋转：先把「模型长轴」转到飞行方向，再绕这条轴滚转，让刃面朝向相机。
     *
     * <p>两个旋转的合成顺序很关键：最终变换必须是 {@code roll(align(v))}，
     * 也就是 {@code roll * align}。之前写成 {@code align * roll}，
     * 等于先绕模型轴转、再对齐，结果武器是侧着的 —— 看起来就像“没朝前”。
     */
    private static Matrix4f alignAxis(Vec3 axis, Vec3 forward, Vec3 toCamera) {
        Vec3 ey = forward.normalize();
        Vec3 modelAxis = axis.normalize();

        // 把模型长轴转到飞行方向
        org.joml.Quaternionf align = new org.joml.Quaternionf().rotateTo(
                (float) modelAxis.x, (float) modelAxis.y, (float) modelAxis.z,
                (float) ey.x, (float) ey.y, (float) ey.z);

        // align 之后，模型的 +Z（刃面法线）指向哪里
        org.joml.Vector3f face = align.transform(new org.joml.Vector3f(0.0F, 0.0F, 1.0F));
        Vec3 faceNormal = new Vec3(face.x, face.y, face.z).normalize();

        // 相机方向里扣掉与飞行方向平行的分量，得到“希望刃面朝向”的方向
        Vec3 flat = toCamera.subtract(ey.scale(toCamera.dot(ey)));
        org.joml.Quaternionf total = new org.joml.Quaternionf(align);
        if (flat.lengthSqr() > 1.0E-6D) {
            flat = flat.normalize();
            double cos = faceNormal.dot(flat);
            double sin = faceNormal.cross(flat).dot(ey);
            float roll = (float) Math.atan2(sin, cos);

            // total = roll * align：先对齐、再绕飞行轴滚转
            org.joml.Quaternionf rollQ = new org.joml.Quaternionf()
                    .rotateAxis(roll, (float) ey.x, (float) ey.y, (float) ey.z);
            total = rollQ.mul(align);
        }

        Matrix4f result = new Matrix4f();
        result.rotation(total);
        return result;
    }

    private static Vec3 cameraPosition() {
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        return camera.getPosition();
    }

    @Override
    public ResourceLocation getTextureLocation(ThrownWeaponEntity entity) {
        return TEXTURE;
    }
}
