package net.createteleporters.rift;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import java.util.ArrayList;
import java.util.List;
import net.createteleporters.integration.train.PortalCarriageEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/** A single cross-section travels from the first block of the train to the last.
 * Distances are measured behind the leading wheel in the direction of travel. */
final class WarpExit {
	static final int MAX_TICKS = 48;
	private final WarpRoute route;
	private final List<Section> sections = new ArrayList<>();
	private double first = Double.POSITIVE_INFINITY;
	private double last = Double.NEGATIVE_INFINITY;

	WarpExit(WarpRoute route) {
		this.route = route;
	}

	// Create's local axis has the front bogey at zero and the rear at -bogeySpacing.
	record Section(Carriage car, double anchor, int min, int max) {
		int seam(double distance, boolean reverse) {
			int row = Mth.floor((reverse ? distance - anchor : anchor - distance) + .5);
			// Keep one extra row after the last block for client wheel interpolation.
			if (row < min - (reverse ? 0 : 1)) return Integer.MIN_VALUE;
			if (row > max + (reverse ? 1 : 0)) return Integer.MAX_VALUE;
			return row;
		}

		void bounds(ServerLevel level, int lower, int upper) {
			var portion = car.getDimensionalIfPresent(level.dimension());
			if (portion == null) return;
			var entity = portion.entity.get();
			if (entity == null) return;
			var warp = (PortalCarriageEntity)entity;
			if (warp.ctp$warpMin() != lower || warp.ctp$warpMax() != upper)
				warp.ctp$warpBounds(lower, upper);
		}
	}

	void add(Carriage car, double anchor, int min, int max) {
		sections.add(new Section(car, anchor, min, max));
		first = Math.min(first, anchor + (route.reverse() ? min : -max));
		last = Math.max(last, anchor + (route.reverse() ? max : -min));
	}

	double frontOverhang() {
		return Math.max(0, .5 - first);
	}

	void position(RiftEntity rift, double retreat) {
		double at = route.distance() - WarpRoute.APPROACH - first - retreat;
		// Bodywork can overhang the last wheel beyond the surveyed rail.
		double onTrack = Mth.clamp(at, route.legs().getFirst().start(), route.distance());
		var wheel = route.wheel(onTrack, false);
		if (wheel != null) rift.positionOnTrack(wheel, (at - onTrack) * (route.reverse() ? -1 : 1));
	}

	boolean tick(ServerLevel level, Train train, RiftEntity rift) {
		if (rift.isRemoved() || rift.phase() != RiftEntity.OPEN || train.graph != route.graph()
			|| train.navigation.destination != route.station() || train.invalid || train.derailed) return false;

		long age = level.getGameTime() - rift.phaseStart();
		double travel = Mth.clamp(WarpRoute.APPROACH - train.navigation.distanceToDestination, 0, WarpRoute.APPROACH);
		// Keep the tear stationary while the train rolls through. Sweep it back
		// along the rails for a long or stalled train, even on a curved approach.
		double span = last - first + 2;
		double passed = Math.max(travel, age * Math.max(.35, span / MAX_TICKS));
		if (passed >= span) return false;
		position(rift, passed - travel);
		for (var section : sections) {
			int row = section.seam(first + passed, route.reverse());
			section.bounds(level, route.reverse() ? Integer.MIN_VALUE : row, route.reverse() ? row : Integer.MAX_VALUE);
		}
		return true;
	}

	void clear(ServerLevel level) {
		for (var section : sections) section.bounds(level, Integer.MIN_VALUE, Integer.MAX_VALUE);
	}
}
