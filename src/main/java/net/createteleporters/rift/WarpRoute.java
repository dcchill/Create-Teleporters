package net.createteleporters.rift;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.station.GlobalStation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.world.phys.Vec3;

/** Distances increase in the direction of travel, even when driving from the rear cab. */
record WarpRoute(TrackGraph graph, boolean reverse, List<Leg> legs, GlobalStation station, double distance) {
	static final double APPROACH = 24;
	private static final Vec3 UP = new Vec3(0, 1, 0);

	record Leg(TrackEdge edge, double start, boolean junction) {
		double end() { return start + edge.getLength(); }
	}

	static WarpRoute find(Train train) {
		boolean reverse = train.speed < 0;
		var nose = reverse ? train.carriages.getLast().getTrailingPoint() : train.carriages.getFirst().getLeadingPoint();
		TrackGraph graph = train.graph;
		TrackEdge edge = reverse ? opposite(graph, nose.edge) : nose.edge;
		if (edge == null) return null;
		double start = reverse ? nose.position - edge.getLength() : -nose.position;
		var visited = new HashSet<TrackEdge>();
		var legs = new ArrayList<Leg>();
		boolean junction = false;
		while (edge != null && !edge.isInterDimensional() && edge.getLength() > 0) {
			// Only the part ahead of the nose was searched on the first pass.
			// A circuit can return to a station on the other part of that edge.
			boolean repeated = !visited.add(edge);
			if (repeated && edge != legs.getFirst().edge()) return null;
			legs.add(new Leg(edge, start, junction));
			for (var point : edge.getEdgeData().getPoints()) {
				double at = start + point.getLocationOn(edge);
				if (at <= 0) continue;
				if (point instanceof GlobalStation stop && stop.isPrimary(edge.node2))
					return new WarpRoute(graph, reverse, legs, stop, at);
				if (!point.canNavigateVia(edge.node2)) return null;
			}
			if (repeated) return null;
			// Use exactly the candidates (including their iteration order) that Create offers the driver.
			var options = new ArrayList<Map.Entry<TrackNode, TrackEdge>>();
			for (var entry : graph.getConnectionsFrom(edge.node2).entrySet()) {
				if (entry.getKey() != edge.node1 && edge.canTravelTo(entry.getValue())) options.add(entry);
			}
			if (options.isEmpty()) return null;
			junction = options.size() > 1;
			var choice = options.getFirst();
			if (junction) {
				var scout = new TravellingPoint();
				scout.edge = reverse ? opposite(graph, edge) : edge;
				if (scout.edge == null) return null;
				choice = scout.steer(train.manualSteer, UP).apply(graph, Pair.of(!reverse, options));
			}
			start += edge.getLength();
			edge = choice.getValue();
		}
		return null;
	}

	private static TrackEdge opposite(TrackGraph graph, TrackEdge edge) {
		return edge == null ? null : graph.getConnectionsFrom(edge.node2).get(edge.node1);
	}

	// For a short hop the tail may still lie behind the current nose. Follow the actual
	// wheels back through junctions instead of guessing which branch the train came from.
	boolean includeTail(Train train, double length) {
		double required = distance - APPROACH - length;
		if (legs.getFirst().start <= required) return true;
		List<TravellingPoint> wheels = new ArrayList<>();
		train.forEachTravellingPoint(wheels::add);
		if (reverse) java.util.Collections.reverse(wheels);
		int index = 0;
		while (legs.getFirst().start > required) {
			Leg first = legs.getFirst();
			var edge = first.edge;
			while (index < wheels.size() && (reverse ? opposite(graph, wheels.get(index).edge) : wheels.get(index).edge) == edge)
				index++;
			if (index == wheels.size()) return false;
			var target = wheels.get(index);
			var options = new ArrayList<Map.Entry<TrackNode, TrackEdge>>();
			for (var entry : graph.getConnectionsFrom(edge.node1).entrySet()) {
				TrackEdge previous = opposite(graph, entry.getValue());
				if (entry.getKey() != edge.node2 && previous != null && previous.canTravelTo(edge)) options.add(entry);
			}
			if (options.isEmpty()) return false;
			var next = options.getFirst();
			if (options.size() > 1) {
				var scout = new TravellingPoint(edge.node1, edge.node2, edge, 0, false);
				boolean[] found = {false};
				next = scout.follow(target, success -> found[0] = success).apply(graph, Pair.of(false, options));
				if (!found[0]) return false;
			}
			var previous = opposite(graph, next.getValue());
			if (previous == null || previous.isInterDimensional() || previous.getLength() <= 0) return false;
			legs.addFirst(new Leg(previous, first.start - previous.getLength(), false));
		}
		return true;
	}

	TravellingPoint wheel(double at, boolean upsideDown) {
		int lo = 0, hi = legs.size() - 1;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (legs.get(mid).end() < at) lo = mid + 1;
			else hi = mid;
		}
		Leg leg = legs.get(lo);
		TrackEdge edge = leg.edge;
		if (at < leg.start - 1e-5 || at > leg.end() + 1e-5) return null;
		var wheel = new TravellingPoint(edge.node1, edge.node2, edge, at - leg.start, upsideDown);
		if (reverse) wheel.reverse(graph);
		return wheel.edge == null ? null : wheel;
	}

	DiscoveredPath approach() {
		List<Couple<TrackNode>> turns = new ArrayList<>();
		for (Leg leg : legs) {
			if (leg.junction && leg.start >= distance - APPROACH)
				turns.add(Couple.create(leg.edge.node1, leg.edge.node2));
		}
		return new DiscoveredPath(reverse ? -APPROACH : APPROACH, APPROACH, turns, station);
	}
}
