package dev.gilgamesh.menu;

import dev.gilgamesh.item.GoldenTreasuryItem;
import dev.gilgamesh.item.TreasuryApi;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** 宝库界面：6 行共 54 格，只接受武器。 */
public class TreasuryMenu extends AbstractContainerMenu {
    private static final int TREASURY_ROWS = 6;
    private static final int TREASURY_SLOTS = TREASURY_ROWS * 9;

    private final ItemStack treasury;
    private final Container container;

    /** 客户端构造函数：内容由服务端同步，容器只是占位。 */
    public TreasuryMenu(int id, Inventory inventory) {
        this(id, inventory, ItemStack.EMPTY);
    }

    public TreasuryMenu(int id, Inventory inventory, ItemStack treasury) {
        super(ModMenus.TREASURY.get(), id);
        this.treasury = treasury;
        this.container = treasury.isEmpty() ? new SimpleContainer(TREASURY_SLOTS) : new TreasuryContainer(treasury);

        for (int row = 0; row < TREASURY_ROWS; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new WeaponSlot(container, row * 9 + col, 8 + col * 18, 20 + row * 18));
            }
        }

        // 背包三行从 y=146 开始：宝库格子在 126 结束，中间留 20 像素给分隔线和标题
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 146 + row * 18));
            }
        }

        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, 204));
        }
    }

    public static int treasurySlots() {
        return TREASURY_SLOTS;
    }

    @Override
    public boolean stillValid(Player player) {
        return treasury.isEmpty() || TreasuryApi.equipped(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();

        if (index < TREASURY_SLOTS) {
            if (!moveItemStackTo(stack, TREASURY_SLOTS, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            if (!GoldenTreasuryItem.isStorable(stack)) return ItemStack.EMPTY;
            if (!moveItemStackTo(stack, 0, TREASURY_SLOTS, false)) return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();

        return original;
    }

    private static final class WeaponSlot extends Slot {
        WeaponSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            // 武器，或者天之锁这类宝具
            return GoldenTreasuryItem.isStorable(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }
}
