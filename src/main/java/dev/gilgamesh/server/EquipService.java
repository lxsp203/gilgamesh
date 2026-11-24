package dev.gilgamesh.server;

import dev.gilgamesh.item.GoldenTreasuryItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** 直接把主手的饰品塞进 Curios 槽位，不依赖 Curios 自己的界面。 */
public final class EquipService {
    private EquipService() {
    }

    public static void equip(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof GoldenTreasuryItem)) return;

        AtomicBoolean equipped = new AtomicBoolean(false);
        CuriosApi.getCuriosInventory(player).ifPresent(handler -> {
            for (Map.Entry<String, ?> entry : handler.getCurios().entrySet()) {
                var stacksHandler = handler.getStacksHandler(entry.getKey()).orElse(null);
                if (stacksHandler == null) continue;
                IDynamicStackHandler stacks = stacksHandler.getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    if (!stacks.getStackInSlot(i).isEmpty()) continue;
                    stacks.setStackInSlot(i, held.copyWithCount(1));
                    held.shrink(1);
                    equipped.set(true);
                    player.displayClientMessage(Component.literal("已装入 " + entry.getKey() + " 槽"), false);
                    return;
                }
            }
        });

        if (!equipped.get()) {
            player.displayClientMessage(Component.literal("没有可用的饰品槽位"), false);
        }
    }
}
