package dev.gilgamesh.network;

import dev.gilgamesh.client.render.TakeOutAnimation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：这次关界面时从宝库里拿走了武器。
 *
 * <p>只带**最后拿走的那一把**（客户端只演这一把），外加一个总数用于日志。
 * 「最后拿走」由 {@code TreasuryContainer} 按清空顺序记录，不靠背包排列顺序猜。
 */
public record TreasuryTakeOutPacket(ItemStack primary, int total) {

    public static void encode(TreasuryTakeOutPacket packet, FriendlyByteBuf buffer) {
        CompoundTag tag = new CompoundTag();
        packet.primary.save(tag);
        buffer.writeNbt(tag);
        buffer.writeVarInt(packet.total);
    }

    public static TreasuryTakeOutPacket decode(FriendlyByteBuf buffer) {
        CompoundTag tag = buffer.readNbt();
        ItemStack stack = tag == null ? ItemStack.EMPTY : ItemStack.of(tag);
        return new TreasuryTakeOutPacket(stack, buffer.readVarInt());
    }

    public static void handle(TreasuryTakeOutPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> TakeOutAnimation.start(packet.primary, packet.total)));
        context.setPacketHandled(true);
    }
}
