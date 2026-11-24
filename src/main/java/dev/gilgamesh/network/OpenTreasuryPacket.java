package dev.gilgamesh.network;

import dev.gilgamesh.server.TreasuryMenuOpener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 请求打开宝库界面。服务端会先确认饰品在身上。 */
public record OpenTreasuryPacket() {

    public static void encode(OpenTreasuryPacket packet, FriendlyByteBuf buffer) {
    }

    public static OpenTreasuryPacket decode(FriendlyByteBuf buffer) {
        return new OpenTreasuryPacket();
    }

    public static void handle(OpenTreasuryPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> TreasuryMenuOpener.open(player));
        }
        context.setPacketHandled(true);
    }
}
