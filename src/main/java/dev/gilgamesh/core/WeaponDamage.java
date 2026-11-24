package dev.gilgamesh.core;

/**
 * 发射武器的伤害换算。
 *
 * <p>规则很简单：**只看武器自己的伤害值，然后除以 5**。
 * 不加附魔加成、不算暴击 —— 这样每一发的伤害和武器工具提示上的数字
 * 是一一对应的，玩家一眼就能算出来。
 *
 * <p>例如下界合金剑（攻击力 8）：8 ÷ 5 = 1.6。
 */
public final class WeaponDamage {
    /** 宝具化的伤害衰减：射出去只有武器面板的 1/5。 */
    public static final float DIVISOR = 5.0F;

    private WeaponDamage() {
    }

    /**
     * @param weaponDamage 武器面板攻击力（也就是工具提示里那个数字）
     */
    public static float simulate(float weaponDamage) {
        return Math.max(0.0F, weaponDamage) / DIVISOR;
    }
}
