package dev.gilgamesh.item;

import dev.gilgamesh.GilgameshMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, GilgameshMod.ID);

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, GilgameshMod.ID);

    public static final RegistryObject<Item> GOLDEN_TREASURY = ITEMS.register("golden_treasury",
            () -> new GoldenTreasuryItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    /** 天之锁：不是武器，必须存进王之财宝才能按 X 释放。 */
    public static final RegistryObject<Item> ENKIDU = ITEMS.register("enkidu",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.gilgamesh")
                            .withStyle(ChatFormatting.GOLD))
                    .icon(() -> new ItemStack(GOLDEN_TREASURY.get()))
                    .displayItems((params, output) -> {
                        output.accept(GOLDEN_TREASURY.get());
                        output.accept(ENKIDU.get());
                    })
                    .build());

    private ModItems() {
    }
}
