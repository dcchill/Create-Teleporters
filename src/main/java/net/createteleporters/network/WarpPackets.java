package net.createteleporters.network;

import java.util.UUID;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.client.WarpHud;
import net.createteleporters.rift.WarpDrive;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class WarpPackets {
	public enum State { OFF, READY, NO_STATION, BUSY, TOO_CLOSE, FUEL, LOADING, BLOCKED, CHANGED, ARRIVING }

	public record Request(UUID train, UUID station) implements CustomPacketPayload {
		static final Type<Request> TYPE = new Type<>(id("warp_request"));
		@Override public Type<Request> type() { return TYPE; }
	}

	public record Status(UUID train, UUID station, String name, State state, int cost) implements CustomPacketPayload {
		static final Type<Status> TYPE = new Type<>(id("warp_status"));
		@Override public Type<Status> type() { return TYPE; }
	}

	// Sent before Create's next wheel update so existing observers skip interpolation.
	public record Jump(UUID train, boolean rider) implements CustomPacketPayload {
		static final Type<Jump> TYPE = new Type<>(id("warp_jump"));
		@Override public Type<Jump> type() { return TYPE; }
	}

	private static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(CreateteleportersMod.MODID, path);
	}

	public static void register(PayloadRegistrar registrar) {
		registrar.playToServer(Request.TYPE, StreamCodec.<RegistryFriendlyByteBuf, Request>of(
			(b, m) -> { b.writeUUID(m.train); b.writeUUID(m.station); },
			b -> new Request(b.readUUID(), b.readUUID())),
			(m, ctx) -> ctx.enqueueWork(() -> WarpDrive.request((ServerPlayer)ctx.player(), m)));
		registrar.playToClient(Status.TYPE, StreamCodec.<RegistryFriendlyByteBuf, Status>of(
			(b, m) -> {
				b.writeUUID(m.train); b.writeUUID(m.station); b.writeUtf(m.name); b.writeEnum(m.state); b.writeVarInt(m.cost);
			}, b -> new Status(b.readUUID(), b.readUUID(), b.readUtf(), b.readEnum(State.class), b.readVarInt())),
			(m, ctx) -> ctx.enqueueWork(() -> WarpHud.status(m)));
		registrar.playToClient(Jump.TYPE, StreamCodec.<RegistryFriendlyByteBuf, Jump>of(
			(b, m) -> { b.writeUUID(m.train); b.writeBoolean(m.rider); },
			b -> new Jump(b.readUUID(), b.readBoolean())),
			(m, ctx) -> ctx.enqueueWork(() -> WarpHud.jump(m)));
	}

	private WarpPackets() {}
}
