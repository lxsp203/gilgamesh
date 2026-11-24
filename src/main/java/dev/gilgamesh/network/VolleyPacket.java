package dev.gilgamesh.network;

import dev.gilgamesh.server.VolleyService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 开火指令。
 *
 * <p>action: 0 = 开始长按，1 = 结束长按，2 = 轻点。
 * target: 轻点时准星指向的实体 id，没有则为 -1。
 */
public record VolleyPacket(byte action, int target) {
    public static final byte START_HOLD = 0;
    public static final byte STOP_HOLD = 1;
    public static final byte TAP = 2;

    public static void encode(VolleyPacket packet, FriendlyByteBuf buffer) {
        buffer.writeByte(packet.action);
        buffer.writeVarInt(packet.target);
    }

    public static VolleyPacket decode(FriendlyByteBuf buffer) {
        return new VolleyPacket(buffer.readByte(), buffer.readVarInt());
    }

    public static void handle(VolleyPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> VolleyService.handle(player, packet.action, packet.target));
        }
        context.setPacketHandled(true);
    }
}
