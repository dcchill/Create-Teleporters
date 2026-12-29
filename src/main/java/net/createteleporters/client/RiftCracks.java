package net.createteleporters.client;

import net.createteleporters.rift.RiftShape;

import java.util.ArrayList;
import java.util.Random;

/** A seeded fracture tree. Times are fractions of a full charge, so any frame can be reconstructed. */
final class RiftCracks {
	// The break runs up and down from knot 8 independently. Groups of close arrival times
	// give short bursts separated by pauses. The last forks run almost to full charge.
	private static final float[] ARRIVAL = {
		.79f, .76f, .60f, .575f, .54f, .365f, .32f, .105f, 0,
		.04f, .18f, .21f, .39f, .42f, .46f, .63f, .66f, .80f, .84f
	};
	private static final float[] BEND = {
		-.26f, -.40f, -.15f, -.24f, .035f, .18f, -.065f, -.29f, 0,
		-.14f, .21f, .32f, .08f, -.14f, .10f, -.015f, .29f, .17f, .39f
	};
	// Each branch ends at a shard on the contour, alternating left and right.
	// The main branches start at a spine row, the rest at a bend in an earlier branch.
	private record Branch(int row, int source, float start) {}
	static final int MAIN = 8;
	private static final Branch[] BRANCHES = {
		new Branch(4, 7, .27f), new Branch(7, 8, .16f), new Branch(10, 8, .09f), new Branch(12, 9, .24f),
		new Branch(14, 11, .46f), new Branch(2, 6, .39f), new Branch(2, 4, .63f), new Branch(10, 10, .34f),
		new Branch(8, 2, .375f), new Branch(4, 5, .67f), new Branch(12, 4, .615f), new Branch(15, 3, .64f),
		new Branch(16, 4, .765f), new Branch(6, 1, .56f), new Branch(5, 0, .50f), new Branch(17, 11, .80f)
	};
	static final int COUNT = BRANCHES.length;
	static int row(int i) { return BRANCHES[i].row; }

	record Joint(float x, float y, float arrival) {}
	record Segment(Joint from, Joint to, float start, float width, float taper, int detail) {}

	final Joint[] spine = new Joint[RiftShape.ROWS];
	final Segment[] segments;
	final float[] impact = new float[COUNT];

	RiftCracks(RiftShape shape, int seed) {
		var random = new Random(seed ^ 0x4296c1ae);
		var lines = new ArrayList<Segment>();
		float lean = Math.signum(shape.x(1, spine.length - 1));
		for (int i = 0; i < spine.length; ++i) {
			float x = lean * (BEND[i] + random.nextFloat(-.073f, .073f));
			x = Math.clamp(x, shape.x(-1, i), shape.x(1, i));
			spine[i] = new Joint(i == 8 ? 0 : x, shape.y(i), ARRIVAL[i]);
		}
		for (int i = 0; i < spine.length; ++i) {
			if (i == 8) continue;
			Joint a = spine[i < 8 ? i + 1 : i - 1], b = spine[i];
			float start = Math.max(a.arrival, b.arrival - random.nextFloat(.032f, .066f));
			lines.add(new Segment(a, b, start, random.nextFloat(.018f, .031f), .014f, 0));
		}

		Joint[] bends = new Joint[COUNT];
		for (int i = 0; i < COUNT; ++i) {
			Branch branch = BRANCHES[i];
			boolean main = i < MAIN;
			Joint root = main ? spine[branch.source] : bends[branch.source];
			float start = Math.max(root.arrival, branch.start + random.nextFloat(-.025f, .025f));
			float duration = Math.min(.96f - start, random.nextFloat(.14f, .21f));
			impact[i] = start + duration;
			int side = (i & 1) == 0 ? -1 : 1;
			Joint tip = new Joint(shape.x(side, branch.row), shape.y(branch.row), impact[i]);
			float dx = tip.x - root.x, dy = tip.y - root.y;
			float kink = random.nextFloat(.11f, .21f) * (random.nextBoolean() ? -1 : 1);
			Joint a = bend(root, dx, dy, random.nextFloat(.23f, .39f), kink, start + duration * .22f);
			Joint b = bend(root, dx, dy, random.nextFloat(.43f, .58f), -.45f * kink, start + duration * .38f);
			Joint c = bend(root, dx, dy, random.nextFloat(.64f, .84f), .65f * kink, start + duration * .82f);
			bends[i] = random.nextBoolean() ? a : b;
			float w = main ? .015f : .009f;
			int detail = main ? 1 : 2;
			lines.add(new Segment(root, a, start, w, .75f * w, detail));
			lines.add(new Segment(a, b, a.arrival, .78f * w, .64f * w, detail));
			lines.add(new Segment(b, c, start + duration * .64f, .65f * w, .49f * w, detail));
			lines.add(new Segment(c, tip, c.arrival, .51f * w, .002f, detail));

			// A short splinter continues past the elbow before the main break changes course.
			Joint barb = bend(a, dx, dy, .09f, .83f * kink, b.arrival);
			Joint end = bend(a, dx, dy, .30f, 1.15f * kink, c.arrival);
			lines.add(new Segment(a, barb, a.arrival, .47f * w, .34f * w, 2));
			lines.add(new Segment(barb, end, barb.arrival, .35f * w, 0, 2));

			// A second snap runs just past the silhouette as the rim fragment comes loose.
			if (main) {
				float rise = (tip.y - 1.85f) * .21f;
				Joint spur = bend(tip, side * .46f, rise, .45f, kink * 1.6f, tip.arrival + .035f);
				Joint point = bend(tip, side * .46f, rise, 1, -.52f * kink, tip.arrival + .092f);
				lines.add(new Segment(tip, spur, tip.arrival, .009f, .006f, 2));
				lines.add(new Segment(spur, point, tip.arrival + .053f, .006f, 0, 2));
			}
		}
		segments = lines.toArray(Segment[]::new);
	}

	private static Joint bend(Joint from, float dx, float dy, float along, float across, float arrival) {
		return new Joint(from.x + dx * along - dy * across, from.y + dy * along + dx * across, arrival);
	}
}
