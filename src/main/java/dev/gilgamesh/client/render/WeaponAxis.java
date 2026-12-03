package dev.gilgamesh.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 自动求一件武器的「长轴」——也就是剑尖/枪尖指向的方向。
 *
 * <p>原版剑的贴图是对角线的，不同模组的武器模型朝向又各不相同，
 * 写死 +Y 或固定 45° 必然有一部分武器是歪的。这里改成从模型几何里算：
 *
 * <ol>
 *   <li>取出模型所有四边形的顶点（模型坐标系，通常是 [-0.5,0.5] 的立方体）；</li>
 *   <li>对顶点做 **PCA**，最大特征向量就是形状最长的方向 —— 剑身、枪杆都在这个方向上；</li>
 *   <li>方向的正负用「离顶点质心更远的那一端」当尖端：剑的护手/柄部几何密集，
 *       质心被拉向那一侧，另一侧的尖端离质心更远。</li>
 * </ol>
 *
 * <p>结果按 Item 缓存，只在第一次渲染时计算。
 */
public final class WeaponAxis {
    /** 长轴 + 模型质心。质心就是"视觉中心"，画东西时要把模型挪到这里。 */
    public record Result(Vec3 axis, Vec3 center) {
    }

    /** 每个物品算一次就够了。 */
    private static final Map<Item, Result> CACHE = new HashMap<>();

    private WeaponAxis() {
    }

    public static Vec3 forStack(ItemStack stack) {
        return result(stack).axis();
    }

    /**
     * 模型在**局部空间**里的质心。
     *
     * <p>物品模型的原点通常不在几何中心上（剑是斜着建模的），
     * 直接把它放到世界锚点上，剑就会整体偏出去 —— 之前"剑不从门心出来"就是这个原因。
     */
    public static Vec3 centerOf(ItemStack stack) {
        return result(stack).center();
    }

    public static Result result(ItemStack stack) {
        if (stack.isEmpty()) return new Result(new Vec3(0.0D, 1.0D, 0.0D), Vec3.ZERO);
        return CACHE.computeIfAbsent(stack.getItem(), item -> compute(stack));
    }

    private static Result compute(ItemStack stack) {
        List<double[]> points = collect(stack);
        if (points.size() < 4) {
            return new Result(new Vec3(0.0D, 1.0D, 0.0D), Vec3.ZERO);
        }

        // 质心
        double cx = 0, cy = 0, cz = 0;
        for (double[] p : points) {
            cx += p[0];
            cy += p[1];
            cz += p[2];
        }
        int n = points.size();
        cx /= n;
        cy /= n;
        cz /= n;

        // 协方差矩阵
        double[][] cov = new double[3][3];
        for (double[] p : points) {
            double dx = p[0] - cx, dy = p[1] - cy, dz = p[2] - cz;
            cov[0][0] += dx * dx;
            cov[0][1] += dx * dy;
            cov[0][2] += dx * dz;
            cov[1][1] += dy * dy;
            cov[1][2] += dy * dz;
            cov[2][2] += dz * dz;
        }
        cov[1][0] = cov[0][1];
        cov[2][0] = cov[0][2];
        cov[2][1] = cov[1][2];

        // 幂迭代求最大特征向量
        double vx = 1, vy = 1, vz = 1;
        for (int i = 0; i < 24; i++) {
            double nx = cov[0][0] * vx + cov[0][1] * vy + cov[0][2] * vz;
            double ny = cov[1][0] * vx + cov[1][1] * vy + cov[1][2] * vz;
            double nz = cov[2][0] * vx + cov[2][1] * vy + cov[2][2] * vz;
            double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1.0E-9D) break;
            vx = nx / len;
            vy = ny / len;
            vz = nz / len;
        }

        // 沿轴方向的范围，用来把顶点分成「两头」
        double maxProj = Double.NEGATIVE_INFINITY;
        double minProj = Double.POSITIVE_INFINITY;
        for (double[] p : points) {
            double proj = (p[0] - cx) * vx + (p[1] - cy) * vy + (p[2] - cz) * vz;
            if (proj > maxProj) maxProj = proj;
            if (proj < minProj) minProj = proj;
        }

        // 正负号：剑尖是「更细」的那一端。
        // 剑的护手是一道宽横条，紧挨着剑柄，所以柄那一侧的顶点离轴线更远；
        // 剑身越往尖越窄，端点的平均粗细最小。用两端各 30% 顶点到轴线的
        // 均方距离来比较，小的那一端就是剑尖。
        double sumMinus = 0.0D, sumPlus = 0.0D;
        int countMinus = 0, countPlus = 0;
        double midProj = (maxProj + minProj) * 0.5D;
        for (double[] p : points) {
            double dx = p[0] - cx, dy = p[1] - cy, dz = p[2] - cz;
            double proj = dx * vx + dy * vy + dz * vz;
            double perpX = dx - vx * proj;
            double perpY = dy - vy * proj;
            double perpZ = dz - vz * proj;
            double perp2 = perpX * perpX + perpY * perpY + perpZ * perpZ;

            if (proj > midProj + (maxProj - midProj) * 0.4D) {
                sumPlus += perp2;
                countPlus++;
            } else if (proj < midProj - (midProj - minProj) * 0.4D) {
                sumMinus += perp2;
                countMinus++;
            }
        }

        if (countPlus > 0 && countMinus > 0) {
            double thicknessPlus = sumPlus / countPlus;
            double thicknessMinus = sumMinus / countMinus;
            // 实测：模型里**更粗**的那一端才是剑尖（贴图里靠近剑尖的部分占的像素更多）。
            // 所以正端更细时，才需要把方向翻到负端。
            if (thicknessPlus < thicknessMinus) {
                vx = -vx;
                vy = -vy;
                vz = -vz;
            }
        }

        return new Result(new Vec3(vx, vy, vz), new Vec3(cx, cy, cz));
    }

    /** 把模型所有四边形的顶点收集出来（模型坐标系）。 */
    private static List<double[]> collect(ItemStack stack) {
        List<double[]> points = new java.util.ArrayList<>(256);
        try {
            Minecraft minecraft = Minecraft.getInstance();
            var model = minecraft.getItemRenderer().getModel(stack, minecraft.level, minecraft.player, 0);
            RandomSource random = RandomSource.create(42L);

            // 物品模型多数把几何放在「无朝向」的那一组里，这里把 null 和六个方向都扫一遍
            addQuads(points, model.getQuads(null, null, random, ModelData.EMPTY, null));
            for (Direction direction : Direction.values()) {
                addQuads(points, model.getQuads(null, direction, random, ModelData.EMPTY, null));
            }
            // 兜底：有些模型只通过 getQuads(null, null, rand)（无 ModelData 重载）暴露几何
            if (points.isEmpty()) {
                addQuads(points, model.getQuads(null, null, random));
            }
        } catch (RuntimeException ignored) {
            // 模型还没烘焙完之类的异常，退回默认方向
        }
        return points;
    }

    private static void addQuads(List<double[]> points, List<BakedQuad> quads) {
        if (quads == null || quads.isEmpty()) return;
        for (BakedQuad quad : quads) {
            int[] vertices = quad.getVertices();
            // 顶点格式是 BLOCK：每个顶点 8 个 int，前 3 个是位置（float 位模式）
            int stride = 8;
            int count = vertices.length / stride;
            for (int i = 0; i < count; i++) {
                int base = i * stride;
                points.add(new double[]{
                        Float.intBitsToFloat(vertices[base]),
                        Float.intBitsToFloat(vertices[base + 1]),
                        Float.intBitsToFloat(vertices[base + 2]),
                });
            }
        }
    }
}
