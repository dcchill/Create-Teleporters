package net.createteleporters.client;

import java.util.Random;

import net.createteleporters.rift.RiftShape;

/**
 * Seeded local geometry. The first batch writes depth for the aperture and solid glass.
 * The second contains the seam, fine highlights and the fallback veil.
 */
final class RiftMesh {
	interface Sink {
		void put(float x, float y, float z, float u, float v, int argb);
		void galaxy(float x, float y, float dx, float dy);
		void glow();
	}

	static final class Frame {
		boolean preview, retracting, singlePass, window;
		float cast, close, warn, age, time;
		float pan, tilt, distance;
		int face, rippleSide;
		float ripple;
		float major, minor, dust, effects;
	}

	private static final int ROWS = RiftShape.ROWS;
	private static final int WHITE = 0xfff9eaff;
	private static final int LILAC = 0xffcc96ff;
	private static final int INDIGO = 0xff4c188c;
	private static final int VIOLET = 0xffad59ff;
	private static final int GLASS = 0xff1b092e;

	final int seed;
	private final RiftShape shape;
	private final Shard[] shards = new Shard[RiftCracks.COUNT];
	private final float[] warpSkew = new float[ROWS];
	private RiftCracks cracks;
	private final float[] bevel = new float[ROWS];
	private final float[] phase = new float[32];
	private final float[] speed = new float[32];
	// Two values at each contour knot. The same wave bends the star field, the
	// ghost edges and the nearby glass, without moving the playable aperture.
	private final float[] pressure = new float[2 * ROWS];
	private final float[] offset = new float[2 * ROWS];
	private Sink sink;

	RiftMesh(int seed) {
		this.seed = seed;
		shape = new RiftShape(seed);
		Random random = new Random(seed ^ 0x7d542c11);
		for (int i = 0; i < ROWS; i++) {
			warpSkew[i] = (shape.y(i) - 1.65f) * .09f + (random.nextFloat() - .5f) * .17f;
			bevel[i] = .035f + random.nextFloat() * .115f;
		}
		warpSkew[8] = 0;
		for (int i = 0; i < shards.length; i++) {
			int side = (i & 1) == 0 ? -1 : 1;
			int row = RiftCracks.row(i);
			shards[i] = new Shard(side, shape.x(side, row), shape.y(row), shape.x(side, row + 1),
				shape.y(row + 1), i < RiftCracks.MAIN, random);
		}
		for (int i = 0; i < speed.length; i++) {
			speed[i] = random.nextFloat() * 100;
			phase[i] = random.nextFloat() * 6.28f;
		}
	}

	RiftShape contour() { return shape; }
	float span(Frame f) { return 1 - smooth(.13f, .65f, f.close); }
	float pressure(int side, int row) { return pressure[knot(side, row)]; }
	float splitX(int row) { return cracks.spine[row].x(); }

	void draw(Sink sink, Frame f) {
		this.sink = sink;
		if (cracks == null && (f.preview || f.close > .47f)) cracks = new RiftCracks(shape, seed);
		float width = span(f);
		float release = 1 - smooth(0, .31f, f.close);
		float hairline = f.preview ? f.cast : 1 - smooth(.55f, 1, f.close);
		waves(f);
		if (f.preview || f.close > .47f) split(f, hairline, false);
		if (!f.preview && width > 0) {
			if (!f.window) interior(f, width, false);
			rim(f, width, false);
		}
		for (int i = 0; i < shards.length; i++) {
			float lift = f.preview ? smooth(0, .075f, f.cast - cracks.impact[i]) : 1;
			float size = (i < RiftCracks.MAIN ? f.major : f.minor) * (f.preview ? lift * .75f : width);
			if (size > 0) shard(shards[i], f, size, f.preview ? lift * .54f : release, width,
				pressure[knot(shards[i].side, RiftCracks.row(i))]);
		}
		sink.glow();
		if (f.preview || f.close > .47f) {
			split(f, hairline, true);
			if (f.preview && f.cast > .08f) previewOutline(f);
		}
		if (!f.preview && width > 0) {
			if (!f.window && !f.singlePass) interior(f, width, true);
			rim(f, width, true);
		}
		if (f.major > 0 && f.effects > 0 && f.close < .83f) echoes(f, width);
		if (!f.preview && f.major > 0 && width > 0) {
			branches(f, width);
			if (f.dust > 0) motes(f, width);
		}
		this.sink = null;
	}

