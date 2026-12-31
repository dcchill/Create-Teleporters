package net.createteleporters.network;

import net.createteleporters.CreateteleportersMod;
import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.createteleporters.world.inventory.QuantumDialerMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record RenameDestination(int menuId, int stateId, int slot, String name) implements CustomPacketPayload {
    public static final Type<RenameDestination> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(CreateteleportersMod.MODID, "rename_destination"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RenameDestination> CODEC = StreamCodec.of(
        (buffer, message) -> {
            buffer.writeVarInt(message.menuId);
            buffer.writeVarInt(message.stateId);
            buffer.writeByte(message.slot);
            buffer.writeUtf(message.name, QuantumDialerBlockEntity.MAX_NAME_LENGTH);
        },
        buffer -> new RenameDestination(buffer.readVarInt(), buffer.readVarInt(), buffer.readUnsignedByte(),
            buffer.readUtf(QuantumDialerBlockEntity.MAX_NAME_LENGTH)));

    @Override public Type<RenameDestination> type() { return TYPE; }

    public void handle(IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            if (player.containerMenu instanceof QuantumDialerMenu menu && menu.containerId == menuId)
                menu.rename(player, slot, stateId, name);
        });
    }
}
