package net.createteleporters.rift;

import java.util.Random;

/** Seeded silhouette shared by the rift surface, cracks and refraction. */
public final class RiftShape {
	// Height, left edge, right edge. The crown leans away from the longest cut.
	private static final float[][] PROFILE = {
		{0,    -.74f, .77f},
		{.11f, -.97f, .82f},
		{.28f,-1.03f, 1.14f},
		{.60f,-1.39f, 1.0f},
		{.68f,-1.19f, 1.27f},
		{1.16f,-1.32f,1.41f},
		{1.36f,-1.43f, .98f},
		{1.42f,-1.27f,1.14f},
		{1.85f,-1.03f,1.32f},
		{1.97f,-1.29f,1.23f},
		{2.25f,-1.44f,1.43f},
		{2.52f,-1.23f,1.11f},
		{2.64f,-1.34f,1.26f},
		{3.03f, -.91f,1.35f},
		{3.14f,-1.01f,1.03f},
		{3.36f, -.48f, .91f},
		{3.59f, -.15f, .49f},
		{3.66f,  .07f, .55f},
		{4,      .39f, .39f}
	};
	public static final int ROWS = PROFILE.length;

	private final float[] y = new float[ROWS];
	private final float[] left = new float[ROWS];
	private final float[] right = new float[ROWS];

	public RiftShape(int seed) {
		Random random = new Random(seed);
		boolean mirror = random.nextBoolean();
		for (int i = 0; i < ROWS; ++i) {
			y[i] = PROFILE[i][0] + (i == 0 || i == ROWS - 1 ? 0 : (random.nextFloat() - .5f) * .044f);
			float a = PROFILE[i][1] + (random.nextFloat() - .5f) * .12f;
			float b = i == ROWS - 1 ? a : PROFILE[i][2] + (random.nextFloat() - .5f) * .12f;
			left[i] = mirror ? -b : a;
			right[i] = mirror ? -a : b;
		}
	}

	public float y(int row) {
		return y[row];
	}

	public float x(int side, int row) {
		return side < 0 ? left[row] : right[row];
	}
}
