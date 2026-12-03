package dev.gilgamesh.menu;

import dev.gilgamesh.item.GoldenTreasuryItem;
import dev.gilgamesh.item.TreasuryApi;
import dev.gilgamesh.network.ModNetwork;
import dev.gilgamesh.network.TreasuryTakeOutPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.PacketDistributor;

/** 宝库界面：竖排武器架，6 列 × 9 行 = 54 格，只接受武器。 */
public class TreasuryMenu extends AbstractContainerMenu {
    /** 竖排：6 列 × 9 行（面板贴屏幕左缘，所以是高的、窄的）。 */
    public static final int TREASURY_COLS = 6;
    public static final int TREASURY_ROWS = 9;
    public static final int TREASURY_SLOTS = TREASURY_COLS * TREASURY_ROWS;
    /** 武器架原点 / 步长（像素）。 */
    public static final int RACK_X = 8;
    public static final int RACK_Y = 18;
    public static final int RACK_STEP = 18;
    /** 主背包（27 格）挪到屏幕外：只保留 Shift 点击的目标用途。 */
    public static final int INV_X = -10000;
    public static final int INV_Y = -10000;
    /**
     * 快捷栏（9 格）：挂在面板正下方，**必须可见** —— 否则从架子里拖出来的武器无处安放。
     * x 为负值是故意的：让 162 宽的快捷栏在 124 宽的面板下居中。
     */
    public static final int HB_X = -19;
    public static final int HB_Y = 196;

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
            for (int col = 0; col < TREASURY_COLS; col++) {
                addSlot(new WeaponSlot(container, row * TREASURY_COLS + col,
                        RACK_X + col * RACK_STEP, RACK_Y + row * RACK_STEP));
            }
        }

        // 背包三行 + 快捷栏：放在武器架右侧
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9,
                        INV_X + col * RACK_STEP, INV_Y + row * RACK_STEP));
            }
        }

        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, HB_X + col * RACK_STEP, HB_Y));
        }
    }

    public static int treasurySlots() {
        return TREASURY_SLOTS;
    }

    /**
     * 界面关闭。
     *
     * <p><b>不再发包</b>：取物表现已经改成**状态驱动**（见 {@code TakeOutAnimation}）——
     * 打开界面就有门、拖着武器就从门里升出来，不再依赖"关界面时补一段动画"。
     */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        if (!(container instanceof TreasuryContainer treasuryContainer)) return;
        org.slf4j.LoggerFactory.getLogger("gilgamesh").info(
                "treasury closed: {} item(s) were taken", treasuryContainer.takenCount());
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