	private static int knot(int side, int row) {
		return side < 0 ? row : ROWS + row;
	}

	private void waves(Frame f) {
		float scale = f.major * f.effects;
		if (scale == 0) {
			java.util.Arrays.fill(pressure, 0);
			return;
		}
		float opening = f.preview ? 0 : 1 - smooth(.7f, 7, f.age);
		float collapse = smooth(0, .26f, f.close) * (1 - smooth(.52f, .83f, f.close));
		float rest = 1 - smooth(0, .47f, f.close);
		for (int side = -1; side <= 1; side += 2) {
			float clock = phase[1 + side] + f.time * .071f + f.warn * f.warn * 4;
			for (int i = 0; i < ROWS; i++) {
				int k = knot(side, i);
				float y = shape.y(i);
				float delay = Math.abs(y - 1.56f) * (2.5f + .35f * side) + bevel[i] * 2;
				// A crossing sweeps up and down the nearer edge first. The opposite
				// edge answers more faintly, a few ticks behind.
				float age = f.ripple - delay - (side == f.rippleSide ? 0 : 2.6f);
				float crossing = smooth(-1.6f, 1, age) * (1 - smooth(1, 6.5f, age))
					* (side == f.rippleSide ? 1 : .43f);
				float pulse = opening * smooth(-1.2f, .9f, f.age - delay * .54f);
				float drift = Math.max(0, sin(clock - side * (y * 2.3f + warpSkew[i])));
				float energy = .08f + drift * drift * drift * (.38f + .13f * f.warn);
				float reach = .15f + bevel[i] + .17f * drift;
				if (f.preview) {
					float elapsed = f.cast - cracks.spine[i].arrival();
					float hit = f.retracting ? 0 : 1 - smooth(.01f, .12f, elapsed);
					energy = smooth(0, .035f, elapsed) * Math.min(1, .24f + energy + hit * .55f);
					reach *= .42f + .83f * hit;
				} else {
					energy = Math.min(1, rest * (energy + pulse + crossing) + collapse);
					reach += pulse * f.age * .13f + crossing * .36f + collapse * .25f;
					reach *= 1 - smooth(.39f, .83f, f.close);
				}
				pressure[k] = scale * energy;
				offset[k] = reach;
			}
		}
	}

	// Broken, displaced copies of the seam travel through local depth. A second
	// cool fringe separates from the warm edge only at the crest of a wave.
	private void echoes(Frame f, float width) {
		for (int side = -1; side <= 1; side += 2) {
			float ax = 0, ay = 0, az = 0, a = 0;
			for (int row = 0; row < ROWS; row++) {
				int k = knot(side, row);
				float b = pressure[k];
				float radius = offset[k];
				float x = (f.preview ? splitX(row) : shape.x(side, row) * width) + side * radius;
				float y = shape.y(row) + radius * (.19f * (shape.y(row) - 1.74f) + warpSkew[row]);
				float z = radius * (.32f + bevel[row]) * f.face;
				if (row > 0 && Math.max(a, b) > .08f) {
					float thickness = .017f + f.distance * .0005f;
					line(ax, ay, az, x, y, z, thickness * a, thickness * b,
						alpha(0xffefa0ff, .84f * a), alpha(0xffcb8bff, .84f * b));
					if (f.minor > 0 && Math.max(a, b) > .38f) {
						float shift = side * .093f * f.minor;
						point(ax, ay, az, alpha(INDIGO, .27f * a));
						point(x, y, z, alpha(INDIGO, .27f * b));
						point(x + shift * b, y, z * .38f, alpha(LILAC, .08f * b));
						point(ax + shift * a, ay, az * .38f, alpha(LILAC, .08f * a));
						line(ax + shift * a, ay, az * .38f, x + shift * b, y, z * .38f,
							.011f * a, .011f * b, alpha(0xff9ddaff, .66f * a), alpha(0xffb1ebff, .66f * b));
					}
				}
				ax = x;
				ay = y;
				az = z;
				a = b;
			}
		}
	}

