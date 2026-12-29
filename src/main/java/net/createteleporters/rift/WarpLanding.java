package net.createteleporters.rift;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.createmod.catnip.math.VecHelper;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.integration.train.PortalCarriage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** A dry run in track coordinates. Nothing on the live train is moved during clearance checks. */
final class WarpLanding {
	final WarpRoute route;
	final WarpExit exit;
	final List<TravellingPoint> originals = new ArrayList<>();
	final List<TravellingPoint> placements = new ArrayList<>();
	final Set<ChunkPos> chunks = new HashSet<>();
	private final List<Double> offsets = new ArrayList<>();
	private final List<Body> bodies = new ArrayList<>();
	private final Train train;
	private double length;
	float size = 1.5f;

	// Only block coordinates and the assembly axis are needed from unloaded carriages.
	record Body(boolean drive, List<Vec3> blocks, int radius, float scale, int min, int max) {
		static Body of(CarriageContraption cc) {
			boolean drive = false;
			int radius = 0, min = 0, max = 0;
			float scale = 1.5f;
			List<Vec3> blocks = new ArrayList<>();
			for (var info : cc.getBlocks().values()) {
				drive |= info.state().is(CreateteleportersModBlocks.RIFT_WARP_DRIVE.get());
				Vec3 offset = VecHelper.rotate(Vec3.atLowerCornerOf(info.pos()), cc.getAssemblyDirection().getClockWise().toYRot(), Axis.Y);
				blocks.add(offset);
				int row = -(int)Math.round(offset.x);
				min = Math.min(min, row);
				max = Math.max(max, row);
				radius = Math.max(radius, (int)Math.ceil(offset.length()));
				scale = Math.max(scale, (float)Math.max(Math.abs(offset.z) + .8, (offset.y + 2) / 3.1));
			}
			for (var seat : cc.getSeats())
				blocks.add(VecHelper.rotate(Vec3.atLowerCornerOf(seat.above()), cc.getAssemblyDirection().getClockWise().toYRot(), Axis.Y));
			return new Body(drive, blocks, radius, scale, min, max);
		}
	}

	WarpLanding(Train train, WarpRoute route) {
		this.train = train;
		this.route = route;
		this.exit = new WarpExit(route);
		train.forEachTravellingPoint(originals::add);
		// Create supplies exact wheel, bogey and coupling spacings in tail-to-head order.
		train.forEachTravellingPointBackwards((ignored, gap) -> {
			length += gap;
			offsets.add(length);
		});
	}

	boolean prepare() {
		if (route.distance() <= WarpRoute.APPROACH || !route.includeTail(train, length)) return false;
		Set<TrackType> types = new HashSet<>();
		for (var leg : route.legs()) types.add(leg.edge().getTrackMaterial().trackType);
		for (var car : train.carriages) {
			for (var bogey : car.bogeys) {
				if (bogey == null) continue;
				var style = bogey.getStyle();
				var block = style.getBlockForSize(bogey.getSize());
				if (block == null || !block.getValidPathfindingTypes(style).containsAll(types)) return false;
			}
		}
		for (int i = 0; i < originals.size(); i++) {
			var wheel = wheel(i, 0);
			if (wheel == null) return false;
			placements.add(wheel);
		}
		return true;
	}

	private double wheelOffset(int i) {
		double fromTail = offsets.get(offsets.size() - 1 - i);
		return route.reverse() ? fromTail : length - fromTail;
	}

	private TravellingPoint wheel(int i, double advance) {
		return route.wheel(route.distance() - WarpRoute.APPROACH - wheelOffset(i) + advance, originals.get(i).upsideDown);
	}

	boolean trafficClear(ServerLevel level) {
		var station = route.station();
		if (station.assembling || station.getNearestTrain() != null && station.getNearestTrain() != train) return false;
		double tail = route.distance() - WarpRoute.APPROACH - length;
		Set<UUID> checked = new HashSet<>();
		for (var leg : route.legs()) {
			if (leg.end() <= tail) continue;
			var edge = leg.edge();
			double from = Math.max(0, tail - leg.start());
			double to = Math.min(edge.getLength(), route.distance() - leg.start());
			if (hasOtherWheels(edge, from, to)) return false;
			var data = edge.getEdgeData();
			if (!groupClear(data.getGroupAtPosition(train.graph, from), checked)) return false;
			for (var point : data.getPoints()) {
				double at = point.getLocationOn(edge);
				if (at < from || at > to) continue;
				if (!point.canNavigateVia(edge.node2)) return false;
				if (point instanceof SignalBoundary signal && (signal.isForcedRed(edge.node2)
					|| !groupClear(signal.getGroup(edge.node2), checked))) return false;
			}
			// Also check physical track occupancy without signals, including offline trains.
			Vec3 last = null;
			for (double x = from; ; x = Math.min(x + 2, to)) {
				Vec3 pos = edge.getPosition(train.graph, x / edge.getLength()).add(0, 1, 0);
				if (last != null && train.findCollidingTrain(level, last, pos, level.dimension()) != null) return false;
				last = pos;
				if (x >= to) break;
			}
		}
		return true;
	}

