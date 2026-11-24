package dev.gilgamesh.network;

import dev.gilgamesh.server.EquipService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 绕过 Curios 界面，直接把主手的王之财宝装进第一个能放的槽位。 */
public record EquipTreasuryPacket() {

    public static void encode(EquipTreasuryPacket packet, FriendlyByteBuf buffer) {
    }

    public static EquipTreasuryPacket decode(FriendlyByteBuf buffer) {
        return new EquipTreasuryPacket();
    }

    public static void handle(EquipTreasuryPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> EquipService.equip(player));
        }
        context.setPacketHandled(true);
    }
}
