package net.createteleporters;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.capabilities.EntityCapability;
import net.neoforged.fml.util.thread.SidedThreadGroups;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModList;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.IEventBus;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.Tuple;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;

import net.createteleporters.network.RenameDestination;
import net.createteleporters.network.CreateteleportersModVariables;
import net.createteleporters.init.CreateteleportersModTabs;
import net.createteleporters.init.CreateteleportersModMenus;
import net.createteleporters.init.CreateteleportersModItems;
import net.createteleporters.init.CreateteleportersModFluids;
import net.createteleporters.init.CreateteleportersModFluidTypes;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.init.CreateteleportersModBlockEntities;
import net.createteleporters.integration.SableAeronauticsIntegration;
import net.createteleporters.integration.CustomPortalDisplaySources;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsServerHandler;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.Collection;
import java.util.ArrayList;

@Mod("createteleporters")
public class CreateteleportersMod {
	public static final Logger LOGGER = LogManager.getLogger(CreateteleportersMod.class);
	public static final String MODID = "createteleporters";

	public CreateteleportersMod(IEventBus modEventBus) {
		
		
		NeoForge.EVENT_BUS.register(this);
		modEventBus.addListener(this::registerNetworking);

		CreateteleportersModBlocks.REGISTRY.register(modEventBus);
		CreateteleportersModBlockEntities.REGISTRY.register(modEventBus);
		CustomPortalDisplaySources.register(modEventBus);
		CreateteleportersModItems.REGISTRY.register(modEventBus);
		net.createteleporters.rift.RiftEntity.TYPES.register(modEventBus);
		net.createteleporters.init.RiftSounds.SOUNDS.register(modEventBus);

		CreateteleportersModTabs.REGISTRY.register(modEventBus);
		CreateteleportersModVariables.ATTACHMENT_TYPES.register(modEventBus);

		CreateteleportersModMenus.REGISTRY.register(modEventBus);

		CreateteleportersModFluids.REGISTRY.register(modEventBus);
		CreateteleportersModFluidTypes.REGISTRY.register(modEventBus);

		
		
	}

	
	
	private static boolean networkingRegistered = false;
	private static final Map<CustomPacketPayload.Type<?>, NetworkMessage<?>> MESSAGES = new HashMap<>();

	private record NetworkMessage<T extends CustomPacketPayload>(StreamCodec<? extends FriendlyByteBuf, T> reader, IPayloadHandler<T> handler) {
	}

	public static <T extends CustomPacketPayload> void addNetworkMessage(CustomPacketPayload.Type<T> id, StreamCodec<? extends FriendlyByteBuf, T> reader, IPayloadHandler<T> handler) {
		if (networkingRegistered)
			throw new IllegalStateException("Cannot register new network messages after networking has been registered");
		MESSAGES.put(id, new NetworkMessage<>(reader, handler));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private void registerNetworking(final RegisterPayloadHandlersEvent event) {
		final PayloadRegistrar registrar = event.registrar(MODID);
		registrar.playToServer(RenameDestination.TYPE, RenameDestination.CODEC, RenameDestination::handle);
		net.createteleporters.network.WarpPackets.register(registrar);
		MESSAGES.forEach((id, networkMessage) -> registrar.playBidirectional(id, ((NetworkMessage) networkMessage).reader(), ((NetworkMessage) networkMessage).handler()));
		networkingRegistered = true;
	}

	private static final Collection<Tuple<Runnable, Integer>> workQueue = new ConcurrentLinkedQueue<>();

	public static void queueServerWork(int tick, Runnable action) {
		if (Thread.currentThread().getThreadGroup() == SidedThreadGroups.SERVER)
			workQueue.add(new Tuple<>(action, tick));
	}

	@SubscribeEvent
	public void prepareMountedPortals(ServerTickEvent.Pre event) {
		net.createteleporters.integration.AeronauticsPortalIntegration.tick(event.getServer());
	}

	@SubscribeEvent
	public void trackMountedPortal(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
		net.createteleporters.integration.AeronauticsPortalIntegration.track(event.getEntity());
	}

	@SubscribeEvent
	public void tick(ServerTickEvent.Post event) {
		List<Tuple<Runnable, Integer>> actions = new ArrayList<>();
		workQueue.forEach(work -> {
			work.setB(work.getB() - 1);
			if (work.getB() == 0)
				actions.add(work);
		});
		actions.forEach(e -> e.getA().run());
		workQueue.removeAll(actions);
	}

	@SubscribeEvent
	public void serverStopping(ServerStoppingEvent event) {
		net.createteleporters.integration.AeronauticsPortalIntegration.stop();
		Create.RAILWAYS.trains.values().forEach(train -> train.carriages.forEach(carriage ->
			carriage.forEachPresentEntity(entity -> {
				if (!(entity instanceof CarriageContraptionEntity carriageEntity)) return;
				var controlling = carriageEntity.getControllingPlayer();
				if (controlling.isPresent()) {
					ControlsServerHandler.receivedInputs.get(carriageEntity.level()).remove(controlling.get());
					carriageEntity.setControllingPlayer(null);
				}
				for (Player passenger : carriageEntity.getPassengers().stream().filter(Player.class::isInstance).map(Player.class::cast).toList()) {
					ControlsServerHandler.receivedInputs.get(carriageEntity.level()).remove(passenger.getUUID());
					passenger.stopRiding();
					SableAeronauticsIntegration.detachEntity(passenger);
				}
			}))); 
	}

	public static class CuriosApiHelper {
		private static final EntityCapability<IItemHandler, Void> CURIOS_INVENTORY = EntityCapability.createVoid(ResourceLocation.fromNamespaceAndPath("curios", "item_handler"), IItemHandler.class);

		public static IItemHandler getCuriosInventory(Player player) {
			if (ModList.get().isLoaded("curios")) {
				return player.getCapability(CURIOS_INVENTORY);
			}
			return null;
		}

		public static boolean isCurioItem(ItemStack itemstack) {
			return BuiltInRegistries.ITEM.getTagNames().filter(tagKey -> tagKey.location().getNamespace().equals("curios")).anyMatch(itemstack::is);
		}
	}
}
