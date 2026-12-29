package net.createteleporters.rift;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.infrastructure.config.AllConfigs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.integration.train.PortalCarriage;
import net.createteleporters.integration.train.PortalCarriageEntity;
import net.createteleporters.integration.train.PortalCarriageState;
import net.createteleporters.integration.train.PortalPath;
import net.createteleporters.network.WarpPackets.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = CreateteleportersMod.MODID)
public final class WarpDrive {
	public interface Controls {
		void ctp$warpSync(UUID station, double distance);
	}

	private static final Map<UUID, Session> sessions = new HashMap<>();
	private static final UUID NONE = new UUID(0, 0);
	private static final int LOAD_TICKS = 100;
	private static final int OPENING_TICKS = RiftEntity.WINDUP + RiftEntity.VIEW_TICKS;
	private static final TicketType<UUID> TICKET = TicketType.create("createteleporters:warp", UUID::compareTo,
		LOAD_TICKS + OPENING_TICKS + WarpExit.MAX_TICKS + 10);
	private static final List<Pending> settling = new ArrayList<>();

	private static final class Session {
		final Train train;
		Status status;
		Pending pending;
		boolean requested;
		int refresh;
		int recheckDrive;
		TravellingPoint.SteerDirection steering;

		Session(Train train) { this.train = train; }

		void send(ServerPlayer player, State state, WarpRoute route) {
			Status next = new Status(train.id, route == null ? NONE : route.station().id,
				route == null ? "" : route.station().name, state, cost(train));
			if (!next.equals(status)) PacketDistributor.sendToPlayer(player, next);
			status = next;
			refresh = state == State.CHANGED || state == State.BLOCKED ? 25 : 5;
			steering = train.manualSteer;
		}

		void cancel() {
			if (pending != null) pending.cancel();
			pending = null;
			requested = false;
		}
	}

	private WarpDrive() {}

	static int cost(Train train) {
		return (int)Math.min(Integer.MAX_VALUE, (long)train.carriages.size() * RiftSettings.costPerCarriage());
	}

	static boolean fullSpeed(Train train) {
		double max = train.maxSpeed() * AllConfigs.server().trains.manualTrainSpeedModifier.getF();
		return max > 0 && Math.abs(train.speed) + 1e-5 >= max && train.speedBeforeStall == null
			&& train.carriageWaitingForChunks == -1 && !train.derailed && !train.invalid && train.graph != null
			&& !train.navigation.isActive() && train.runtime.paused && train.acceleration() > 0;
	}

	static double openingDistance(double speed) {
		return Math.abs(speed) * OPENING_TICKS;
	}

	private static Train driving(ServerPlayer player) {
		if (!player.isAlive() || player.isSpectator() || !(player.getVehicle() instanceof CarriageContraptionEntity cab)
			|| cab.getCarriage() == null || !cab.getControllingPlayer().filter(player.getUUID()::equals).isPresent()
			|| ((PortalCarriageEntity)cab).ctp$getControls().isEmpty()) return null;
		Train train = cab.getCarriage().train;
		return train != null && Create.RAILWAYS.trains.get(train.id) == train ? train : null;
	}

	static boolean installedAndWhole(ServerLevel level, Train train) {
		boolean installed = false;
		TravellingPoint previous = null;
		int index = 0;
		for (var car : train.carriages) {
			if (car.blocked || car.stalled || car.presentInMultipleDimensions() || PortalCarriageState.of(car).active()) return false;
			var front = car.getLeadingPoint();
			var back = car.getTrailingPoint();
			if (front.edge == null || back.edge == null || front.edge.isInterDimensional() || back.edge.isInterDimensional()
				|| front.node1.getLocation().dimension != level.dimension() || back.node1.getLocation().dimension != level.dimension())
				return false;
			if (previous != null) {
				var gap = PortalPath.between(train.graph, front, previous,
					train.carriageSpacing.get(index - 1) + 20);
				if (gap == null || gap.portals() != 0) return false;
			}
			previous = back;
			index++;
			if (!installed) {
				var structure = ((PortalCarriage)car).ctp$structure(level);
				installed = structure != null && structure.getBlocks().values().stream()
					.anyMatch(info -> info.state().is(CreateteleportersModBlocks.RIFT_WARP_DRIVE.get()));
			}
		}
		return installed;
	}

