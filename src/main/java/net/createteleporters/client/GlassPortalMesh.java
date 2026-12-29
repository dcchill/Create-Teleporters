package net.createteleporters.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;

import java.util.WeakHashMap;

final class GlassPortalMesh {
	private static final ResourceLocation FALLBACK = ResourceLocation.fromNamespaceAndPath(
		CreateteleportersMod.MODID, "block/p_portal");
	private static final int MAX_SIZE = 21;
	private final int[] coverage = new int[MAX_SIZE];
	private record Break(long time, int width, int height, GlassFracture pattern) {}
	private final WeakHashMap<CustomPortalBaseBlockEntity, Break> breaks = new WeakHashMap<>();
	private final GalaxyProjection galaxy = new GalaxyProjection();
	private float centerX, centerY, face;
	private int tint;

	// One bit per portal block. Don't draw over missing blocks or another controller's surface.
	private boolean complete(CustomPortalBaseBlockEntity controller, int min, int width, int height, boolean northSouth) {
		var level = controller.getLevel();
		BlockPos base = controller.getBlockPos();
		var pos = new BlockPos.MutableBlockPos();
		int full = (1 << width) - 1;
		boolean complete = true;
		for (int y = 0; y < height; ++y) {
			int mask = 0;
			for (int x = 0; x < width; ++x) {
				int h = min + x;
				pos.setWithOffset(base, northSouth ? h : 0, y + 1, northSouth ? 0 : h);
				if (level.getBlockState(pos).is(CreateteleportersModBlocks.QUANTUM_PORTAL_BLOCK.get())
						&& base.equals(CustomPortalSurfaceClient.owner(level, pos)))
					mask |= 1 << x;
			}
			coverage[y] = mask;
			complete &= mask == full;
		}
		return complete;
	}

	void render(CustomPortalBaseBlockEntity controller, PoseStack.Pose pose, MultiBufferSource buffers,
			float partialTick, int min, int width, int height, boolean northSouth, int dye,
			float eyeX, float eyeY, float cameraDepth, double distance) {
		long now = controller.getLevel().getGameTime();
		boolean full = complete(controller, min, width, height, northSouth);
		RenderType material = RiftRenderer.portalSurface();
		TextureAtlasSprite sprite = material == RenderType.translucentMovingBlock()
			? Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FALLBACK) : null;
		VertexConsumer out = buffers.getBuffer(material);
		tint = 0xf6000000 | (dye & 0xffffff);
		centerX = width * .5f;
		centerY = height * .5f;
		face = Mth.clamp(cameraDepth, -1, 1);
		galaxy.update(eyeX, eyeY, cameraDepth, Math.max(width, height), now, partialTick);