	// Create's ray check can miss collinear wheels on curves and long trains
	// whose first carriage lies beyond the collision search radius.
	private boolean hasOtherWheels(TrackEdge edge, double from, double to) {
		for (var other : Create.RAILWAYS.trains.values()) {
			if (other == train || other.graph != train.graph) continue;
			for (var car : other.carriages) {
				for (var bogey : car.bogeys) {
					if (bogey == null) continue;
					if (within(bogey.leading(), edge, from, to) || within(bogey.trailing(), edge, from, to)) return true;
				}
			}
		}
		return false;
	}

	private static boolean within(TravellingPoint point, TrackEdge edge, double from, double to) {
		if (point.edge == null) return false;
		if (point.edge == edge) return point.position >= from && point.position <= to;
		if (point.node1 != edge.node2 || point.node2 != edge.node1) return false;
		double reversed = edge.getLength() - point.position;
		return reversed >= from && reversed <= to;
	}

	private boolean groupClear(UUID id, Set<UUID> checked) {
		if (id == null) return false;
		if (!checked.add(id)) return true;
		var group = Create.RAILWAYS.signalEdgeGroups.get(id);
		// A fallback group covers the whole unsignalled network. Use local geometry there.
		if (group == null) return id.equals(train.graph.id);
		return group.fallbackGroup ? group.reserved == null : !group.isOccupiedUnless(train);
	}

	boolean collectChunks(ServerLevel level) {
		var station = route.station();
		if (station.getBlockEntityPos() == null || !level.dimension().equals(station.getBlockEntityDimension())) return false;
		chunks.add(new ChunkPos(station.getBlockEntityPos()));
		int i = 0;
		for (Carriage carriage : train.carriages) {
			var cc = ((PortalCarriage)carriage).ctp$structure(level);
			if (cc == null || cc.getBlocks().isEmpty()) return false;
			var body = Body.of(cc);
			bodies.add(body);
			exit.add(carriage, (wheelOffset(i) + wheelOffset(i + 1)) / 2, body.min, body.max);
			size = Math.max(size, body.scale);
			for (int advance = 0; advance <= WarpRoute.APPROACH; advance += 4) {
				Vec3 center = wheel(i, advance).getPosition(train.graph);
				int r = body.radius + 6;
				if (!level.getWorldBorder().isWithinBounds(BlockPos.containing(center))) return false;
				ChunkPos min = new ChunkPos(BlockPos.containing(center.add(-r, 0, -r)));
				ChunkPos max = new ChunkPos(BlockPos.containing(center.add(r, 0, r)));
				ChunkPos.rangeClosed(min, max).forEach(chunks::add);
			}
			i += carriage.isOnTwoBogeys() ? 4 : 2;
		}
		return bodies.stream().anyMatch(Body::drive);
	}

	boolean clearBlocks(ServerLevel level) {
		var visited = new LongOpenHashSet();
		// Compute the same orientation as DimensionalCarriageEntity.alignEntity, without
		// mutating the contraptions. Check real blocks so hollow carriages remain hollow.
		for (double step = 0; step <= WarpRoute.APPROACH; step += .5) {
			int i = 0;
			for (int c = 0; c < bodies.size(); c++) {
				var carriage = train.carriages.get(c);
				Vec3 a = wheel(i++, step).getPosition(train.graph);
				Vec3 b = wheel(i++, step).getPosition(train.graph);
				Vec3 anchor = a.lerp(b, .5);
				Vec3 axis = a.subtract(b);
				if (carriage.isOnTwoBogeys()) {
					boolean flip = carriage.leadingBogey().isUpsideDown() != carriage.trailingBogey().isUpsideDown();
					Vec3 rear = wheel(i++, step).getPosition(train.graph, flip).lerp(wheel(i++, step).getPosition(train.graph, flip), .5);
					axis = anchor.subtract(rear);
				}
				double yaw = -Math.toDegrees(Math.atan2(axis.z, axis.x)) - 180;
				double pitch = -Math.toDegrees(Math.atan2(axis.y, axis.horizontalDistance()));
				for (var block : bodies.get(c).blocks) {
					Vec3 offset = VecHelper.rotate(VecHelper.rotate(block, pitch, Axis.Z), yaw, Axis.Y);
					BlockPos pos = BlockPos.containing(anchor.add(offset).add(0, .5, 0));
					if (!visited.add(pos.asLong())) continue;
					if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) return false;
					var state = level.getBlockState(pos);
					if (!(state.getBlock() instanceof ITrackBlock) && !state.getCollisionShape(level, pos).isEmpty()) return false;
				}
			}
		}
		for (Train other : Create.RAILWAYS.trains.values()) {
			if (other == train) continue;
			for (var car : other.carriages) {
				var entity = car.anyAvailableEntity();
				if (entity == null || entity.level() != level || entity.getContraption() == null) continue;
				if (chunks.stream().noneMatch(chunk -> entity.getBoundingBox().intersects(
					chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ(),
					chunk.getMaxBlockX() + 1, level.getMaxBuildHeight(), chunk.getMaxBlockZ() + 1))) continue;
				for (var pos : entity.getContraption().getBlocks().keySet())
					if (visited.contains(BlockPos.containing(entity.toGlobalVector(Vec3.atCenterOf(pos), 1)).asLong())) return false;
			}
		}
		return true;
	}
}
