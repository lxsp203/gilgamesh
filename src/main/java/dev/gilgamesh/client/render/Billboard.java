package dev.gilgamesh.client.render;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * 面向摄像机的正交基。
 *
 * <p>门本身是一张方形面片，靠片元着色器裁成圆；这里只需要每帧算一次右向量和上向量，
 * 让门永远正对玩家（Fate 里王财的门也是朝向观看者展开的）。
 *
 * <p>1.20.1 的 Camera 存的是 JOML 的 Vector3f，不是 Vec3。
 */
public record Billboard(Vec3 right, Vec3 up) {

    public static Billboard facing(Camera camera) {
        Vector3f look = camera.getLookVector();
        Vec3 flat = new Vec3(look.x, 0.0, look.z);
        if (flat.lengthSqr() < 1.0E-6) flat = new Vec3(0.0, 0.0, 1.0);
        flat = flat.normalize();
        Vec3 right = new Vec3(-flat.z, 0.0, flat.x);
        Vec3 up = right.cross(new Vec3(look.x, look.y, look.z));
        if (up.lengthSqr() < 1.0E-6) up = new Vec3(0.0, 1.0, 0.0);
        return new Billboard(right.normalize(), up.normalize());
    }
}
