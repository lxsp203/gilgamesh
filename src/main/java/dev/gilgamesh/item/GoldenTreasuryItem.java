package dev.gilgamesh.item;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

import java.util.ArrayList;
import java.util.List;

/**
 * 王之财宝：饰品。存进去的武器记在物品 NBT 里，发射不会消耗。
 *
 * <p>槽位由数据包 {@code data/curios/tags/items/charm.json} 指定（charm）。
 */
public class GoldenTreasuryItem extends Item implements ICurioItem {
    /** 宝库容量。门是装饰，武器从这个池子里随机抽。 */
    public static final int CAPACITY = 54;

    private static final String KEY = "Weapons";

    public GoldenTreasuryItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean canEquipFromUse(SlotContext context, ItemStack stack) {
        return true;
    }

    // ------------------------------------------------------------------ 物品判定

    /** 这个物品的“正常攻击伤害”：1（空手基础）+ 物品在mainhand上的 ATTACK_DAMAGE 加成。 */
    public static float attackDamage(ItemStack stack) {
        if (stack.isEmpty()) return 1.0F;
        double bonus = 0.0D;
        Multimap<Attribute, AttributeModifier> modifiers = stack.getAttributeModifiers(EquipmentSlot.MAINHAND);
        for (AttributeModifier modifier : modifiers.get(Attributes.ATTACK_DAMAGE)) {
            bonus += modifier.getAmount();
        }
        return (float) (1.0D + bonus);
    }

    /** 只有能造成伤害的武器能存进宝库。 */
    public static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty() && attackDamage(stack) > 1.0F;
    }

    /** 能放进宝库格子的物品：武器，或者天之锁这类宝具。 */
    public static boolean isStorable(ItemStack stack) {
        return isWeapon(stack) || isEnkidu(stack);
    }

    /** 是不是天之锁。 */
    public static boolean isEnkidu(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ModItems.ENKIDU.get());
    }

    /** 宝库里有没有天之锁 —— 按 X 释放的前提。 */
    public static boolean hasEnkidu(ItemStack treasury) {
        for (ItemStack stack : stored(treasury)) {
            if (isEnkidu(stack)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ NBT 读写

    private static ListTag list(ItemStack treasury, boolean create) {
        CompoundTag tag = treasury.getTag();
        if (tag == null || !tag.contains(KEY, Tag.TAG_LIST)) {
            if (!create) return new ListTag();
            ListTag list = new ListTag();
            treasury.getOrCreateTag().put(KEY, list);
            return list;
        }
        return tag.getList(KEY, Tag.TAG_COMPOUND);
    }

    public static List<ItemStack> stored(ItemStack treasury) {
        ListTag list = list(treasury, false);
        List<ItemStack> result = new ArrayList<>(CAPACITY);
        for (int i = 0; i < list.size(); i++) {
            result.add(ItemStack.of(list.getCompound(i)));
        }
        return result;
    }

    /** 真正能用来发射的武器（跳过空格，跳过天之锁这类非投掷宝具）。 */
    public static List<ItemStack> weapons(ItemStack treasury) {
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack stack : stored(treasury)) {
            if (isWeapon(stack)) result.add(stack);
        }
        return result;
    }

    /**
     * 宝库里所有武器的攻击力总和。
     *
     * <p>发射伤害按这个总量算：总量 ÷ 5 = 每一发的固定伤害。
     * 所以「存的武器越多、越强，每一发都更强」，与这一发是从哪件武器里射出来的无关。
     */
    public static float totalAttackDamage(ItemStack treasury) {
        float total = 0.0F;
        for (ItemStack stack : stored(treasury)) {
            if (isWeapon(stack)) total += attackDamage(stack);
        }
        return total;
    }

    public static int storedCount(ItemStack treasury) {
        int count = 0;
        for (ItemStack stack : stored(treasury)) {
            if (!stack.isEmpty()) count++;
        }
        return count;
    }

    /** 整体写回。索引必须保持稳定，所以空格也要占位。 */
    public static void store(ItemStack treasury, List<ItemStack> stacks) {
        ListTag list = new ListTag();
        for (ItemStack stack : stacks) {
            ItemStack copy = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
            list.add(copy.save(new CompoundTag()));
        }
        treasury.getOrCreateTag().put(KEY, list);
    }

    /** 写入指定槽位；空格表示删除，不影响其它槽位的索引。 */
    public static void setStored(ItemStack treasury, int index, ItemStack stack) {
        if (index < 0 || index >= CAPACITY) return;
        List<ItemStack> stacks = stored(treasury);
        while (stacks.size() <= index) stacks.add(ItemStack.EMPTY);
        stacks.set(index, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        store(treasury, stacks);
    }

    public static boolean isFull(ItemStack treasury) {
        return storedCount(treasury) >= CAPACITY;
    }

    public static ItemStack getStored(ItemStack treasury, int index) {
        List<ItemStack> stacks = stored(treasury);
        return index >= 0 && index < stacks.size() ? stacks.get(index) : ItemStack.EMPTY;
    }

    /** 供属性 modifier 使用的空表，避免 Curios 在槽位里报错。 */
    public static Multimap<Attribute, AttributeModifier> noModifiers() {
        return HashMultimap.create();
    }
}
