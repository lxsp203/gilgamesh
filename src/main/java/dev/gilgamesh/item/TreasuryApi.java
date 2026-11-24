package dev.gilgamesh.item;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotResult;

/** 从实体身上找王之财宝饰品。客户端与服务端都能用（Curios 会把饰品同步给客户端）。 */
public final class TreasuryApi {
    private TreasuryApi() {
    }

    public static ItemStack find(LivingEntity entity) {
        if (entity == null) return ItemStack.EMPTY;
        return CuriosApi.getCuriosInventory(entity)
                .resolve()
                .flatMap(handler -> handler.findFirstCurio(ModItems.GOLDEN_TREASURY.get()))
                .map(SlotResult::stack)
                .filter(stack -> !stack.isEmpty())
                .orElse(ItemStack.EMPTY);
    }

    public static boolean equipped(LivingEntity entity) {
        return !find(entity).isEmpty();
    }
}
