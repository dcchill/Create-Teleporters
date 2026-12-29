package net.createteleporters.rift;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.trains.entity.*;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.station.*;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import java.util.List;
import java.util.UUID;
import net.createmod.catnip.data.Couple;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.init.CreateteleportersModFluids;
import net.createteleporters.init.CreateteleportersModItems;
import net.minecraft.world.item.ItemStack;
import net.createteleporters.integration.RiftWindow;
import net.createteleporters.integration.train.PortalCarriageEntity;
import net.createteleporters.integration.train.PortalNode;
import net.createteleporters.network.WarpPackets.State;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

@GameTestHolder("createteleporters")
@PrefixGameTestTemplate(false)
public final class WarpDriveGameTests {
	static TrackNode node(TrackGraph graph, Vec3 pos) {
		var location = new TrackNodeLocation(pos).in(Level.OVERWORLD);
		graph.loadNode(location, TrackGraph.nextNodeId(), new Vec3(0, 1, 0));
		return graph.locateNode(location);
	}

	static TrackEdge connect(TrackGraph graph, TrackNode a, TrackNode b) {
		var edge = new TrackEdge(a, b, null, TrackMaterial.ANDESITE);
		graph.putConnection(a, b, edge);
		graph.putConnection(b, a, new TrackEdge(b, a, null, TrackMaterial.ANDESITE));
		return edge;
	}

	static GlobalStation station(TrackGraph graph, TrackEdge edge, double at, BlockPos pos) {
		var stop = EdgePointType.STATION.create();
		stop.id = UUID.randomUUID();
		stop.name = "Amethyst Crossing";
		stop.blockEntityPos = pos;
		stop.blockEntityDimension = Level.OVERWORLD;
		stop.setLocation(Couple.create(edge.node1.getLocation(), edge.node2.getLocation()), at);
		graph.addPoint(EdgePointType.STATION, stop);
		return stop;
	}

	static TravellingPoint point(TrackEdge edge, double at) {
		return new TravellingPoint(edge.node1, edge.node2, edge, at, false);
	}

