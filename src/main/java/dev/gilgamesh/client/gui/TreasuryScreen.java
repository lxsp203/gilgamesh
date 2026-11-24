package dev.gilgamesh.client.gui;

import dev.gilgamesh.menu.TreasuryMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * 王之财宝的界面。
 *
 * <p>没有贴图，全部用 {@link GuiGraphics#fill} 现画：
 * 深色渐变底 → 双层金边 → 四角装饰 → 宝库格子的行/列分隔线 → 与背包之间的金色分隔条。
 *
 * <p>格子坐标必须和 {@link TreasuryMenu} 里注册的 slot 位置一致：
 * 宝库 6×9 从 (8, 20) 起、步长 18；背包三行从 (8, 146)；快捷栏 (8, 204)。
 */
public class TreasuryScreen extends AbstractContainerScreen<TreasuryMenu> {
    private static final int PANEL_TOP = 0xF0100C08;
    private static final int PANEL_BOTTOM = 0xF01A1408;
    private static final int BORDER_OUTER = 0xFF2A1E08;
    private static final int BORDER_GOLD = 0xFFC9A227;
    private static final int BORDER_GOLD_DIM = 0x80C9A227;
    private static final int GRID_LINE = 0x33D9B34A;
    private static final int GRID_CELL = 0x26000000;
    private static final int TITLE_GOLD = 0xFFE8C860;
    private static final int LABEL_GREY = 0xFFB9B2A4;

    /** 宝库格子：与 TreasuryMenu 保持一致。 */
    private static final int GRID_X = 8;
    private static final int GRID_Y = 20;
    private static final int CELL = 18;
    private static final int GRID_COLS = 9;
    private static final int GRID_ROWS = 6;

    public TreasuryScreen(TreasuryMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 224;
        this.inventoryLabelY = 136;
        this.titleLabelY = 6;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 不要在这里再调 renderBackground：父类 render 已经调过一次，重复会叠成黑屏。
        super.render(graphics, mouseX, mouseY, partialTick);

        // 悬停槽位的外发光：两层由外向内递亮的金色描边
        if (hoveredSlot != null && hoveredSlot.hasItem()) {
            int x = leftPos + hoveredSlot.x;
            int y = topPos + hoveredSlot.y;
            graphics.fill(x - 3, y - 3, x + 19, y + 19, 0x22FFC24A);
            graphics.fill(x - 1, y - 1, x + 17, y + 17, 0x55FFD070);
            graphics.fill(x, y, x + 16, y + 16, 0x22FFE8A0);
        }

        renderTooltip(graphics, mouseX, mouseY);
    }

    /**
     * 悬停槽位时补充说明。
     *
     * <p>伤害是「宝库里所有武器攻击力之和 ÷ 5」，每一发都一样，
     * 所以这里只显示这件武器对总量的贡献，而不是它自己的单发伤害。
     */
    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (hoveredSlot != null && hoveredSlot.hasItem()) {
            net.minecraft.world.item.ItemStack stack = hoveredSlot.getItem();
            java.util.List<Component> lines =
                    new java.util.ArrayList<>(getTooltipFromItem(this.minecraft, stack));

            if (dev.gilgamesh.item.GoldenTreasuryItem.isWeapon(stack)) {
                float own = dev.gilgamesh.item.GoldenTreasuryItem.attackDamage(stack);
                lines.add(Component.literal(String.format("攻击力 %.1f（计入总量）", own))
                        .withStyle(net.minecraft.ChatFormatting.GOLD));
            } else if (dev.gilgamesh.item.GoldenTreasuryItem.isEnkidu(stack)) {
                lines.add(Component.literal("按 X 释放天之锁")
                        .withStyle(net.minecraft.ChatFormatting.AQUA));
            }

            graphics.renderTooltip(this.font, lines, java.util.Optional.empty(), mouseX, mouseY);
            return;
        }
        super.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = leftPos;
        int top = topPos;
        int right = left + imageWidth;
        int bottom = top + imageHeight;

        // 外投影
        graphics.fill(left - 4, top - 4, right + 4, bottom + 4, 0x66000000);

        // 深色底：三段近似竖直渐变
        graphics.fill(left, top, right, top + imageHeight / 3, PANEL_TOP);
        graphics.fill(left, top + imageHeight / 3, right, top + imageHeight * 2 / 3, 0xF0161009);
        graphics.fill(left, top + imageHeight * 2 / 3, right, bottom, PANEL_BOTTOM);

        // 双层边框
        graphics.fill(left - 1, top - 1, right + 1, bottom + 1, BORDER_OUTER);
        graphics.fill(left, top, right, top + 1, BORDER_GOLD);
        graphics.fill(left, bottom - 1, right, bottom, BORDER_GOLD);
        graphics.fill(left, top, left + 1, bottom, BORDER_GOLD);
        graphics.fill(right - 1, top, right, bottom, BORDER_GOLD);

        // 四角装饰：内外两层直角
        corner(graphics, left + 2, top + 2, 1, 1);
        corner(graphics, right - 3, top + 2, -1, 1);
        corner(graphics, left + 2, bottom - 3, 1, -1);
        corner(graphics, right - 3, bottom - 3, -1, -1);

        // 标题下的金色细线
        graphics.fill(left + 6, top + 16, right - 6, top + 17, BORDER_GOLD_DIM);

        drawSlotGrid(graphics, left + GRID_X, top + GRID_Y, GRID_COLS, GRID_ROWS);

        // 宝库与背包之间的分隔条（双线 + 中间一颗菱形点缀）
        int splitY = top + 132;
        graphics.fill(left + 6, splitY, right - 6, splitY + 1, BORDER_GOLD_DIM);
        graphics.fill(left + 6, splitY + 2, right - 6, splitY + 3, 0x33C9A227);
        graphics.fill(left + imageWidth / 2 - 2, splitY + 1, left + imageWidth / 2 + 2, splitY + 3, BORDER_GOLD);

        // 背包格子（略淡，避免抢主体视线）
        drawSlotGrid(graphics, left + 8, top + 146, 9, 3, 0x1AFFFFFF, 0x1AD9B34A);
        drawSlotGrid(graphics, left + 8, top + 204, 9, 1, 0x1AFFFFFF, 0x1AD9B34A);

        // 最后再叠光晕：必须画在面板之上，否则被底色盖住（之前就是画在面板之前的）
        glow(graphics, left, top, right, bottom);
    }

    /**
     * 画一组格子：每格一块淡底 + 每格一圈 1 像素线。
     *
     * <p>行与行之间的横线就是靠这圈线连起来形成的，比单独画 5 条长线更均匀，
     * 而且不会因为某一行少一个格子而断掉。
     */
    private void drawSlotGrid(GuiGraphics graphics, int x0, int y0, int cols, int rows) {
        drawSlotGrid(graphics, x0, y0, cols, rows, GRID_CELL, GRID_LINE);
    }

    private void drawSlotGrid(GuiGraphics graphics, int x0, int y0, int cols, int rows,
                              int cellColor, int lineColor) {
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                int x = x0 + col * CELL;
                int y = y0 + row * CELL;
                graphics.fill(x, y, x + CELL, y + CELL, cellColor);
            }
        }
        // 横线：rows+1 条，贯穿整行
        for (int row = 0; row <= rows; row++) {
            int y = y0 + row * CELL;
            graphics.fill(x0, y, x0 + cols * CELL, y + 1, lineColor);
        }
        // 竖线：cols+1 条
        for (int col = 0; col <= cols; col++) {
            int x = x0 + col * CELL;
            graphics.fill(x, y0, x + 1, y0 + rows * CELL, lineColor);
        }
    }

    /** 一角的三像素直角装饰，dx/dy 决定朝内方向。 */
    private static void corner(GuiGraphics graphics, int x, int y, int dx, int dy) {
        int len = 7;
        graphics.fill(x, y, x + dx * len, y + dy, BORDER_GOLD);
        graphics.fill(x, y, x + dx, y + dy * len, BORDER_GOLD);
        graphics.fill(x + dx, y + dy, x + dx * (len - 3), y + dy * 2, BORDER_GOLD_DIM);
        graphics.fill(x + dx, y + dy, x + dx * 2, y + dy * (len - 3), BORDER_GOLD_DIM);
    }

    /** 面板内外的一圈金色光晕：多层半透明矩形叠加，亮度随时间轻微呼吸。 */
    private static void glow(GuiGraphics graphics, int left, int top, int right, int bottom) {
        float pulse = 0.72F + 0.28F * (float) Math.sin(net.minecraft.Util.getMillis() / 900.0D);

        // 面板外：由外向内 12 层，最内层到 0x42（约 26%），比上一版收敛很多
        int rings = 12;
        for (int i = rings; i >= 1; i--) {
            float k = 1.0F - (i - 1) / (float) rings;
            int a = (int) (0x42 * pulse * k * k * k);
            if (a <= 0) continue;
            graphics.fill(left - i, top - i, right + i, bottom + i, (a << 24) | 0xFFB84A);
        }

        // 面板内：沿四边一层很淡的内发光
        int inner = (int) (0x1C * pulse);
        for (int i = 1; i <= 5; i++) {
            int a = inner / i;
            graphics.fill(left + i, top + i, right - i, top + i + 1, (a << 24) | 0xFFD070);
            graphics.fill(left + i, bottom - i - 1, right - i, bottom - i, (a << 24) | 0xFFD070);
            graphics.fill(left + i, top + i, left + i + 1, bottom - i, (a << 24) | 0xFFD070);
            graphics.fill(right - i - 1, top + i, right - i, bottom - i, (a << 24) | 0xFFD070);
        }

        // 贴边框的灯带
        int edge = (int) (0x52 * pulse);
        graphics.fill(left - 1, top - 1, right + 1, top + 1, (edge << 24) | 0xFFE8A0);
        graphics.fill(left - 1, bottom - 1, right + 1, bottom + 1, (edge << 24) | 0xFFE8A0);
        graphics.fill(left - 1, top, left + 1, bottom, (edge << 24) | 0xFFE8A0);
        graphics.fill(right - 1, top, right + 1, bottom, (edge << 24) | 0xFFE8A0);

        // 标题区背后的暖光
        int warm = (int) (0x22 * pulse);
        for (int i = 5; i >= 1; i--) {
            graphics.fill(left + 6 - i, top + 2 - i, right - 6 + i, top + 20 + i, (warm / i) << 24 | 0xFFD98A);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, TITLE_GOLD, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL_GREY, false);

        // 总量伤害：所有武器攻击力之和 ÷ 5 = 每一发的固定伤害
        float total = 0.0F;
        for (int i = 0; i < dev.gilgamesh.item.GoldenTreasuryItem.CAPACITY; i++) {
            net.minecraft.world.item.ItemStack stack = menu.getSlot(i).getItem();
            if (dev.gilgamesh.item.GoldenTreasuryItem.isWeapon(stack)) {
                total += dev.gilgamesh.item.GoldenTreasuryItem.attackDamage(stack);
            }
        }
        float perShot = dev.gilgamesh.core.WeaponDamage.simulate(total);
        String text = String.format("总攻击 %.1f → 每发 %.1f", total, perShot);
        int width = font.width(text);
        graphics.drawString(font, text, imageWidth - 8 - width, titleLabelY + 10, 0xFFC9A227, false);
    }
}
