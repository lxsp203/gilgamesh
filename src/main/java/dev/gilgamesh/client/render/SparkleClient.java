package dev.gilgamesh.client.render;

import dev.gilgamesh.entity.ThrownWeaponEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/**
 * 出膛时的星芒粒子。
 *
 * <p>触发完全靠客户端观测：{@link ThrownWeaponEntity} 会同步到客户端，
 * 第一次看到某个 id 就说明这把剑刚出膛，它的位置就是门口 —— 不需要服务端多发任何包。
 *
 * <p><b>为什么用原版粒子而不是自己写 GL pass：</b>
 * 先前用自定义着色器 + 加法混合画四角星，结果整个屏幕被加爆成一片白。
 * 自定义渲染 pass 要接管混合/深度/顶点格式，一旦某一处和主渲染管线对不上就是全屏事故；
 * 而原版粒子的生命周期、混合、剔除全都由 {@code ParticleEngine} 管好，不可能弄坏画面。
 *
 * <p><b>颜色：全用暖金，一颗白的都不要。</b>
 * {@code CRIT} / {@code END_ROD} 是冷白的，混进金色门阵里像脏点；
 * 这里用 {@link DustParticleOptions} 直接给 RGB —— 它就是红石粉那种可染色的小光点，
 * 再配几颗 {@code FLAME} 提供暖色余焰。
 */
public final class SparkleClient {
    /** 出膛时门口一次放多少颗。 */
    private static final int MUZZLE_COUNT = 9;
    /** 飞行中每 tick 补一颗小星的概率。 */
    private static final float TRAVEL_CHANCE = 0.35F;
    /** 每 tick 最多处理几把新剑：长按齐射每 tick 出 10 把，不设上限会瞬间刷屏。 */
    private static final int MAX_BURSTS_PER_TICK = 6;

    /** 主色：参考图里门的琥珀金（#E9B43B 一线）。 */
    private static final DustParticleOptions GOLD =
            new DustParticleOptions(new Vector3f(1.00F, 0.74F, 0.22F), 0.85F);
    /** 亮一档的暖金，用来做中心那几颗更热的。 */
    private static final DustParticleOptions GOLD_HOT =
            new DustParticleOptions(new Vector3f(1.00F, 0.90F, 0.45F), 1.15F);

    private static final Set<Integer> SEEN = new HashSet<>();
    private static final RandomSource RANDOM = RandomSource.create();

    private SparkleClient() {
    }

    public static void clear() {
        SEEN.clear();
    }

    /** 每客户端 tick：新剑出膛就炸一圈星芒。 */
    public static void tick(Minecraft minecraft) {
        if (minecraft.level == null) {
            clear();
            return;
        }

        Set<Integer> alive = new HashSet<>();
        int bursts = 0;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof ThrownWeaponEntity)) continue;
            alive.add(entity.getId());

            if (!SEEN.add(entity.getId())) {
                // 已经见过：飞行途中偶尔闪一颗
                if (RANDOM.nextFloat() < TRAVEL_CHANCE) {
                    glint(minecraft, entity.position());
                }
                continue;
            }

            // 刚出膛
            if (bursts++ < MAX_BURSTS_PER_TICK) {
                burst(minecraft, entity.position());
            }
        }
        SEEN.retainAll(alive);
    }

    /** 门口那一圈：向外散开，带一点向上的偏向。全暖金，没有白色。 */
    private static void burst(Minecraft minecraft, Vec3 centre) {
        for (int i = 0; i < MUZZLE_COUNT; i++) {
            double theta = RANDOM.nextDouble() * Math.PI * 2.0D;
            double y = RANDOM.nextDouble() * 1.4D - 0.5D;
            double r = Math.sqrt(Math.max(0.0D, 1.0D - y * y));
            double speed = 0.05D + RANDOM.nextDouble() * 0.10D;

            minecraft.level.addParticle(GOLD,
                    centre.x, centre.y, centre.z,
                    Math.cos(theta) * r * speed, y * speed + 0.02D, Math.sin(theta) * r * speed);
        }
        // 中心两颗更热的，给"炸开"一个焦点
        for (int i = 0; i < 2; i++) {
            minecraft.level.addParticle(GOLD_HOT,
                    centre.x, centre.y, centre.z,
                    (RANDOM.nextDouble() - 0.5D) * 0.03D, 0.02D, (RANDOM.nextDouble() - 0.5D) * 0.03D);
        }
        // 一颗暖焰，撑住"有热源"的观感（FLAME 本身是橙黄，不是白色）
        minecraft.level.addParticle(ParticleTypes.FLAME,
                centre.x, centre.y, centre.z,
                (RANDOM.nextDouble() - 0.5D) * 0.02D, 0.01D, (RANDOM.nextDouble() - 0.5D) * 0.02D);
    }

    /** 飞行途中的一点小闪。 */
    private static void glint(Minecraft minecraft, Vec3 position) {
        minecraft.level.addParticle(GOLD,
                position.x, position.y, position.z,
                0.0D, 0.0D, 0.0D);
    }
}
