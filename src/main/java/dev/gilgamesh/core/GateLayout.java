package dev.gilgamesh.core;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 150 扇门在玩家背后的随机分布。纯数学，不碰渲染，也不依赖 World。
 *
 * <p><b>这套布局是客户端和服务端共用的，改之前先想清楚两件事：</b>
 * <ol>
 *   <li>{@link dev.gilgamesh.client.gate.TreasuryGates} 用它排玩家身后那面门阵（纯客户端装饰）；</li>
 *   <li>{@code VolleyService.fireHold} 用它算长按齐射的**出膛点**——武器必须从看得见的
 *       那扇门里飞出来，两边算出来的坐标差一格都会露馅。</li>
 * </ol>
 *
 * <p>参考 {@code D:\...mod\gilgamesh} 的 {@code GateRing.scatter}：门不再排在一个平面上，
 * 而是撒在玩家背后的一段**锥形体积**里——前后错落、左右上下随机，彼此还留一点最小间距，
 * 所以既不会排成整齐的格子，也不会挤成一片糊。
 *
 * <p>关键约束：随机只发生在「生成偏移量」这一步，生成一次就固定下来（种子写死），
 * 否则每帧重算会让门阵抖动。位置每 tick 只是把固定偏移映射到玩家当前坐标上。
 */
public final class GateLayout {
    public static final int COUNT = 150;

    /**
     * 三层门，深度（身后方向）依次递增。
     *
     * <p>只分三层、层距 1.5 格，整团云前后只占 3 格，看上去是「一堵有厚度的门墙」，
     * 而不是一条越走越远的隧道。
     */
    public static final double[] LAYERS = {2.50D, 4.00D, 5.50D};
    /** 每层的横向半径：越后面的一层铺得越宽。 */
    public static final double[] LATERAL = {8.00D, 10.40D, 12.80D};
    /** 层内深度抖动，避免三层像三块完全平行的板。 */
    private static final double LAYER_JITTER = 0.22D;
    /** 门阵中心离脚底的高度。 */
    public static final double HEIGHT = 1.55D;
    /** 单扇门的半边长：0.48 表示整扇门 0.96 格。 */
    public static final double HALF_SIZE = 0.48D;
    /** 任何一扇门都不会低于脚底以上这个高度。 */
    public static final double MIN_ABOVE_FEET = 0.20D;
    /** 相邻两扇门的中心间距下限。 */
    private static final double MIN_SEPARATION = 0.80D;
    /** 每扇门平均尝试多少次采样。 */
    private static final int CANDIDATES = 12;
    /** 固定种子：保证每次打开都是同一团云，客户端和服务端算出来的门位置也一致。 */
    private static final long SEED = 0x9E3779B97F4A7C15L;

    private static List<Offset> cached;

    private GateLayout() {
    }

    /** 偏移量：{@code back} 向身后，{@code side} 向侧向，{@code up} 向上。 */
    public record Offset(double back, double side, double up) {
    }

    /** 身体正后方的单位向量（水平）。 */
    public static Vec3 back(float yawDegrees) {
        double rad = Math.toRadians(yawDegrees) + Math.PI;
        return new Vec3(-Math.sin(rad), 0.0D, Math.cos(rad));
    }

    /** 水平右轴（和 {@link #back} 垂直）。 */
    public static Vec3 right(float yawDegrees) {
        double rad = Math.toRadians(yawDegrees) + Math.PI;
        return new Vec3(-Math.cos(rad), 0.0D, -Math.sin(rad));
    }

    /**
     * 生成/取回这一团门的随机偏移。
     *
     * <p>按需生成一次后缓存：形状固定，玩家转身重排时也不变，避免每次重新撒点导致门跳动。
     */
    public static synchronized List<Offset> scatter() {
        if (cached != null) return cached;
        cached = generate(COUNT);
        return cached;
    }