	// The fallback uses two vertical strips from the original rift atlas.
	private void interior(Frame f, float width, boolean veil) {
		float u = veil ? .734f + f.pan * .011f : .234f + f.pan * .035f;
		float v = veil ? f.time * -.0022f + f.tilt * .017f : f.time * .0007f + f.tilt * .052f;
		float step = veil ? -.203f : -.243f;
		float z = veil ? f.face * .002f : 0;
		for (int row = 1; row < ROWS; row++) {
			for (int corner = 0; corner < 4; corner++) {
				int i = corner < 2 ? row - 1 : row;
				int side = corner == 0 || corner == 3 ? -1 : 1;
				float x = shape.x(side, i) * width;
				float y = shape.y(i);
				float bend = pressure[knot(side, i)] * (veil ? -.49f : 1);
				// The galaxy shader projects both planes. Only pass the local pressure displacement.
				if (f.singlePass)
					sink.galaxy(x, y, -side * .22f * bend, (y - 1.62f) * .18f * bend);
				else
					sink.put(x, y, z, u + x * .128f - side * .039f * bend,
						v + y * step + (1.62f - y) * .044f * bend, 0xffffffff);
			}
		}
	}

	private void rim(Frame f, float width, boolean glow) {
		float seam = .014f + Math.min(.045f, f.distance * .0008f);
		float burst = (1 - smooth(0, 7, f.age)) * f.effects;
		float tension = smooth(0, .16f, f.warn);
		float warning = tension * (.58f + .42f * cos(f.warn * 18.85f));
		int tint = 0xff000000 | (int) (173 + 82 * warning) << 16
			| (int) (89 + 27 * warning) << 8 | (int) (255 - 43 * warning);
		// The sustained pink shift also warns distant players without extra geometry or audio.
		int ridge = 0xfff90000 | (int) (234 - 119 * tension) << 8 | (int) (255 - 71 * tension);
		for (int side = -1; side <= 1; side += 2) {
			float ax = shape.x(side, 0) * width;
			float ay = shape.y(0);
			float outer = ax + bevel[0] * side * width;
			for (int row = 1; row < ROWS; row++) {
				float bx = shape.x(side, row) * width;
				float by = shape.y(row);
				float hit = f.rippleSide == side ? 1 - smooth(0, 6, Math.abs(by - 1.5f) * 3 + f.ripple) : 0;
				float edge = bx + bevel[row] * side * width * (1 + .86f * hit + .58f * burst);
				if (glow) {
					float weight = seam * (1 + .6f * warning + burst + hit);
					float z = f.face * .012f;
					line(ax, ay, z, bx, by, z, weight, weight * (.56f + bevel[row] * 4), WHITE, ridge);
					if (f.major > 0) {
						float falloff = side * (.065f + f.major * .065f + .14f * burst + .1f * hit);
						int color = alpha(tint, .61f * f.major);
						point(ax, ay, z, color);
						point(bx, by, z, color);
						point(bx + falloff, by, z, tint & 0xffffff);
						point(ax + falloff, ay, z, tint & 0xffffff);
					}
				} else {
					// The bevel projects on both sides. The bright ridge meets the core at z=0.
					for (int face = -1; face <= 1; face += 2) {
						point(ax, ay, 0, LILAC);
						point(bx, by, 0, tint);
						point(edge, by, bevel[row] * face * .68f, INDIGO);
						point(outer, ay, bevel[row - 1] * face * .68f, (row & 1) == 0 ? GLASS : tint);
					}
				}
				outer = edge;
				ax = bx;
				ay = by;
			}
		}
		if (glow) {
			for (int side = -1; side <= 1; side += 2) {
				float x = side * width * .33f, y = side == 1 ? .081f : .043f, z = f.face * .017f;
				line(0, .008f, z, x, y, z, seam, seam * .68f, WHITE, LILAC);
				line(x, y, z, shape.x(side, 0) * width, .008f, z, seam * .68f, seam, LILAC, WHITE);
				// Forks continue below the lower edge only when cast in free air.
				line(x, y, z, side * width * .51f, -.36f, 0, .024f, .002f, WHITE, tint);
			}
		}
	}