		var data = controller.getPersistentData();
		long time = data.getLong("portalShatterTime");
		float age = now - time + partialTick;
		if (full && distance < 48 && data.contains("portalShatterTime") && age >= 0
				&& age < CustomPortalBaseBlockEntity.SHATTER_TICKS) {
			Break hit = breaks.get(controller);
			if (hit == null || hit.time != time || hit.width != width || hit.height != height) {
				hit = new Break(time, width, height, new GlassFracture(width, height,
					data.getFloat("portalShatterX") - min, data.getFloat("portalShatterY") - 1,
					controller.getBlockPos().asLong() ^ time));
				breaks.put(controller, hit);
			}
			for (var shard : hit.pattern.shards) draw(out, pose, sprite, shard, age, false);
			var edges = buffers.getBuffer(RiftRenderer.GLOW);
			for (var shard : hit.pattern.shards) draw(edges, pose, sprite, shard, age, true);
			return;
		}
		breaks.remove(controller);
		if (full && sprite == null) {
			quad(out, pose, null, 0, 0, width, height);
			return;
		}
		for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
			if ((coverage[y] & (1 << x)) != 0) quad(out, pose, sprite, x, y, x + 1, y + 1);
		}
	}

	private void quad(VertexConsumer out, PoseStack.Pose pose, TextureAtlasSprite sprite, int x, int y, int right, int top) {
		// The vanilla moving block material culls back faces.
		boolean back = sprite != null && face < 0;
		int a = back ? top : y, b = back ? y : top;
		vertex(out, pose, sprite, x, a, 0, 0, back ? 0 : 1);
		vertex(out, pose, sprite, right, a, 0, 1, back ? 0 : 1);
		vertex(out, pose, sprite, right, b, 0, 1, back ? 1 : 0);
		vertex(out, pose, sprite, x, b, 0, 0, back ? 1 : 0);
	}

	private void vertex(VertexConsumer out, PoseStack.Pose pose, TextureAtlasSprite sprite,
			float x, float y, float z, float u, float v) {
		if (sprite == null) {
			galaxy.apply(out.addVertex(pose, x, y, z).setColor(tint), x - centerX, y - centerY);
		} else {
			out.addVertex(pose, x, y, z).setColor(tint).setUv(sprite.getU(u), sprite.getV(v))
				.setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, face < 0 ? -1 : 1);
		}
	}

	private void draw(VertexConsumer out, PoseStack.Pose pose, TextureAtlasSprite sprite,
			GlassFracture.Shard s, float age, boolean edges) {
		float flash = Mth.clamp((age - s.delay()) * 2, 0, 1) * Mth.clamp((CustomPortalBaseBlockEntity.SHATTER_TICKS - age) / 3, 0, 1);
		if (edges && flash == 0) return;
		float t = GlassFracture.travel(age, s.delay());
		float cx = s.x() + s.dx() * t, cy = s.y() + s.dy() * t - .24f * Math.abs(s.dz()) * t * t;
		float cz = s.dz() * t;
		float cos = Mth.cos(s.spin() * t), sin = Mth.sin(s.spin() * t);
		float flat = Mth.cos(s.tilt() * t), tilt = Mth.sin(s.tilt() * t);
		var points = s.corners();
		boolean reverse = sprite != null && !edges && face * flat < 0;
		float ax = 0, ay = 0, az = 0;
		var a = points.getFirst();
		for (int i = 0; i <= points.size(); i++) {
			var p = points.get((reverse ? points.size() - i : i) % points.size());
			float dx = p.x() - s.x(), dy = p.y() - s.y();
			float bx = cx + dx * flat * cos - dy * sin;
			float by = cy + dx * flat * sin + dy * cos;
			float bz = cz + dx * tilt;
			if (i > 0) {
				if (edges) {
					edge(out, pose, ax, ay, az, bx, by, bz, flash);
				} else {
					// Triangles in the quad buffer share the last vertex. UVs stay glued to the glass.
					facet(out, pose, sprite, cx, cy, cz, s.x(), s.y());
					facet(out, pose, sprite, ax, ay, az, a.x(), a.y());
					facet(out, pose, sprite, bx, by, bz, p.x(), p.y());
					facet(out, pose, sprite, bx, by, bz, p.x(), p.y());
				}
			}
			a = p;
			ax = bx;
			ay = by;
			az = bz;
		}
	}

	private void facet(VertexConsumer out, PoseStack.Pose pose, TextureAtlasSprite sprite,
			float x, float y, float z, float u, float v) {
		if (sprite == null) galaxy.apply(out.addVertex(pose, x, y, z).setColor(tint), u - centerX, v - centerY);
		else vertex(out, pose, sprite, x, y, z, u / (2 * centerX), 1 - v / (2 * centerY));
	}

	private void edge(VertexConsumer out, PoseStack.Pose pose, float ax, float ay, float az,
			float bx, float by, float bz, float flash) {
		float dx = bx - ax, dy = by - ay;
		float length = Mth.sqrt(dx * dx + dy * dy);
		if (length < .001f) return;
		float w = .009f / length, bias = Math.copySign(.009f, face);
		int white = ((int) (220 * flash) << 24) | 0xe3faff;
		int color = ((int) (170 * flash) << 24) | (tint & 0xffffff);
		CustomPortalBaseRenderer.point(out, pose, ax, ay, az + bias, white);
		CustomPortalBaseRenderer.point(out, pose, bx, by, bz + bias, white);
		CustomPortalBaseRenderer.point(out, pose, bx - dy * w, by + dx * w, bz + bias, color);
		CustomPortalBaseRenderer.point(out, pose, ax - dy * w, ay + dx * w, az + bias, color);
	}
}
