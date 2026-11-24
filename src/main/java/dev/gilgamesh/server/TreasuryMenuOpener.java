package dev.gilgamesh.server;

import dev.gilgamesh.item.TreasuryApi;
import dev.gilgamesh.menu.TreasuryMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;

/** 打开宝库界面。 */
public final class TreasuryMenuOpener {
    private TreasuryMenuOpener() {
    }

    public static void open(ServerPlayer player) {
        ItemStack treasury = TreasuryApi.find(player);
        org.slf4j.LoggerFactory.getLogger("gilgamesh").info(
                "treasury open: empty={} stored={} tag={}",
                treasury.isEmpty(),
                treasury.isEmpty() ? -1 : dev.gilgamesh.item.GoldenTreasuryItem.storedCount(treasury),
                treasury.getTag() != null);
        if (treasury.isEmpty()) return;
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, ignored) -> new TreasuryMenu(id, inventory, treasury),
                Component.translatable("gui.gilgamesh.treasury")));
    }
}
