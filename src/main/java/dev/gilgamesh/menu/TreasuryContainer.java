package dev.gilgamesh.menu;

import dev.gilgamesh.item.GoldenTreasuryItem;
import dev.gilgamesh.item.TreasuryApi;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** 把饰品 NBT 包装成 {@link Container}，给菜单用。 */
public class TreasuryContainer implements Container {
    private final ItemStack treasury;

    public TreasuryContainer(ItemStack treasury) {
        this.treasury = treasury;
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
        GoldenTreasuryItem.setStored(treasury, slot, ItemStack.EMPTY);
        return current;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return removeItem(slot, 1);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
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