	/** No coordinates, fuel amount or speed are accepted from the client. */
	public static void request(ServerPlayer player, Request message) {
		Session session = sessions.get(player.getUUID());
		if (session != null && session.status != null && session.status.state() == State.READY
				&& session.train.id.equals(message.train()) && session.status.station().equals(message.station())
				&& driving(player) == session.train && session.pending == null) session.requested = true;
	}

	@SubscribeEvent
	public static void tick(ServerTickEvent.Post event) {
		var server = event.getServer();
		settling.removeIf(Pending::settle);
		sessions.entrySet().removeIf(entry -> {
			var player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null && driving(player) == entry.getValue().train) return false;
			if (player != null && entry.getValue().status != null) entry.getValue().send(player, State.OFF, null);
			entry.getValue().cancel();
			return true;
		});
		for (var player : server.getPlayerList().getPlayers()) {
			var train = driving(player);
			if (train == null) continue;
			var session = sessions.computeIfAbsent(player.getUUID(), id -> new Session(train));
			update(player, session);
		}
	}

	@SubscribeEvent
	public static void stop(ServerStoppingEvent event) {
		sessions.values().forEach(Session::cancel);
		sessions.clear();
		settling.forEach(Pending::release);
		settling.clear();
	}

	private static void update(ServerPlayer player, Session s) {
		Train train = s.train;
		ServerLevel level = player.serverLevel();
		if (!fullSpeed(train)) {
			s.cancel();
			if (s.status != null && s.status.state() != State.OFF) s.send(player, State.OFF, null);
			return;
		}
		if (s.pending != null) {
			State result = s.pending.advance();
			if (result == State.LOADING) return;
			if (result != State.ARRIVING) s.pending.cancel();
			s.send(player, result, s.pending.landing.route);
			s.pending = null;
			return;
		}
		boolean request = s.requested;
		s.requested = false;
		if (!request && s.status != null && s.status.state() != State.OFF && s.steering == train.manualSteer && --s.refresh > 0) return;
		if (!request && s.recheckDrive > 0) {
			s.recheckDrive--;
			return;
		}
		if (!installedAndWhole(level, train)) {
			s.recheckDrive = 19;
			if (s.status != null && s.status.state() != State.OFF) s.send(player, State.OFF, null);
			return;
		}
		var route = WarpRoute.find(train);
		State state;
		if (route == null) state = State.NO_STATION;
		else if (request && (!route.station().id.equals(s.status.station()) || s.steering != train.manualSteer)) state = State.CHANGED;
		else if (route.distance() <= WarpRoute.APPROACH + openingDistance(train.speed)) state = State.TOO_CLOSE;
		else if (WarpFuel.simulate(train, cost(train)) == null) state = State.FUEL;
		else {
			var landing = new WarpLanding(train, route);
			if (!landing.prepare() || !landing.trafficClear(level)) state = State.BUSY;
			else if (!request) state = State.READY;
			else if (!landing.collectChunks(level)) state = State.BLOCKED;
			else if (route.distance() <= WarpRoute.APPROACH + openingDistance(train.speed) + landing.exit.frontOverhang()) state = State.TOO_CLOSE;
			else {
				s.pending = new Pending(level, train, landing);
				state = State.LOADING;
			}
		}
		s.send(player, state, route);
	}

	static final class Pending {
		final ServerLevel level;
		final Train train;
		final WarpLanding landing;
		final TravellingPoint.SteerDirection steer;
		final UUID ticket = UUID.randomUUID();
		final long start;
		long releaseAt;
		RiftEntity entrance, exit;
		WarpExit reveal;
		double openingSpeed;

		Pending(ServerLevel level, Train train, WarpLanding landing) {
			this.level = level;
			this.train = train;
			this.landing = landing;
			this.steer = train.manualSteer;
			start = level.getGameTime();
			for (var chunk : landing.chunks) level.getChunkSource().addRegionTicket(TICKET, chunk, 3, ticket);
		}

		boolean settle() {
			if (reveal != null) {
				if (reveal.tick(level, train, exit)) return false;
				reveal.clear(level);
				reveal = null;
				if (!exit.isRemoved() && exit.phase() == RiftEntity.OPEN) exit.transition(RiftEntity.CLOSING);
				releaseAt = Math.max(releaseAt, level.getGameTime() + 10);
			}
			if (level.getGameTime() < releaseAt) return false;
			release();
			return true;
		}

		void release() {
			if (entrance != null) entrance.removeWindow();
			if (exit != null) exit.removeWindow();
			if (reveal != null) {
				reveal.clear(level);
				reveal = null;
			}
			for (var chunk : landing.chunks) level.getChunkSource().removeRegionTicket(TICKET, chunk, 3, ticket);
		}

		void cancel() {
			if (entrance != null) entrance.transition(RiftEntity.CANCELLED);
			if (exit != null) exit.transition(RiftEntity.CANCELLED);
			release();
		}

		State advance() {
			long now = level.getGameTime();
			var target = landing.route.station();
			if (now - start > LOAD_TICKS + (entrance == null ? 0 : OPENING_TICKS) || train.graph != landing.route.graph() || train.manualSteer != steer
				|| !fullSpeed(train) || train.speed < 0 != landing.route.reverse()) return State.CHANGED;
			for (var chunk : landing.chunks)
				if (!level.isPositionEntityTicking(chunk.getMiddleBlockPosition(0))) return State.LOADING;
			if (entrance != null) {
				if (entrance.isRemoved() || exit.isRemoved()) return State.CHANGED;
				// The opening is fixed on the track. Keep its arrival time valid if speed changes.
				if (Math.abs(train.speed - openingSpeed) > 1e-5) return State.CHANGED;
				if (now < entrance.phaseEnd()) return State.LOADING;
			}
			if (!installedAndWhole(level, train)) return State.CHANGED;
			var route = WarpRoute.find(train);
			if (route == null || route.station() != target || route.distance() <= WarpRoute.APPROACH
				|| !(level.getBlockEntity(target.getBlockEntityPos()) instanceof StationBlockEntity be) || be.getStation() != target)
				return State.CHANGED;
			// Re-project from the live graph: tracks, steering and reservations can change during loading.
			var current = new WarpLanding(train, route);
			if (!current.prepare() || !current.collectChunks(level) || !landing.chunks.containsAll(current.chunks))
				return State.CHANGED;
			for (int i = 0; i < current.placements.size(); i++) {
				var expected = landing.placements.get(i);
				var actual = current.placements.get(i);
				if (actual.edge != expected.edge || Math.abs(actual.position - expected.position) > 1e-4) return State.CHANGED;
			}
			if (!current.trafficClear(level)) return State.BUSY;
			if (!current.clearBlocks(level)) return State.BLOCKED;
			var payment = WarpFuel.simulate(train, cost(train));
			if (payment == null) return State.FUEL;
			if (entrance == null) {
				// Begin far enough ahead of the bodywork for the cracks and full aperture.
				double ahead = openingDistance(train.speed) + current.exit.frontOverhang();
				if (route.distance() <= WarpRoute.APPROACH + ahead) return State.TOO_CLOSE;
				openingSpeed = train.speed;
				int seed = level.random.nextInt();
				entrance = RiftEntity.spawn(level, route.wheel(ahead, false), current.size, seed);
				exit = RiftEntity.spawnExit(level, current.exit, train.id, current.size, seed);
				return entrance == null || exit == null ? State.BLOCKED : State.LOADING;
			}
			if (entrance.phase() == RiftEntity.CASTING) {
				entrance.showView(exit);
				exit.showView(entrance);
				entrance.transition(RiftEntity.VIEWING);
				exit.transition(RiftEntity.VIEWING);
				return State.LOADING;
			}
			if (!relocate(level, train, current, payment)) return State.CHANGED;
			entrance.transition(RiftEntity.OPEN);
			exit.transition(RiftEntity.OPEN);
			reveal = current.exit;
			reveal.tick(level, train, exit);
			releaseAt = now + 24;
			settling.add(this);
			return State.ARRIVING;
		}
	}

	private static void copy(TravellingPoint point, TravellingPoint position) {
		point.node1 = position.node1;
		point.node2 = position.node2;
		point.edge = position.edge;
		point.position = position.position;
		point.blocked = false;
	}

	static boolean relocate(ServerLevel level, Train train, WarpLanding landing, WarpFuel payment) {
		if (!fullSpeed(train) || !landing.trafficClear(level)) return false;
		var route = landing.route;
		var station = route.station();
		var before = landing.originals.stream()
			.map(p -> new TravellingPoint(p.node1, p.node2, p.edge, p.position, p.upsideDown)).toList();
		double oldSpeed = train.speed, oldTarget = train.targetSpeed;
		if (!payment.pay()) return false;
		boolean committed = false;
		try {
			for (int i = 0; i < before.size(); i++) copy(landing.originals.get(i), landing.placements.get(i));
			for (var car : train.carriages) {
				if (car.isOnIncompatibleTrack()) return false;
				car.updateContraptionAnchors();
				var portion = car.getDimensionalIfPresent(level.dimension());
				if (portion == null || portion.positionAnchor == null
					|| !level.isPositionEntityTicking(BlockPos.containing(portion.positionAnchor))) return false;
			}
			if (train.navigation.startNavigation(route.approach()) < 0) return false;
			station.reserveFor(train);
			double brakingSpeed = Math.sqrt(2 * train.acceleration() * WarpRoute.APPROACH);
			train.speed = Math.copySign(Math.min(Math.abs(oldSpeed), Math.min(brakingSpeed, train.maxTurnSpeed())), oldSpeed);
			train.targetSpeed = 0;
			train.collectInitiallyOccupiedSignalBlocks();
			committed = true;
		} finally {
			if (!committed) {
				if (train.navigation.destination == station) train.navigation.cancelNavigation();
				for (int i = 0; i < before.size(); i++) copy(landing.originals.get(i), before.get(i));
				train.speed = oldSpeed;
				train.targetSpeed = oldTarget;
				payment.refund();
				for (var car : train.carriages) car.updateContraptionAnchors();
				train.collectInitiallyOccupiedSignalBlocks();
			}
		}
		// Update signal occupancy now, before another player's request can settle this tick.
		for (var group : Create.RAILWAYS.signalEdgeGroups.values()) {
			group.trains.remove(train);
			if (train.occupiedSignalBlocks.containsKey(group.id)) group.trains.add(train);
		}
		// Notify every rider before moving anyone. Updating the first rider's chunk
		// subscriptions can untrack the rest of a long train immediately.
		Map<ServerPlayer, Boolean> viewers = new HashMap<>();
		for (var car : train.carriages) car.forEachPresentEntity(entity -> {
			for (var watcher : level.getChunkSource().chunkMap.getPlayersWatching(entity))
				viewers.putIfAbsent(watcher, false);
			for (var rider : entity.getPassengers())
				if (rider instanceof ServerPlayer player) viewers.put(player, true);
		});
		viewers.forEach((player, rider) -> PacketDistributor.sendToPlayer(player, new Jump(train.id, rider)));
		for (var car : train.carriages) {
			var portion = car.getDimensionalIfPresent(level.dimension());
			var entity = portion.entity.get();
			if (entity == null) {
				car.manageEntities(level);
				continue;
			}
			float oldYaw = entity.yaw;
			// Prime the position before alignment so Create checks the arrival chunk,
			// not an unrelated point 16 blocks beyond the jump vector.
			entity.setPos(portion.positionAnchor);
			entity.firstPositionUpdate = true;
			portion.alignEntity(entity);
			entity.setOldPosAndRot();
			entity.setServerSidePrevPosition();
			entity.nonDamageTicks = 10;
			((Controls)entity).ctp$warpSync(station.id, WarpRoute.APPROACH);
			for (var rider : entity.getPassengers()) {
				entity.positionRider(rider);
				float yaw = rider.getYRot() + Mth.wrapDegrees(entity.yaw - oldYaw);
				rider.setYRot(yaw);
				rider.setOldPosAndRot();
				rider.resetFallDistance();
				if (rider instanceof ServerPlayer player) {
					player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, player.getXRot());
					level.getChunkSource().move(player);
				}
			}
		}
		Create.RAILWAYS.markTracksDirty();
		return true;
	}
}
