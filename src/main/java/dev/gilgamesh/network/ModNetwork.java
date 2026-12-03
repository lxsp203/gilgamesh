package dev.gilgamesh.network;

import dev.gilgamesh.GilgameshVfx;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

/** 客户端到服务端的三个动作：切发射模式、开宝库、开火。 */
public final class ModNetwork {
    private static final String VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(GilgameshVfx.ID, "main"),
            () -> VERSION, VERSION::equals, VERSION::equals);

    private ModNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, ToggleFireModePacket.class,
                ToggleFireModePacket::encode, ToggleFireModePacket::decode, ToggleFireModePacket::handle);
        CHANNEL.registerMessage(id++, OpenTreasuryPacket.class,
                OpenTreasuryPacket::encode, OpenTreasuryPacket::decode, OpenTreasuryPacket::handle);
        CHANNEL.registerMessage(id++, VolleyPacket.class,
                VolleyPacket::encode, VolleyPacket::decode, VolleyPacket::handle);
        CHANNEL.registerMessage(id++, TapGatesPacket.class,
                TapGatesPacket::encode, TapGatesPacket::decode, TapGatesPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, EquipTreasuryPacket.class,
                EquipTreasuryPacket::encode, EquipTreasuryPacket::decode, EquipTreasuryPacket::handle);
        CHANNEL.registerMessage(id++, ChainCastPacket.class,
                ChainCastPacket::encode, ChainCastPacket::decode, ChainCastPacket::handle);
        CHANNEL.registerMessage(id++, ChainPacket.class,
                ChainPacket::encode, ChainPacket::decode, ChainPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, TreasuryTakeOutPacket.class,
                TreasuryTakeOutPacket::encode, TreasuryTakeOutPacket::decode, TreasuryTakeOutPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }
}
