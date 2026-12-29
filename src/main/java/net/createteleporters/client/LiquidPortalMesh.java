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

final class LiquidPortalMesh {
	private static final ResourceLocation FALLBACK = ResourceLocation.fromNamespaceAndPath(
		CreateteleportersMod.MODID, "block/p_portal");
	private static final int MAX_SIZE = 21;
	private static final int MAX_DENSITY = 4;
	private final PortalLiquidSurface waves = new PortalLiquidSurface();
	private final int[] coverage = new int[MAX_SIZE];
	private final float[] rowA = new float[MAX_SIZE * MAX_DENSITY + 1];
	private final float[] rowB = new float[MAX_SIZE * MAX_DENSITY + 1];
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
		boolean ripple = distance < 48 && waves.update(controller.getPersistentData(), now, partialTick, min, width, height);
		RenderType material = RiftRenderer.portalSurface();
		TextureAtlasSprite sprite = material == RenderType.translucentMovingBlock()
			? Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FALLBACK) : null;
		VertexConsumer out = buffers.getBuffer(material);
		tint = 0xf6000000 | (dye & 0xffffff);
		centerX = width * .5f;
		centerY = height * .5f;
		face = Mth.clamp(cameraDepth, -1, 1);
		galaxy.update(eyeX, eyeY, cameraDepth, Math.max(width, height), now, partialTick);

		// The shader scrolls both layers across one double-sided quad between crossings.
		if (full && !ripple && sprite == null) {
			vertex(out, pose, 0, 0, 0);
			vertex(out, pose, width, 0, 0);
			vertex(out, pose, width, height, 0);
			vertex(out, pose, 0, height, 0);
			return;
		}

		int density = ripple ? Math.min(distance < 24 ? MAX_DENSITY : 2, 42 / Math.max(width, height)) : 1;
		int columns = width * density, rows = height * density;
		float[] lower = rowA, upper = rowB;
		java.util.Arrays.fill(lower, 0);
		for (int j = 0; j < rows; j++) {
			float y0 = (float) j / density, y1 = (float) (j + 1) / density;
			// Keep the outside edge attached to the frame. Reuse each sampled row above it.
			upper[0] = upper[columns] = 0;
			for (int i = 1; i < columns; ++i)
				upper[i] = ripple && j + 1 < rows ? waves.displacement((float) i / density, y1) : 0;
			int mask = coverage[j / density];
			for (int i = 0; i < columns; i++) {
				if ((mask & (1 << (i / density))) == 0) continue;
				float x0 = (float) i / density, x1 = (float) (i + 1) / density;
				if (sprite == null) {
					vertex(out, pose, x0, y0, lower[i]);
					vertex(out, pose, x1, y0, lower[i + 1]);
					vertex(out, pose, x1, y1, upper[i + 1]);
					vertex(out, pose, x0, y1, upper[i]);
				} else {
					float u0 = sprite.getU(x0 - i / density), u1 = sprite.getU(x1 - i / density);
					float v0 = sprite.getV(1 - y0 + j / density), v1 = sprite.getV(1 - y1 + j / density);
					// The vanilla moving-block material culls back faces.
					float[] first = face < 0 ? upper : lower, second = face < 0 ? lower : upper;
					float ya = face < 0 ? y1 : y0, yb = face < 0 ? y0 : y1;
					float va = face < 0 ? v1 : v0, vb = face < 0 ? v0 : v1;
					fallback(out, pose, x0, ya, first[i], u0, va);
					fallback(out, pose, x1, ya, first[i + 1], u1, va);
					fallback(out, pose, x1, yb, second[i + 1], u1, vb);
					fallback(out, pose, x0, yb, second[i], u0, vb);
				}
			}
			float[] swap = lower;
			lower = upper;
			upper = swap;
		}
	}

	private void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float lift) {
		galaxy.apply(out.addVertex(pose, x, y, face * lift).setColor(tint),
			x - centerX + lift * .46f, y - centerY - lift * .32f);
	}

	private void fallback(VertexConsumer out, PoseStack.Pose pose, float x, float y, float lift, float u, float v) {
		out.addVertex(pose, x, y, face * lift).setColor(tint).setUv(u, v)
			.setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, face < 0 ? -1 : 1);
	}
}
