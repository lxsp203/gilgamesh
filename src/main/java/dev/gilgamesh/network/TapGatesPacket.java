package dev.gilgamesh.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端通知客户端：在这几个位置临时开门（轻点齐射的那 32 扇）。
 *
 * <p>{@code centre} 是这圈门的球心（也就是被围杀的生物）。客户端据此把每扇门
 * 的法线朝向球心 —— 门是冲着猎物开的，不是冲着玩家。
 */
public record TapGatesPacket(List<Vec3> positions, Vec3 centre, int ticks) {

    public static void encode(TapGatesPacket packet, FriendlyByteBuf buffer) {
        buffer.writeDouble(packet.centre.x);
        buffer.writeDouble(packet.centre.y);
        buffer.writeDouble(packet.centre.z);
        buffer.writeVarInt(packet.ticks);
        buffer.writeVarInt(packet.positions.size());
        for (Vec3 position : packet.positions) {
            buffer.writeDouble(position.x);
            buffer.writeDouble(position.y);
            buffer.writeDouble(position.z);
        }
    }

    public static TapGatesPacket decode(FriendlyByteBuf buffer) {
        Vec3 centre = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        int ticks = buffer.readVarInt();
        int size = buffer.readVarInt();
        List<Vec3> positions = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            positions.add(new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()));
        }
        return new TapGatesPacket(positions, centre, ticks);
    }

    public static void handle(TapGatesPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> dev.gilgamesh.client.gate.GateRenderer.addMany(
                        packet.positions, packet.centre, packet.ticks * 50L)));
        context.setPacketHandled(true);
    }
}
