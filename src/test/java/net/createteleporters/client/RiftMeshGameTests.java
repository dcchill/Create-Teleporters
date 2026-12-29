package net.createteleporters.client;

import net.createteleporters.rift.RiftShape;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;

@GameTestHolder("createteleporters")
@PrefixGameTestTemplate(false)
public final class RiftMeshGameTests {
	@GameTest(template = "train_test")
	public static void riftSilhouettesVaryWithinWindow(GameTestHelper helper) {
		float narrowest = 3, widest = 0;
		for (int i = 1; i <= 256; i++) {
			var shape = new RiftShape(i * 0x9e3779b9);
			int tip = RiftShape.ROWS - 1;
			helper.assertTrue(shape.y(0) == 0 && shape.y(tip) == 4 && shape.x(-1, tip) == shape.x(1, tip),
				"The rift spans the window and closes at one point");
			for (int row = 0; row <= tip; row++) {
				float left = shape.x(-1, row), right = shape.x(1, row);
				helper.assertTrue(left >= -1.5f && right <= 1.5f && (row == tip || left < right)
					&& (row == 0 || shape.y(row) > shape.y(row - 1)), "Every strip fits inside the window");
			}
			float width = shape.x(1, 8) - shape.x(-1, 8);
			narrowest = Math.min(narrowest, width);
			widest = Math.max(widest, width);
		}
		helper.assertTrue(widest - narrowest > .5f, "Seeds change the opening width by more than half a block");
		helper.succeed();
	}

	@GameTest(template = "train_test")
	public static void cracksSpreadFromExistingBreaks(GameTestHelper helper) {
		for (int seed = 0; seed < 64; seed++) {
			var shape = new RiftShape(seed);
			var cracks = new RiftCracks(shape, seed);
			var joints = new HashSet<RiftCracks.Joint>();
			joints.add(cracks.spine[8]);
			for (var line : cracks.segments) {
				joints.add(line.to());
				helper.assertTrue(line.start() >= line.from().arrival() && line.start() < line.to().arrival()
					&& line.to().arrival() <= 1, "Every cut waits for its parent and finishes during charging");
			}
			int pauses = 0;
			for (var line : cracks.segments) {
				helper.assertTrue(joints.contains(line.from()), "No crack starts in unbroken space");
				if (line.detail() == 0 && line.start() - line.from().arrival() > .05f) pauses++;
			}
			helper.assertTrue(pauses >= 4, "The central split advances in separate bursts");
			for (int i = 0; i < RiftCracks.COUNT; ++i) {
				int row = RiftCracks.row(i), side = (i & 1) == 0 ? -1 : 1;
				helper.assertTrue(joints.contains(new RiftCracks.Joint(shape.x(side, row), shape.y(row), cracks.impact[i])),
					"Each shard breaks away at the end of a crack");
			}

			var mesh = new RiftMesh(seed);
			var f = new RiftMesh.Frame();
			f.preview = true;
			f.face = 1;
			f.major = f.minor = 1;
			f.time = 71;
			int previous = 0;
			for (float progress : new float[]{.16f, .45f, .74f, 1}) {
				f.cast = progress;
				var frame = new Probe(helper, shape);
				mesh.draw(frame, f);
				helper.assertTrue(frame.vertices > previous && frame.core == 0,
					"Fractures accumulate through full charge without opening the passage");
				previous = frame.vertices;
				var late = new Probe(helper, shape);
				new RiftMesh(seed).draw(late, f);
				helper.assertTrue(frame.hash == late.hash, "Late observers see the same break");
			}
			f.retracting = true;
			f.effects = 1;
			f.cast = .3f;
			var retreat = new Probe(helper, shape);
			mesh.draw(retreat, f);
			helper.assertTrue(retreat.vertices < previous && retreat.core == 0, "The forks withdraw on cancellation");
			f.cast = 0;
			var gone = new Probe(helper, shape);
			mesh.draw(gone, f);
			helper.assertTrue(gone.vertices == 0, "No tip glints survive cancellation");
		}
		helper.succeed();
	}

