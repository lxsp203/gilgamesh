package dev.gilgamesh.menu;

import dev.gilgamesh.item.GoldenTreasuryItem;
import dev.gilgamesh.item.TreasuryApi;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** 把饰品 NBT 包装成 {@link Container}，给菜单用。 */
public class TreasuryContainer implements Container {
    private final ItemStack treasury;
    /**
     * 按发生顺序记录「被从宝库里拿走的东西」。
     *
     * <p>取物动画只演**最后拿走的那一把**，而 NBT 里剩下的列表反映不出顺序 ——
     * 所以在这里按动作发生的先后记下来，菜单关闭时取最后一个。
     */
    private final List<ItemStack> taken = new ArrayList<>();

    public TreasuryContainer(ItemStack treasury) {
        this.treasury = treasury;
    }

    /** 最后被拿走的那件（没有则 EMPTY）。 */
    public ItemStack lastTaken() {
        return taken.isEmpty() ? ItemStack.EMPTY : taken.get(taken.size() - 1);
    }

    public int takenCount() {
        return taken.size();
    }

    @Override
    public int getContainerSize() {
        return GoldenTreasuryItem.CAPACITY;
    }

    @Override
    public boolean isEmpty() {
        return GoldenTreasuryItem.storedCount(treasury) == 0;
    }

    @Override
    public ItemStack getItem(int slot) {
        return GoldenTreasuryItem.getStored(treasury, slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack current = getItem(slot);
        if (current.isEmpty()) return ItemStack.EMPTY;
        taken.add(current.copy());
        GoldenTreasuryItem.setStored(treasury, slot, ItemStack.EMPTY);
        return current;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return removeItem(slot, 1);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        ItemStack previous = getItem(slot);
        if (!previous.isEmpty() && stack.isEmpty()) {
            // 拖走 / Shift 点击走的也是这条路
            taken.add(previous.copy());
        }
        GoldenTreasuryItem.setStored(treasury, slot, stack);
    }

    @Override
    public void setChanged() {
    }

    @Override
    public boolean stillValid(Player player) {
        return treasury.isEmpty() || TreasuryApi.equipped(player);
    }

    @Override
    public void clearContent() {
        GoldenTreasuryItem.store(treasury, List.of());
    }
}
