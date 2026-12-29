package net.createteleporters.rift;

import java.util.Random;

/** Seeded silhouette shared by the rift surface, cracks and refraction. */
public final class RiftShape {
	// The fracture animation starts at row 8 and uses all 19 rows for its timing.
	public static final int ROWS = 19;

	private final float[] y = new float[ROWS];
	private final float[] left = new float[ROWS];
	private final float[] right = new float[ROWS];

	public RiftShape(int seed) {
		Random random = new Random(seed);
		// Jitter within separate height bands so neighboring strips never cross.
		for (int i = 1; i < ROWS - 1; i++) {
			y[i] = i == 8 ? 1.85f : (i + random.nextFloat(-.37f, .37f)) * 4 / (ROWS - 1);
		}
		y[ROWS - 1] = 4;
		float tip = random.nextFloat(.08f, .78f) * (random.nextBoolean() ? 1 : -1);
		generateEdge(random, left, -1, tip);
		generateEdge(random, right, 1, tip);
	}

	private void generateEdge(Random random, float[] edge, int side, float tip) {
		float base = random.nextFloat(.55f, 1.05f);
		float flare = random.nextFloat(.35f, 1.05f);
		float shoulder = random.nextFloat(2.45f, 3.35f);
		float width = random.nextFloat(1.16f, 1.35f);
		edge[0] = side * base;
		for (int i = 1; i < ROWS - 1; i++) {
			float radius = base + (width - base) * Math.min(1, y[i] / flare);
			float jagged = Math.min(1.5f, radius + random.nextFloat(-.32f, .25f));
			float taper = Math.max(0, (y[i] - shoulder) / (4 - shoulder));
			edge[i] = side * jagged * (1 - taper) + tip * taper;
		}
		edge[ROWS - 1] = tip;
	}

	public float y(int row) {
		return y[row];
	}

	public float x(int side, int row) {
		return side < 0 ? left[row] : right[row];
	}
}
