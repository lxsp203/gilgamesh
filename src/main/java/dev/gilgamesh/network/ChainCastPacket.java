package dev.gilgamesh.network;

import dev.gilgamesh.server.ChainService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客户端请求释放天之锁。 */
public record ChainCastPacket() {

    public static void encode(ChainCastPacket packet, FriendlyByteBuf buffer) {
    }

    public static ChainCastPacket decode(FriendlyByteBuf buffer) {
        return new ChainCastPacket();
    }

    public static void handle(ChainCastPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> ChainService.cast(player));
        }
        context.setPacketHandled(true);
    }
}