	/** Run the actual geometry emitter without loading Minecraft's client renderer. */
	@GameTest(template = "train_test")
	public static void riftMeshMatchesAperture(GameTestHelper helper) {
		RiftMesh.Frame frame = new RiftMesh.Frame();
		frame.effects = frame.major = frame.minor = frame.dust = 1;
		frame.face = 1;
		frame.distance = 6;
		frame.time = 75.25f;
		frame.age = 15.25f;
		frame.ripple = 99;
		for (int i = 1; i <= 32; ++i) {
			int seed = i * 0x9e3779b9;
			RiftMesh mesh = new RiftMesh(seed);
			RiftShape shape = new RiftShape(seed);
			Probe first = new Probe(helper, shape);
			mesh.draw(first, frame);
			Probe late = new Probe(helper, shape);
			new RiftMesh(seed).draw(late, frame);
			helper.assertTrue(first.hash == late.hash, "Late observers reconstruct the same mesh");
			helper.assertTrue(first.core == 4 * (RiftShape.ROWS - 1), "Open every strip");
			frame.window = true;
			Probe window = new Probe(helper, shape);
			mesh.draw(window, frame);
			float idle = mesh.pressure(1, 7);
			frame.time += 18;
			Probe later = new Probe(helper, shape);
			mesh.draw(later, frame);
			helper.assertTrue(window.core == 0 && window.vertices > 0 && later.hash != window.hash
				&& idle > 0 && mesh.pressure(1, 7) > 0, "A live window keeps animated idle distortion without a dark center");
			frame.time -= 18;
			frame.window = false;
			frame.ripple = 3;
			frame.rippleSide = 1;
			Probe right = new Probe(helper, shape);
			mesh.draw(right, frame);
			frame.rippleSide = -1;
			Probe left = new Probe(helper, shape);
			mesh.draw(left, frame);
			helper.assertTrue(left.uvHash != right.uvHash && first.uvHash != left.uvHash,
				"Crossing distorts the star field toward the traversed edge");
			helper.assertTrue(left.solidDepth < first.solidDepth && left.vertices > first.vertices,
				"Crossing pulls the glass inward and generates a seam echo");
			frame.ripple = 99;
			Probe settled = new Probe(helper, shape);
			mesh.draw(settled, frame);
			helper.assertTrue(settled.hash == first.hash && settled.uvHash == first.uvHash,
				"The pressure wave leaves no history in cached geometry");
			frame.age = 2;
			frame.singlePass = true;
			Probe burst = new Probe(helper, shape);
			mesh.draw(burst, frame);
			frame.effects = 0;
			Probe reduced = new Probe(helper, shape);
			mesh.draw(reduced, frame);
			helper.assertTrue(burst.core == first.core && burst.vertices > reduced.vertices && burst.uvHash != reduced.uvHash,
				"Opening echoes and texture bends respect reduced effects");
			frame.effects = 1;
			frame.singlePass = false;
			frame.age = 15.25f;
			frame.face = -1;
			frame.major = frame.minor = frame.dust = 0;
			frame.warn = .5f;
			Probe far = new Probe(helper, shape);
			mesh.draw(far, frame);
			helper.assertTrue(far.core == first.core && far.vertices < first.vertices, "Far face preserves every strip");
			frame.face = 1;
			frame.major = frame.minor = frame.dust = 1;
			frame.warn = 0;
			frame.preview = true;
			frame.cast = .99f;
			Probe preview = new Probe(helper, shape);
			mesh.draw(preview, frame);
			helper.assertTrue(preview.vertices > 0 && preview.core == 0, "The preview never opens");
			frame.cast = 0;
			Probe cancelled = new Probe(helper, shape);
			mesh.draw(cancelled, frame);
			helper.assertTrue(cancelled.vertices == 0, "Cancelled preview disappears");
			frame.preview = false;
			frame.close = .71f;
			Probe collapse = new Probe(helper, shape);
			mesh.draw(collapse, frame);
			helper.assertTrue(collapse.vertices > 0 && collapse.core == 0, "Afterimage persists without a passage");
			frame.close = 1;
			Probe closed = new Probe(helper, shape);
			mesh.draw(closed, frame);
			helper.assertTrue(closed.vertices == 0, "Closed afterimage disappears");
			frame.close = 0;
		}
		helper.succeed();
	}

	private static final class Probe implements RiftMesh.Sink {
		final GameTestHelper helper;
		final RiftShape shape;
		int vertices, core;
		long hash, uvHash;
		double solidDepth;
		boolean glow;

		Probe(GameTestHelper helper, RiftShape shape) {
			this.helper = helper;
			this.shape = shape;
		}

		@Override public void glow() { glow = true; }

		@Override public void galaxy(float x, float y, float dx, float dy) {
			helper.assertTrue(!glow && Float.isFinite(dx) && Float.isFinite(dy), "Finite galaxy displacement in the depth pass");
			surface(x, y, 0, dx, dy);
			vertices++;
		}

		private void surface(float x, float y, float z, float u, float v) {
			uvHash = 31 * uvHash + Float.floatToIntBits(u);
			uvHash = 31 * uvHash + Float.floatToIntBits(v);
			int corner = core % 4;
			int row = core / 4 + (corner < 2 ? 0 : 1);
			int side = corner == 0 || corner == 3 ? -1 : 1;
			helper.assertTrue(x == shape.x(side, row) && y == shape.y(row) && z == 0,
				"The visible aperture must match the server contour");
			core++;
		}

		@Override public void put(float x, float y, float z, float u, float v, int argb) {
			helper.assertTrue(Math.abs(x) <= 3.5 && Math.abs(z) <= 1.5 && y >= -1 && y <= 5,
				"Keep fragments inside culling bounds");
			helper.assertTrue(0 <= u && u <= 1 && Float.isFinite(v), "Valid atlas coordinates");
			if (!glow && u < .5f) {
				helper.assertTrue(u < 120f / 256f, "Keep warped samples inside the star field");
				surface(x, y, z, u, v);
			}
			if (!glow) solidDepth += Math.abs(z);
			vertices++;
			hash = 31 * hash + Float.floatToIntBits(x);
			hash = 31 * hash + Float.floatToIntBits(y);
			hash = 31 * hash + Float.floatToIntBits(z);
			hash = 31 * hash + argb;
		}
	}
}
