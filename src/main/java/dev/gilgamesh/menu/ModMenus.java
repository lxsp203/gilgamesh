package dev.gilgamesh.menu;

import dev.gilgamesh.GilgameshVfx;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, GilgameshVfx.ID);

    public static final RegistryObject<MenuType<TreasuryMenu>> TREASURY =
            MENUS.register("treasury", () -> new MenuType<>(TreasuryMenu::new, FeatureFlags.DEFAULT_FLAGS));

    private ModMenus() {
    }
}