	static Carriage car(TrackEdge edge, double at) {
		var bogey = new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag(), point(edge, at), point(edge, at - 2));
		return new Carriage(bogey, null, 0);
	}

	static Train train(TrackGraph graph, TrackEdge edge) {
		var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(car(edge, 20), car(edge, 12)), List.of(8), true, 0);
		train.runtime.paused = true;
		train.speed = train.maxSpeed() * com.simibubi.create.infrastructure.config.AllConfigs.server().trains.manualTrainSpeedModifier.getF();
		return train;
	}

	static class Coach extends CarriageContraption {
		Coach(ServerLevel level, BlockPos pos, boolean drive, int mb) {
			super(Direction.WEST);
			anchor = BlockPos.ZERO;
			bounds = new AABB(-4, 0, -4, 5, 4, 5);
			for (int x = -3; x <= 3; x++) for (int z = -1; z <= 1; z++)
				put(new BlockPos(x, 0, z), Blocks.DARK_OAK_PLANKS.defaultBlockState());
			put(BlockPos.ZERO, AllBlocks.SMALL_BOGEY.getDefaultState());
			if (drive) put(new BlockPos(2, 1, 0), CreateteleportersModBlocks.RIFT_WARP_DRIVE.get().defaultBlockState());
			var seat = new BlockPos(0, 1, 0);
			seats.add(seat);
			put(seat, AllBlocks.SEATS.get(DyeColor.PURPLE).getDefaultState());
			put(new BlockPos(-1, 1, 0), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(ControlsBlock.FACING, Direction.WEST));
			level.setBlock(pos, AllBlocks.FLUID_TANK.getDefaultState(), 3);
			var tank = (FluidTankBlockEntity)level.getBlockEntity(pos);
			tank.getTankInventory().fill(new FluidStack(CreateteleportersModFluids.QUANTUM_FLUID.get(), mb), EXECUTE);
			BlockPos local = new BlockPos(2, 1, 1);
			blocks.put(local, new StructureBlockInfo(local, tank.getBlockState(), tank.saveWithFullMetadata(level.registryAccess())));
			storage.addBlock(level, tank.getBlockState(), pos, local, tank);
			storage.initialize();
			level.removeBlock(pos, false);
		}

		void put(BlockPos pos, BlockState state) { blocks.put(pos, new StructureBlockInfo(pos, state, null)); }
	}

	@GameTest(template = "train_test")
	public static void warpDriveMigration(GameTestHelper h) {
		var registries = h.getLevel().registryAccess();
		var legacy = new CompoundTag();
		legacy.putString("id", "createteleporters:rift_remote");
		legacy.putInt("count", 1);
		h.assertTrue(ItemStack.parse(registries, legacy).orElseThrow().is(CreateteleportersModBlocks.RIFT_WARP_DRIVE.get().asItem()),
			"A saved remote becomes the placeable block");
		legacy.putString("id", "createteleporters:incomplete_rift_remote");
		h.assertTrue(ItemStack.parse(registries, legacy).orElseThrow().is(CreateteleportersModItems.INCOMPLETE_RIFT_WARP_DRIVE.get()),
			"A saved workpiece becomes the new assembly component");
		var recipe = h.getLevel().getRecipeManager().byKey(CreateteleportersModItems.RIFT_WARP_DRIVE.getId());
		h.assertTrue(recipe.isPresent() && recipe.get().value().getResultItem(registries).is(CreateteleportersModItems.RIFT_WARP_DRIVE.get()),
			"Sequenced assembly produces the new block");
		h.succeed();
	}

	@GameTest(template = "train_test")
	public static void warpRouteAndSpeed(GameTestHelper h) {
		var graph = new TrackGraph();
		var start = node(graph, Vec3.ZERO);
		var junction = node(graph, new Vec3(80, 0, 0));
		var edge = connect(graph, start, junction);
		var track = connect(graph, junction, node(graph, new Vec3(4000, 0, 0)));
		var branch = connect(graph, junction, node(graph, new Vec3(500, 0, 30)));
		var train = train(graph, edge);
		double openingTicks = RiftEntity.WINDUP + RiftEntity.VIEW_TICKS;
		h.assertTrue(WarpDrive.openingDistance(.5) == .5 * openingTicks
			&& WarpDrive.openingDistance(3) == 3 * openingTicks
			&& WarpDrive.openingDistance(-3) == WarpDrive.openingDistance(3),
			"Opening distance scales with speed in either direction");
		h.assertTrue(WarpDrive.fullSpeed(train), "Actual maximum speed qualifies");
		train.speed *= .99;
		h.assertTrue(!WarpDrive.fullSpeed(train), "A nearly full HUD is not maximum speed");
		h.assertTrue(WarpRoute.find(train) == null, "No station ahead");
		var distant = station(graph, track, 3800, BlockPos.ZERO);
		var other = station(graph, branch, 50, BlockPos.ZERO);
		h.assertTrue(WarpRoute.find(train).station() == distant, "Straight through a junction beyond loaded chunks");
		train.manualSteer = TravellingPoint.SteerDirection.RIGHT;
		if (WarpRoute.find(train).station() == distant) train.manualSteer = TravellingPoint.SteerDirection.LEFT;
		h.assertTrue(WarpRoute.find(train).station() == other, "Steering selects the other branch");
		var near = station(graph, edge, 65, BlockPos.ZERO);
		near.assembling = true;
		var landing = new WarpLanding(train, WarpRoute.find(train));
		h.assertTrue(landing.route.station() == near && landing.prepare() && !landing.trafficClear(h.getLevel()),
			"An unavailable first station cannot be skipped");
		train.speed *= -1;
		h.assertTrue(WarpRoute.find(train) == null, "Wrong-facing stations are not destinations");
		var reverse = graph.getConnectionsFrom(junction).get(start);
		var behind = station(graph, reverse, 75, BlockPos.ZERO);
		h.assertTrue(WarpRoute.find(train).station() == behind && WarpRoute.find(train).distance() == 5, "Rear cab uses trailing wheel");
		h.assertTrue(!new WarpLanding(train, WarpRoute.find(train)).prepare(), "Refuse a backward jump to reach the approach");
		h.succeed();
	}

	@GameTest(template = "train_test")
	public static void trafficAndSignals(GameTestHelper h) {
		var graph = new TrackGraph();
		var edge = connect(graph, node(graph, Vec3.ZERO), node(graph, new Vec3(400, 0, 0)));
		var train = train(graph, edge);
		station(graph, edge, 300, BlockPos.ZERO);
		var signal = EdgePointType.SIGNAL.create();
		signal.id = UUID.randomUUID();
		signal.setLocation(Couple.create(edge.node1.getLocation(), edge.node2.getLocation()), 140);
		graph.addPoint(EdgePointType.SIGNAL, signal);
		signal.groups = Couple.create(graph.id, graph.id);
		signal.blockEntities.get(false).put(BlockPos.ZERO, false);
		h.assertTrue(WarpRoute.find(train) == null, "A signal facing the wrong way ends the search");
		signal.blockEntities.get(true).put(BlockPos.ZERO, true);
		var landing = new WarpLanding(train, WarpRoute.find(train));
		h.assertTrue(landing.prepare(), "Legal direction through red signal");
		var other = new Train(UUID.randomUUID(), UUID.randomUUID(), graph,
			List.of(car(edge, 180)), List.of(), false, 0);
		Create.RAILWAYS.trains.put(other.id, other);
		try {
			h.assertTrue(landing.trafficClear(h.getLevel()), "Bypass intervening traffic and forced red");
			var car = other.carriages.getFirst();
			car.getLeadingPoint().position = 268;
			car.getTrailingPoint().position = 266;
			h.assertTrue(!landing.trafficClear(h.getLevel()), "Rear of the landing overlaps a train");
			car.getLeadingPoint().position = 291;
			car.getTrailingPoint().position = 289;
			h.assertTrue(!landing.trafficClear(h.getLevel()), "Braking corridor overlaps a train");
		} finally {
			Create.RAILWAYS.removeTrain(other.id);
		}
		var red = EdgePointType.SIGNAL.create();
		red.id = UUID.randomUUID();
		red.setLocation(Couple.create(edge.node1.getLocation(), edge.node2.getLocation()), 289);
		graph.addPoint(EdgePointType.SIGNAL, red);
		red.groups = Couple.create(graph.id, graph.id);
		red.blockEntities.get(true).put(BlockPos.ZERO, true);
		h.assertTrue(!landing.trafficClear(h.getLevel()), "A red light inside the approach prevents a jump");
		red.blockEntities.get(true).put(BlockPos.ZERO, false);
		h.assertTrue(landing.trafficClear(h.getLevel()), "Clear approach permits a jump");
		h.succeed();
	}

	@GameTest(template = "train_test")
	public static void portalAndReverse(GameTestHelper h) {
		var graph = new TrackGraph();
		var a = node(graph, Vec3.ZERO);
		var b = node(graph, new Vec3(80, 0, 0));
		var c = node(graph, new Vec3(850, 0, 0));
		var d = node(graph, new Vec3(1100, 0, 0));
		((PortalNode)b.getLocation()).ctp$setCounterpart(c.getLocation());
		((PortalNode)c.getLocation()).ctp$setCounterpart(b.getLocation());
		var edge = connect(graph, a, b);
		connect(graph, b, c);
		var exit = connect(graph, c, d);
		station(graph, exit, 120, BlockPos.ZERO);
		h.assertTrue(WarpRoute.find(train(graph, edge)) == null, "A same-dimension portal ends the route");
		var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(car(exit, 231), car(exit, 223)), List.of(8), true, 0);
		train.speed = -1;
		var reverse = graph.getConnectionsFrom(d).get(c);
		station(graph, reverse, 200, BlockPos.ZERO);
		var landing = new WarpLanding(train, WarpRoute.find(train));
		h.assertTrue(landing.prepare() && landing.placements.getFirst().position == 84
			&& landing.placements.getLast().position == 74, "Reverse relocates the trailing wheel 24 blocks before the station");
		h.succeed();
	}

	@GameTest(template = "train_test")
	public static void warpExitRows(GameTestHelper h) {
		var graph = new TrackGraph();
		var edge = connect(graph, node(graph, Vec3.ZERO), node(graph, new Vec3(400, 0, 0)));
		var front = new WarpExit.Section(car(edge, 20), 1, -4, 3);
		var rear = new WarpExit.Section(car(edge, 10), 11, -4, 3);
		for (int i = 0; i <= 7; i++) {
			h.assertTrue(front.seam(i - 2, false) == 3 - i, "Forward reveal includes the nose overhang");
			h.assertTrue(rear.seam(i - 2, false) == Integer.MAX_VALUE, "Rear stays hidden until its turn");
			h.assertTrue(rear.seam(i - 3, true) == Integer.MIN_VALUE, "Reverse hides the former front carriage");
			h.assertTrue(front.seam(i - 3, true) == i - 4, "Reverse reveals lowest coordinates first");
		}
		h.assertTrue(front.seam(7, false) == Integer.MIN_VALUE && rear.seam(7, false) == Integer.MAX_VALUE,
			"Coupling gaps have no partial blocks");
		h.assertTrue(rear.seam(8, false) == 3 && rear.seam(17, false) == Integer.MIN_VALUE,
			"Last carriage emerges and clears the opening");
		h.succeed();
	}

	@GameTest(template = "train_test")
	public static void longReverseExit(GameTestHelper h) {
		var level = h.getLevel();
		var graph = new TrackGraph();
		var base = Vec3.atBottomCenterOf(h.absolutePos(BlockPos.ZERO).west(62).above(8));
		var edge = connect(graph, node(graph, base), node(graph, base.add(256, 0, 0)));
		var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph,
			List.of(car(edge, 188), car(edge, 148)), List.of(40), true, 0);
		train.speed = -1;
		train.runtime.paused = true;
		station(graph, graph.getConnectionsFrom(edge.node2).get(edge.node1), 216, BlockPos.ZERO);
		var route = WarpRoute.find(train);
		var reveal = new WarpExit(route);
		reveal.add(train.carriages.getFirst(), 41, -3, 3);
		reveal.add(train.carriages.getLast(), 1, -3, 3);
		train.navigation.startNavigation(route.approach());
		var rift = RiftEntity.spawnExit(level, reveal, train.id, 1.5f, 1);
		rift.transition(RiftEntity.OPEN);
		double start = rift.getX();
		h.assertTrue(Math.abs(start - base.x - 62) < .01, "Reverse overhang starts at the tear");
		h.runAfterDelay(8, () -> {
			try {
				train.navigation.distanceToDestination = 20;
				h.assertTrue(reveal.tick(level, train, rift) && Math.abs(rift.getX() - start - 4) < .01,
					"The exit sweeps back along a long train while it brakes in reverse");
				train.navigation.cancelNavigation();
				h.assertTrue(!reveal.tick(level, train, rift), "Interrupted navigation ends the reveal");
				h.succeed();
			} finally {
				rift.discard();
			}
		});
	}

	@GameTest(template = "train_test", batch = "warp", timeoutTicks = 300)
	public static void trainWarpAndDock(GameTestHelper h) {
		var level = h.getLevel();
		var origin = h.absolutePos(BlockPos.ZERO).above(10);
		var graph = new TrackGraph();
		var base = Vec3.atBottomCenterOf(origin.west(19));
		var edge = connect(graph, node(graph, base), node(graph, base.add(1024, 0, 0)));
		var stationPos = origin.east(781).south(5);
		var station = station(graph, edge, 800, stationPos);
		var train = train(graph, edge);
		for (var car : train.carriages) {
			boolean last = car == train.carriages.getLast();
			car.setContraption(level, new Coach(level, origin, last, last ? 380 : 120));
			car.manageEntities(level);
		}
		Create.RAILWAYS.trains.put(train.id, train);
		var first = train.carriages.getFirst();
		var last = train.carriages.getLast();
		var driver = first.anyAvailableEntity();
		var rider = EntityType.CHICKEN.create(level);
		rider.setPos(driver.position());
		level.addFreshEntity(rider);
		driver.addSittingPassenger(rider, 0);
		h.assertTrue(WarpDrive.installedAndWhole(level, train), "Drive installed on rear carriage");
		h.assertTrue(WarpFuel.simulate(train, 501) == null && WarpDrive.cost(train) == 500, "Insufficient fuel never draws");
		var tanks = first.storage.getFluids();
		var bill = WarpFuel.simulate(train, 500);
		h.assertTrue(bill != null && bill.pay() && !bill.pay(), "Pool two tanks and prevent duplicate payment");
		tanks.fill(new FluidStack(Fluids.WATER, 500), EXECUTE);
		h.assertTrue(WarpFuel.simulate(train, 1) == null, "Other fluids cannot power a warp");
		tanks.drain(500, EXECUTE);
		bill.refund();
		h.assertTrue(tanks.getFluidInTank(0).getAmount() == 120, "Refund original tank");
		last.storage.getFluids().drain(1, EXECUTE);
		h.assertTrue(WarpFuel.simulate(train, 499) != null && !bill.pay() && tanks.getFluidInTank(0).getAmount() == 120,
			"Partial payment rolls back");
		last.storage.getFluids().fill(new FluidStack(CreateteleportersModFluids.QUANTUM_FLUID.get(), 1), EXECUTE);
		var landing = new WarpLanding(train, WarpRoute.find(train));
		h.assertTrue(landing.prepare() && landing.collectChunks(level), "Prepare arrival");
		// GameTest ticks run uncapped. Generate the full two-chunk neighborhood needed
		// for entity ticking before the test starts measuring ticket activation.
		landing.chunks.stream().flatMap(chunk -> ChunkPos.rangeClosed(chunk, 2)).distinct()
			.forEach(chunk -> level.getChunk(chunk.x, chunk.z));
		h.assertTrue(!level.isPositionEntityTicking(stationPos), "Start unloaded");
		var pending = new WarpDrive.Pending(level, train, landing);
		h.startSequence().thenWaitUntil(() -> h.assertTrue(landing.chunks.stream().allMatch(chunk ->
			level.isPositionEntityTicking(chunk.getMiddleBlockPosition(0))), "Waiting for destination tickets")).thenExecute(() -> {
			try {
				h.assertTrue(level.isPositionEntityTicking(stationPos), "Ticket loads departure-independent destination");
				level.setBlock(stationPos, AllBlocks.TRACK_STATION.getDefaultState(), 3);
				var be = (StationBlockEntity)level.getBlockEntity(stationPos);
				be.edgePoint = new TrackTargetingBehaviour<>(be, EdgePointType.STATION) {
					@Override public GlobalStation getEdgePoint() { return station; }
				};
				var obstacle = origin.east(751).above();
				level.setBlock(obstacle, Blocks.STONE.defaultBlockState(), 3);
				h.assertTrue(!landing.clearBlocks(level), "Rear carriage obstruction");
				level.removeBlock(obstacle, false);
				var competitor = train(graph, edge);
				station.reserveFor(competitor);
				h.assertTrue(!landing.trafficClear(level), "Respect station reservation");
				station.cancelReservation(competitor);
				double speed = train.speed;
				train.speed = landing.route.distance();
				h.assertTrue(pending.advance() == State.TOO_CLOSE && pending.entrance == null,
					"A fast train without sufficient opening distance must wait");
				train.speed = speed;
				var primed = pending.advance();
				h.assertTrue(primed == State.LOADING && pending.entrance != null, "Open both rifts, got " + primed + " at tick " + h.getTick());
				double ahead = pending.entrance.getX() - first.getLeadingPoint().getPosition(graph).x;
				h.assertTrue(Math.abs(ahead - WarpDrive.openingDistance(train.speed) - landing.exit.frontOverhang()) < 1e-5,
					"Allow the full opening time ahead of the train's front block");
				train.speed *= 2;
				h.assertTrue(pending.advance() == State.CHANGED && tanks.getFluidInTank(0).getAmount() == 120,
					"Cancel a projected arrival when the train accelerates during opening");
				train.speed = speed;
				Runnable commit = () -> {
					try {
						h.assertTrue(pending.advance() == State.ARRIVING, "Commit once");
						h.assertTrue(first.getLeadingPoint().position == 776 && last.getTrailingPoint().position == 766,
							"Preserve every coupling and stop 24 blocks short");
						h.assertTrue(tanks.getFluidInTank(0).isEmpty() && last.storage.getFluids().getFluidInTank(0).isEmpty(), "One fuel payment");
						h.assertTrue(rider.getVehicle() == driver && rider.getX() > origin.getX() + 740, "Seat survives relocation");
						h.assertTrue(!WarpDrive.fullSpeed(train) && station.getNearestTrain() == train, "No second warp during approach");
						var frontBounds = (PortalCarriageEntity)driver;
						var rearBounds = (PortalCarriageEntity)last.anyAvailableEntity();
						h.assertTrue(frontBounds.ctp$warpMin() == 3 && rearBounds.ctp$warpMin() == Integer.MAX_VALUE,
							"The lead row reaches the tear before any rear blocks");
						boolean frontCrossed = false, rearCrossed = false;
						for (int i = 0; i < 160 && train.getCurrentStation() == null; i++) {
							train.tick(level);
							pending.settle();
							if (frontBounds.ctp$warpMin() == 0) frontCrossed = true;
							if (rearBounds.ctp$warpMin() == 0) {
								rearCrossed = true;
								h.assertTrue(frontCrossed && !frontBounds.ctp$emerging(), "Reveal in carriage order");
								h.assertTrue(pending.exit.phase() == RiftEntity.OPEN, "Keep the tear open for the tail");
							}
						}
						h.assertTrue(frontCrossed && rearCrossed && !rearBounds.ctp$emerging()
							&& pending.exit.phase() == RiftEntity.CLOSING, "Restore the entire train and close the tear");
						h.assertTrue(!pending.exit.hasView(1) && !pending.exit.hasView(-1), "Remove both exit faces");
						h.assertTrue(train.speed == 0 && train.getCurrentStation() == station && station.getPresentTrain() == train,
							"Create completes docking");
						h.succeed();
					} finally { cleanup(level, train, pending, stationPos); }
				};
				h.runAfterDelay(RiftEntity.WINDUP, () -> {
					try {
						h.assertTrue(pending.advance() == State.LOADING && pending.entrance.phase() == RiftEntity.VIEWING
							&& pending.exit.phase() == RiftEntity.VIEWING, "Both apertures open before relocation");
						h.assertTrue(tanks.getFluidInTank(0).getAmount() == 120 && rider.getVehicle() == driver,
							"A view alone does not bill or move the train");
						for (var rift : List.of(pending.entrance, pending.exit))
							h.assertTrue(rift.hasView(1) == RiftWindow.enabled() && rift.hasView(-1) == RiftWindow.enabled(),
								"Live faces depend on Immersive Portals, while opening time does not");
						h.runAfterDelay(RiftEntity.VIEW_TICKS - 1, () -> {
							h.assertTrue(pending.advance() == State.LOADING && tanks.getFluidInTank(0).getAmount() == 120,
								"Wait the entire open interval before paying");
						});
						h.runAfterDelay(RiftEntity.VIEW_TICKS, commit);
					} catch (Throwable failure) {
						cleanup(level, train, pending, stationPos);
						throw failure;
					}
				});
			} catch (Throwable failure) {
				cleanup(level, train, pending, stationPos);
				throw failure;
			}
		});
	}

	@GameTest(template = "train_test", batch = "warp")
	public static void riftWindowLifecycle(GameTestHelper h) throws ReflectiveOperationException {
		var level = h.getLevel();
		var base = Vec3.atCenterOf(h.absolutePos(BlockPos.ZERO).above(15));
		var graph = new TrackGraph();
		var east = connect(graph, node(graph, base), node(graph, base.add(12, 0, 0)));
		var south = connect(graph, node(graph, base.add(0, 0, 8)), node(graph, base.add(0, 0, 20)));
		var a = RiftEntity.spawn(level, point(east, 5), 1.5f, 71);
		var b = RiftEntity.spawn(level, point(south, 5), 1.5f, 71);
		try {
			a.showView(b);
			a.transition(RiftEntity.VIEWING);
			var faces = level.getEntities(a, a.getBoundingBox().inflate(4), e -> e instanceof RiftWindow.Face);
			h.assertTrue(faces.size() == (RiftWindow.enabled() ? 2 : 0), "Only create faces with the optional mod enabled");
			for (var face : faces) {
				var type = face.getClass();
				h.assertTrue(!(boolean)type.getMethod("getTeleportable").invoke(face)
					&& !(boolean)type.getMethod("isInteractable").invoke(face)
					&& !(boolean)type.getMethod("isCrossPortalCollisionEnabled").invoke(face)
					&& !face.save(new CompoundTag()), "A view cannot teleport, interact, collide or persist");
				var forward = (Vec3)type.getMethod("transformLocalVec", Vec3.class).invoke(face, new Vec3(1, 0, 0));
				h.assertTrue(forward.distanceToSqr(new Vec3(0, 0, 1)) < 1e-6, "The view follows the destination track");
			}
			a.transition(RiftEntity.CANCELLED);
			h.assertTrue(!a.hasView(1) && !a.hasView(-1) && faces.stream().allMatch(e -> e.isRemoved()),
				"Cancellation immediately removes both faces");
			b.showView(a);
			b.positionOnTrack(point(south, 6), 0);
			h.assertTrue(!b.hasView(1) && !b.hasView(-1), "A moving tear leaves no stationary window");
			h.succeed();
		} finally {
			a.discard();
			b.discard();
		}
	}

	private static void cleanup(ServerLevel level, Train train, WarpDrive.Pending pending, BlockPos stationPos) {
		pending.cancel();
		Create.RAILWAYS.removeTrain(train.id);
		for (var car : train.carriages) car.forEachPresentEntity(entity -> {
			entity.getPassengers().forEach(net.minecraft.world.entity.Entity::discard);
			entity.discard();
		});
		level.removeBlock(stationPos, false);
	}
}
