package net.createteleporters.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Voronoi cells cut from the pane. Closely spaced seeds at the hit create small splinters. */
final class GlassFracture {
	static final float MAX_DEPTH = 1.2f;
	record Point(float x, float y) {}
	record Shard(List<Point> corners, float x, float y, float dx, float dy, float dz, float spin, float tilt, float delay) {}
	final List<Shard> shards = new ArrayList<>();

	GlassFracture(int width, int height, float x, float y, long seed) {
		var random = new Random(seed);
		x = Math.clamp(x, .1f, width - .1f);
		y = Math.clamp(y, .1f, height - .1f);
		var sites = new ArrayList<Point>();
		sites.add(new Point(x, y));
		for (int ring = 0; ring < 4; ring++) {
			int count = 7 + ring * 3;
			float radius = switch (ring) {
				case 0 -> .22f;
				case 1 -> .62f;
				case 2 -> 1.28f;
				default -> 2.4f;
			};
			for (int i = 0; i < count; i++) {
				double angle = (i + random.nextFloat(.05f, .95f)) * 2 * Math.PI / count;
				float r = radius * random.nextFloat(.78f, 1.18f);
				float sx = x + (float) Math.cos(angle) * r, sy = y + (float) Math.sin(angle) * r;
				if (sx > 0 && sx < width && sy > 0 && sy < height) sites.add(new Point(sx, sy));
			}
		}
		for (Point site : sites) {
			List<Point> cell = List.of(new Point(0, 0), new Point(width, 0), new Point(width, height), new Point(0, height));
			for (Point other : sites) if (other != site) cell = clip(cell, site, other);
			float cx = 0, cy = 0;
			boolean pinned = false;
			for (Point p : cell) {
				cx += p.x;
				cy += p.y;
				pinned |= p.x < .001f || p.y < .001f || p.x > width - .001f || p.y > height - .001f;
			}
			cx /= cell.size();
			cy /= cell.size();
			float distance = (float) Math.hypot(cx - x, cy - y);
			float force = pinned ? 0 : Math.clamp(1 - distance / 2, 0, 1);
			float push = force * .44f / Math.max(.19f, distance);
			shards.add(new Shard(cell, cx, cy, (cx - x) * push, (cy - y) * push,
				force * random.nextFloat(.52f, .96f) * (random.nextBoolean() ? 1 : -1),
				force * random.nextFloat(-1.6f, 1.6f), force * random.nextFloat(-2.3f, 2.3f),
				Math.min(3, distance * 1.5f)));
		}
	}

	// Keep the half of the polygon nearer to a than b.
	private static List<Point> clip(List<Point> cell, Point a, Point b) {
		float nx = b.x - a.x, ny = b.y - a.y;
		float limit = ((a.x + b.x) * nx + (a.y + b.y) * ny) * .5f;
		var result = new ArrayList<Point>(cell.size() + 1);
		Point prev = cell.getLast();
		float before = nx * prev.x + ny * prev.y - limit;
		for (Point p : cell) {
			float after = nx * p.x + ny * p.y - limit;
			if ((before < 0) != (after < 0)) {
				float t = before / (before - after);
				result.add(new Point(prev.x + (p.x - prev.x) * t, prev.y + (p.y - prev.y) * t));
			}
			if (after <= 0) result.add(p);
			prev = p;
			before = after;
		}
		return result;
	}

	static float travel(float age, float delay) {
		float t = Math.clamp((age - delay - 1) / 6, 0, 1);
		float back = Math.clamp((age - 8) / 8, 0, 1);
		return t * (2 - t) * (1 - back * back * (3 - 2 * back));
	}
}