    private static List<Offset> generate(int count) {
        RandomSource random = RandomSource.create(SEED);
        List<Offset> points = new ArrayList<>(count);
        double minSepSq = MIN_SEPARATION * MIN_SEPARATION;
        int[] wanted = countsByLayer(count);

        for (int layer = 0; layer < LAYERS.length; layer++) {
            double radius = LATERAL[layer];
            for (int i = 0; i < wanted[layer]; i++) {
                Offset best = null;
                double bestScore = -1.0D;

                // 最佳候选采样：每次抽 CANDIDATES 个点，挑「离已有门最远」的那个。
                // 纯随机是泊松分布，必然结块留洞；取最远候选能得到均匀但不规则的蓝噪声分布。
                for (int candidate = 0; candidate < CANDIDATES; candidate++) {
                    Vec2 sample = sampleInDisc(random, radius);
                    double depth = LAYERS[layer] + (random.nextDouble() * 2.0D - 1.0D) * LAYER_JITTER;
                    if (HEIGHT + sample.y < MIN_ABOVE_FEET) continue;
                    double score = nearestDistanceSq(points, depth, sample.x, sample.y);
                    if (score > bestScore) {
                        bestScore = score;
                        best = new Offset(depth, sample.x, sample.y);
                    }
                }

                if (best == null) {
                    // 极端情况：整个圆盘都在脚底以下，兜底放一扇
                    Vec2 sample = sampleInDisc(random, radius);
                    best = new Offset(LAYERS[layer], sample.x, Math.max(sample.y, MIN_ABOVE_FEET - HEIGHT));
                    bestScore = minSepSq;
                }
                if (bestScore < minSepSq) {
                    // 太拥挤时用更小的间距再挑一次，保证这一层数量不缩水
                    best = relax(points, random, LAYERS[layer], radius);
                }
                points.add(best);
            }
        }
        return points;
    }

    /** 每层数量按圆盘面积分配：密度处处一致，近层不会挤、外层不会空。 */
    private static int[] countsByLayer(int count) {
        int layers = LAYERS.length;
        double[] area = new double[layers];
        double total = 0.0D;
        for (int i = 0; i < layers; i++) {
            area[i] = LATERAL[i] * LATERAL[i];
            total += area[i];
        }
        int[] result = new int[layers];
        int assigned = 0;
        for (int i = 0; i < layers - 1; i++) {
            result[i] = Math.max(1, (int) Math.round(count * area[i] / total));
            assigned += result[i];
        }
        result[layers - 1] = Math.max(1, count - assigned);
        return result;
    }

    private record Vec2(double x, double y) {
    }

    /** 圆盘内均匀采样。 */
    private static Vec2 sampleInDisc(RandomSource random, double radius) {
        double angle = random.nextDouble() * Math.PI * 2.0D;
        double r = radius * Math.sqrt(random.nextDouble());
        return new Vec2(Math.cos(angle) * r, Math.sin(angle) * r);
    }

    private static double nearestDistanceSq(List<Offset> points, double depth, double side, double up) {
        double best = Double.MAX_VALUE;
        for (Offset other : points) {
            double dx = other.back() - depth;
            double dy = other.side() - side;
            double dz = other.up() - up;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < best) best = d;
        }
        return best;
    }

    /** 间距不够时，换成「随机点里离现有门最远的那个」，宁可略近也不留大洞。 */
    private static Offset relax(List<Offset> points, RandomSource random, double depth, double radius) {
        Offset best = null;
        double bestScore = -1.0D;
        for (int i = 0; i < CANDIDATES * 2; i++) {
            Vec2 sample = sampleInDisc(random, radius);
            double up = Math.max(sample.y, MIN_ABOVE_FEET - HEIGHT);
            double score = nearestDistanceSq(points, depth, sample.x, up);
            if (score > bestScore) {
                bestScore = score;
                best = new Offset(depth, sample.x, up);
            }
        }
        return best;
    }

    /** 第 {@code index} 扇门的世界坐标；{@code feet} 是玩家脚底的世界坐标。 */
    public static Vec3 position(Vec3 feet, float yawDegrees, int index, int count) {
        List<Offset> offsets = scatter();
        Offset offset = offsets.get(Math.floorMod(index, offsets.size()));
        return feet
                .add(0.0D, HEIGHT + offset.up(), 0.0D)
                .add(back(yawDegrees).scale(offset.back()))
                .add(right(yawDegrees).scale(offset.side()));
    }

    /**
     * 第 {@code index} 扇门的半径（格）。
     *
     * <p>150 扇门如果全一样大，看上去像一排贴纸。用序号做一个确定性的抖动：
     * 不参与服务端的出膛点计算（那里只需要位置），但每次重建都一样，不会闪。
     */
    public static float size(int index) {
        double h = Math.sin(index * 12.9898D) * 43758.5453D;
        double f = h - Math.floor(h);
        return (float) (HALF_SIZE * (0.82D + 0.42D * f));
    }
}
