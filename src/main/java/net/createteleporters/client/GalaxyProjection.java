package net.createteleporters.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;

/** Project the camera through the aperture onto two planes behind it, in aperture-local units. */
final class GalaxyProjection {
	private float farScale, nearScale, farX, farY, nearX, nearY;

	void update(float eyeX, float eyeY, float depth, float span, long tick, float partial) {
		// Soften the perspective near the surface and at grazing angles to avoid a jump on crossing.
		float range = Mth.sqrt(depth * depth + eyeX * eyeX + eyeY * eyeY + .49f * span * span);
		float far = .36f / range, near = .055f / range;
		farScale = .66f / span + far;
		nearScale = .89f / span + near;
		// The original star field and mist scroll in opposite directions. Both
		// complete whole cycles in 10,000 ticks, keeping long-running worlds smooth.
		float ticks = tick % 10000 + partial;
		farX = .5f - eyeX * far;
		farY = .5f + eyeY * far + (ticks * .0007f % 1);
		nearX = .5f - eyeX * near;
		nearY = .5f + eyeY * near + (ticks * -.0022f % 1);
	}

	// The signed lightmap pair carries the foreground coordinates in the same draw.
	void apply(VertexConsumer vertex, float x, float y) {
		vertex.setUv(farX + x * farScale, farY - y * farScale)
			.setUv2((int) ((nearX + x * nearScale) * 16384), (int) ((nearY - y * nearScale * .90f) * 16384));
	}
}
