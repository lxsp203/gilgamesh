package dev.gilgamesh.network;

import dev.gilgamesh.server.VolleyService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 切换发射模式。 */
public record ToggleFireModePacket() {

    public static void encode(ToggleFireModePacket packet, FriendlyByteBuf buffer) {
    }

    public static ToggleFireModePacket decode(FriendlyByteBuf buffer) {
        return new ToggleFireModePacket();
    }

    public static void handle(ToggleFireModePacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> VolleyService.toggleFireMode(player));
        }
        context.setPacketHandled(true);
    }
}