	// Trace the actual footprint while the caster can still choose the size.
	private void previewOutline(Frame f) {
		float strength = smooth(.08f, .16f, f.cast) * (.45f + .55f * f.cast);
		for (int side = -1; side <= 1; side += 2) {
			for (int i = 1; i < ROWS; ++i) {
				float y = shape.y(i);
				float glow = .42f + .26f * f.effects * sin(f.time * .16f - y * 3.14f * side);
				float z = .003f * f.face;
				line(shape.x(side, i - 1), shape.y(i - 1), z, shape.x(side, i), y, z,
					.009f, .005f, alpha(LILAC, glow * strength), alpha(VIOLET, glow * strength));
			}
		}
	}

	// Reveal each segment along its fixed path. Completed joints stay put while the next tip advances.
	private void split(Frame f, float progress, boolean glow) {
		if (progress <= 0) return;
		float wake = smooth(0, .075f, progress);
		float flare = f.preview && !f.retracting ? f.effects * (1 - smooth(.95f, 1, progress)) : 0;
		float z = glow ? f.face * .006f : 0;
		for (var cut : cracks.segments) {
			if (progress <= cut.start()) continue;
			boolean spine = cut.detail() == 0;
			if (!spine && !f.preview) break;
			float detail = spine ? 1 : cut.detail() == 1 ? f.major : f.minor;
			if (detail <= 0) continue;
			var a = cut.from();
			var b = cut.to();
			float t = smooth(cut.start(), b.arrival(), progress);
			float x = a.x() + (b.x() - a.x()) * t;
			float y = a.y() + (b.y() - a.y()) * t;
			float heat = flare * (1 - smooth(0, .068f, progress - b.arrival()));
			float weight = detail * wake * (spine ? .62f + .38f * progress : 1) * (1 + .42f * heat);
			float w = cut.width() * weight;
			float tip = cut.taper() * weight * t;
			if (glow) {
				int base = spine || heat > .5f ? WHITE : LILAC;
				line(a.x(), a.y(), z, x, y, z, w, tip, base, spine || heat > .1f ? WHITE : VIOLET);
				if (spine) diamond(a.x(), a.y(), z, w * .92f, WHITE);
				if (heat > 0 && cut.detail() < 2) {
					float spark = w * heat * t;
					diamond(x, y, z * 2, spark * 1.63f, alpha(LILAC, .55f * heat));
					diamond(x, y, z * 2, spark, WHITE);
				}
			} else {
				// A dark fissure under each lavender edge keeps the forks legible in daylight.
				line(a.x(), a.y(), 0, x, y, 0, w * 2.65f, tip * 2.4f, GLASS, INDIGO);
				if (cut.detail() < 2) diamond(a.x(), a.y(), 0, w * 2.36f, GLASS);
			}
		}
		float point = .052f * wake * (1 - smooth(.12f, .38f, progress));
		if (glow && point > 0) diamond(0, shape.y(8), .01f * f.face, point, WHITE);
	}

