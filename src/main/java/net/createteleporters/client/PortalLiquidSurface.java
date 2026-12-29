package net.createteleporters.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** One opening wave, up to eight train waves, and the most recent entity crossing. */
final class PortalLiquidSurface {
	static final float MAX_DISPLACEMENT = 1.12f;
	private static final int RIPPLE_TICKS = 32;
	private static final int OPENING_TICKS = 48;
	private final float[] x = new float[9], y = new float[9], radius = new float[9], amplitude = new float[9];
	private int waves;
	private float speed, width;
	private float entryX, entryY, entryRadius, entryAmplitude;

	boolean update(CompoundTag data, long now, float partial, int min, int columns, int rows) {
		waves = 0;
		entryAmplitude = 0;
		if (data.contains("portalRippleTime")) {
			float age = now - data.getLong("portalRippleTime") + partial;
			if (age >= 0 && age < RIPPLE_TICKS) {
				entryX = data.getFloat("portalRippleHorizontal") - min;
				entryY = data.getFloat("portalRippleY") - 1;
				entryRadius = age * .23f;
				entryAmplitude = .22f * (1 - age / RIPPLE_TICKS) * Math.min(1, age / 3);
			}
		}
		float extent = (float) Math.hypot(columns, rows) * .5f;
		speed = (extent + 1.5f) / 40;
		width = .6f + extent * .12f;
		if (data.contains("portalOpeningTime"))
			add(columns * .5f, rows * .5f, now - data.getLong("portalOpeningTime") + partial);
		if (data.contains("portalTrainRipples")) {
			var trains = data.getList("portalTrainRipples", Tag.TAG_COMPOUND);
			for (int i = trains.size() - 1; i >= 0 && i >= trains.size() - 8; --i) {
				var train = trains.getCompound(i);
				float age = now - train.getLong("Time") + partial;
				if (age >= OPENING_TICKS) break;
				add(train.getFloat("Horizontal") - min, train.getFloat("Y") - 1, age);
			}
		}
		return waves > 0 || entryAmplitude > 0;
	}

	private void add(float h, float v, float age) {
		if (age < 0 || age >= OPENING_TICKS) return;
		x[waves] = h;
		y[waves] = v;
		radius[waves] = speed * age;
		amplitude[waves] = .9f * Math.min(1, age / 4) * (1 - age / OPENING_TICKS);
		waves++;
	}

	float displacement(float h, float v) {
		float lift = 0;
		for (int i = 0; i < waves; i++) {
			float front = (distance(h - x[i], v - y[i]) - radius[i]) / width;
			if (Math.abs(front) < 2.5f)
				lift = Math.max(lift, amplitude[i] * (float) (Math.cos(front * 3) * Math.exp(-front * front)));
		}
		if (entryAmplitude > 0) {
			float front = distance(h - entryX, v - entryY) - entryRadius;
			if (Math.abs(front) < 2)
				lift += entryAmplitude * Math.max(0, (float) (Math.cos(front * 8) * Math.exp(-2 * front * front)));
		}
		return lift;
	}

	private static float distance(float dx, float dy) {
		return (float) Math.sqrt(dx * dx + dy * dy);
	}
}
