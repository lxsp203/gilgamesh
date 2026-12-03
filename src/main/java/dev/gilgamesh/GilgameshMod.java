package dev.gilgamesh;

import dev.gilgamesh.entity.ModEntities;
import dev.gilgamesh.item.ModItems;
import dev.gilgamesh.menu.ModMenus;
import dev.gilgamesh.network.ModNetwork;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(GilgameshMod.ID)
public final class GilgameshMod {
    public static final String ID = "gilgamesh";

    public GilgameshMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ModItems.ITEMS.register(bus);
        ModItems.TABS.register(bus);
        ModEntities.ENTITIES.register(bus);
        ModMenus.MENUS.register(bus);
        ModNetwork.register();
    }
}