	private void branches(Frame f, float width) {
		float reach = (1 - .69f * f.warn) * width;
		for (int i = 0; i < shards.length; ++i) {
			float lod = i < RiftCracks.MAIN ? f.major : f.minor;
			if (lod <= 0) continue;
			Shard piece = shards[i];
			float length = reach * lod;
			if (length <= 0) continue;
			float x = piece.ax * width;
			float y = piece.ay;
			float z = .014f * f.face;
			float dx = piece.side * length * (.45f + bevel[RiftCracks.row(i)] * 2.9f);
			float dy = (piece.ay - 1.82f) * length * .31f;
			float mx = x + dx * .52f, my = y + dy * .5f + piece.skew * .19f;
			float weight = .016f * length;
			line(x, y, z, mx, my, z, weight, weight * .52f, WHITE, VIOLET);
			line(mx, my, z, x + dx, y + dy, z, weight * .54f, 0, LILAC, INDIGO);
			if (i < RiftCracks.MAIN && f.minor > 0) {
				line(mx, my, z, mx + dx * .12f, my + dy * .57f, z, weight * .45f * f.minor, 0, LILAC, VIOLET);
			}
		}
		if (f.dust == 0) return;
		for (int i = 0; i < 2; i++) {
			float cycle = f.time / (i == 0 ? 63 : 79) + phase[i];
			float strength = 1 - smooth(0, .08f, cycle - (float) Math.floor(cycle));
			float size = strength * .014f * (i == 0 ? f.major : f.minor) * width * f.effects;
			if (size <= 0) continue;
			Shard piece = shards[2 * Math.floorMod((int) cycle, 4) + i];
			float x = piece.ax * width, y = piece.ay;
			Point tip = piece.a;
			float mx = (tip.x + x) * .5f, my = (tip.y + y) * .5f + .054f;
			line(x, y, 0, mx, my, tip.z * .6f, size, size * .55f, WHITE, LILAC);
			line(mx, my, tip.z * .6f, tip.x, tip.y, tip.z, size * .55f, size, LILAC, WHITE);
		}
	}

	private void motes(Frame f, float width) {
		int count = (int) ((10 * f.major + 22 * f.minor) * f.dust);
		for (int i = 0; i < count; i++) {
			Shard edge = shards[i % shards.length];
			float t = f.time / (24 + speed[i] * .44f) + phase[i];
			float inward = t - (float) Math.floor(t);
			float radius = (1 - inward) * .96f;
			float x = (edge.ax + radius * edge.side) * width;
			float y = edge.ay + radius * cos(phase[i] + inward * 3);
			float size = .029f * (1 - Math.abs(2 * inward - 1)) * width;
			diamond(x, y, radius * edge.depth, size, i % 3 == 0 ? WHITE : VIOLET);
		}
	}

	private void shard(Shard s, Frame f, float size, float release, float width, float pull) {
		float pulse = f.time * s.rate + s.phase + f.warn * f.warn * 5.7f;
		float pause = cos(pulse + .83f * sin(pulse));
		float tug = Math.max(0, cos(pulse * 1.9f + 2.5f));
		tug *= tug;
		float launch = f.preview ? 0 : (1 - smooth(0, 7, f.age)) * f.effects;
		float distance = release * (1 + .48f * launch - .37f * tug * tug - .28f * f.warn) * (1 - .77f * pull);
		float angle = distance * (.43f * pause + .58f * s.skew) + s.side * .44f * pull * release;
		float roll = distance * .37f * sin(pulse * .68f);
		float x = (f.preview ? .93f : width) * s.x + distance * s.side * s.offset;
		float y = s.y + distance * (.075f * pause + (s.y - 1.75f) * .065f);
		float z = distance * s.depth;
		float ca = cos(angle), sa = sin(angle), cr = cos(roll), sr = sin(roll);
		s.a.set(x, y, z, size * (s.ax - s.x), size * (s.ay - s.y), 0, ca, sa, cr, sr);
		s.b.set(x, y, z, size * (s.bx - s.x), size * (s.by - s.y), 0, ca, sa, cr, sr);
		s.c.set(x, y, z, size * (s.cx - s.x), size * (s.cy - s.y), 0, ca, sa, cr, sr);
		s.front.set(x, y, z, 0, 0, size * .069f, ca, sa, cr, sr);
		s.back.set(x, y, z, 0, 0, -size * .069f, ca, sa, cr, sr);
		for (int face = -1; face <= 1; face += 2) {
			Point pivot = face == 1 ? s.front : s.back;
			// Chamfer the freshly exposed cut on both faces. Its narrow glint moves with the glass.
			s.edgeA.inset(s.a, pivot, .18f);
			s.edgeB.inset(s.b, pivot, .065f);
			point(s.a.x, s.a.y, s.a.z, WHITE);
			point(s.b.x, s.b.y, s.b.z, VIOLET);
			point(s.edgeB.x, s.edgeB.y, s.edgeB.z, LILAC);
			point(s.edgeA.x, s.edgeA.y, s.edgeA.z, LILAC);
			triangle(s.edgeA, s.edgeB, pivot, VIOLET, INDIGO, GLASS);
			triangle(s.b, s.c, pivot, INDIGO, VIOLET, GLASS);
			triangle(s.c, s.a, pivot, GLASS, INDIGO, 0xff110622);
		}
	}

