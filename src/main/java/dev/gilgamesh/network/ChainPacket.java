package dev.gilgamesh.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 天之锁：服务端通知客户端「从 from 射向 to，持续 ticks 刻」。
 *
 * <p>纯视觉包。{@code centre} 是束缚中心（目标身体中心），客户端在这一点画
 * 发光的金色涡旋 —— 表示空间被打穿、锁链在此交汇。
 */
public record ChainPacket(Vec3 from, Vec3 to, Vec3 centre, int ticks) {

    public static void encode(ChainPacket packet, FriendlyByteBuf buffer) {
        buffer.writeDouble(packet.from.x);
        buffer.writeDouble(packet.from.y);
        buffer.writeDouble(packet.from.z);
        buffer.writeDouble(packet.to.x);
        buffer.writeDouble(packet.to.y);
        buffer.writeDouble(packet.to.z);
        buffer.writeDouble(packet.centre.x);
        buffer.writeDouble(packet.centre.y);
        buffer.writeDouble(packet.centre.z);
        buffer.writeVarInt(packet.ticks);
    }

    public static ChainPacket decode(FriendlyByteBuf buffer) {
        Vec3 from = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        Vec3 to = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        Vec3 centre = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        int ticks = buffer.readVarInt();
        return new ChainPacket(from, to, centre, ticks);
    }

    public static void handle(ChainPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> dev.gilgamesh.client.render.ChainClient.add(
                        packet.from, packet.to, packet.centre, packet.ticks)));
        context.setPacketHandled(true);
    }
}