	private static final class Point {
		float x, y, z;

		void inset(Point a, Point b, float t) {
			x = a.x + t * (b.x - a.x);
			y = a.y + t * (b.y - a.y);
			z = a.z + t * (b.z - a.z);
		}

		void set(float tx, float ty, float tz, float x, float y, float z, float ca, float sa, float cr, float sr) {
			float rx = cr * x - sr * y;
			this.x = tx + ca * rx - sa * z;
			this.y = ty + sr * x + cr * y;
			this.z = tz + sa * rx + ca * z;
		}
	}

	private static final class Shard {
		final int side;
		final float ax, ay, bx, by, cx, cy, x, y, depth, skew, rate, phase, offset;
		final Point a = new Point(), b = new Point(), c = new Point(), front = new Point(), back = new Point();
		final Point edgeA = new Point(), edgeB = new Point();

		Shard(int side, float ax, float ay, float bx, float by, boolean large, Random random) {
			this.side = side;
			this.ax = ax;
			this.ay = ay;
			this.bx = bx;
			this.by = by;
			skew = random.nextFloat() * 2 - 1;
			float dx = bx - ax, dy = by - ay;
			float depthScale = side * (large ? .26f + random.nextFloat() * .28f : .23f)
				/ (float) Math.sqrt(dx * dx + dy * dy);
			cx = (ax + bx) * .5f + dy * depthScale + skew * .3f * dx;
			cy = (ay + by) * .5f - dx * depthScale + skew * .3f * dy;
			x = (ax + bx + cx) / 3;
			y = (ay + by + cy) / 3;
			depth = (.26f + random.nextFloat() * .48f) * (random.nextBoolean() ? 1 : -1);
			phase = random.nextFloat() * 6.28f;
			rate = .019f + random.nextFloat() * .027f;
			offset = .13f + random.nextFloat() * (large ? .23f : .52f);
		}
	}

	private void triangle(Point a, Point b, Point c, int ca, int cb, int cc) {
		point(a.x, a.y, a.z, ca);
		point(b.x, b.y, b.z, cb);
		point(c.x, c.y, c.z, cc);
		point(c.x, c.y, c.z, cc);
	}

	private void diamond(float x, float y, float z, float size, int color) {
		point(x - size, y, z, color);
		point(x, y + size * 1.6f, z, color);
		point(x + size, y, z, color);
		point(x, y - size * 1.6f, z, color);
	}

	private void line(float x, float y, float z, float ex, float ey, float ez, float a, float b, int start, int end) {
		float dx = ex - x, dy = ey - y;
		float length = (float) Math.sqrt(dx * dx + dy * dy);
		if (length < .0001f) return;
		dx /= length;
		dy /= length;
		point(x - a * dy, y + a * dx, z, start);
		point(ex - b * dy, ey + b * dx, ez, end);
		point(ex + b * dy, ey - b * dx, ez, end);
		point(x + a * dy, y - a * dx, z, start);
	}

	private void point(float x, float y, float z, int color) {
		sink.put(x, y, z, .986f, .5f, color);
	}

	private static float smooth(float start, float end, float value) {
		float t = Math.clamp((value - start) / (end - start), 0, 1);
		return t * t * (3 - 2 * t);
	}

	private static int alpha(int color, float opacity) {
		return color & 0xffffff | (int) (255 * opacity) << 24;
	}

	private static float sin(float a) { return (float) Math.sin(a); }
	private static float cos(float a) { return (float) Math.cos(a); }
}
