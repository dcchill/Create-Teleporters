package net.createteleporters.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.AABB;

public class CustomPortalBaseRenderer implements BlockEntityRenderer<CustomPortalBaseBlockEntity> {
	private static final float BORDER_OVERLAP = 1f / 16f;
	private static final float SURFACE_DISPLACEMENT = GlassFracture.MAX_DEPTH;
	private static final float RIM_DEPTH = .104f;
	private static final float RIM_INSET = .075f;
	private final GlassPortalMesh surface = new GlassPortalMesh();

	public CustomPortalBaseRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public void render(CustomPortalBaseBlockEntity blockEntity, float partialTick, PoseStack poseStack,
			MultiBufferSource buffers, int packedLight, int packedOverlay) {
		CompoundTag data = blockEntity.getPersistentData();
		int min = data.getInt("portalMinExtent") + 1;
		int max = data.getInt("portalMaxExtent");
		int top = data.getInt("portalHeight");
		if (max <= min || max - min > 21 || top <= 1 || top > 22)
			return;
		String rotation = data.getString("rotation");
		boolean northSouth = "north".equals(rotation) || "south".equals(rotation);
		boolean window = data.getBoolean("portalVisualActive") && data.getBoolean("immersivePortalCreated");
		boolean visible = window;
		for (int h = min; h < max && !visible; h++) for (int y = 1; y < top; y++) {
			var pos = northSouth
				? blockEntity.getBlockPos().offset(h, y, 0) : blockEntity.getBlockPos().offset(0, y, h);
			if (blockEntity.getLevel().getBlockState(pos).is(CreateteleportersModBlocks.QUANTUM_PORTAL_BLOCK.get())) {
				visible = true;
				break;
			}
		}
		if (!visible) return;

		var minecraft = Minecraft.getInstance();
		long now = blockEntity.getLevel().getGameTime();
		float time = (now & 0xffff) + partialTick;
		float effects = minecraft.options.screenEffectScale().get().floatValue();
		float burst = 0;
		if (data.contains("portalOpeningTime"))
			burst = Mth.clamp(1 - (now - data.getLong("portalOpeningTime") + partialTick) / 9f, 0, 1);
		if (data.contains("portalShatterTime"))
			burst = Math.max(burst, Mth.clamp(1 - (now - data.getLong("portalShatterTime") + partialTick) / 7f, 0, 1));
		var camera = minecraft.gameRenderer.getMainCamera().getPosition();
		var eye = camera.subtract(blockEntity.getBlockPos().getCenter());
		double distance = eye.length();
		// Rotating local X toward world Z makes local +Z point toward world -X.
		float cameraDepth = (float) (northSouth ? eye.z : -eye.x);
		float eyeX = (float) (northSouth ? eye.x : eye.z) - (min + max - 1) * .5f;
		float eyeY = (float) eye.y - top * .5f;
		float detail = Mth.clamp((float) (40 - distance) / 12, 0, 1);
		ParticleStatus particles = minecraft.options.particles().get();
		int dye = DyeColor.byName(data.getString("portalColor"), DyeColor.PURPLE).getTextureDiffuseColor();
		int seed = blockEntity.getBlockPos().hashCode();
		poseStack.pushPose();
		poseStack.translate(northSouth ? min : .5f, 1, northSouth ? .5f : min);
		if (!northSouth) poseStack.mulPose(Axis.YN.rotationDegrees(90));
		if (!window && data.getBoolean("portalVisualActive") && CustomPortalSurfaceClient.isEnabled())
			surface.render(blockEntity, poseStack.last(), buffers, partialTick, min, max - min, top - 1,
				northSouth, dye, eyeX, eyeY, cameraDepth, distance);
		VertexConsumer rim = buffers.getBuffer(RiftRenderer.GLOW);
		// Walk counterclockwise so local Y always points into the opening.
		for (int side = 0; side < 4; side++) {
			int length = side % 2 == 0 ? max - min : top - 1;
			edge(rim, poseStack.last(), length, seed + side * 137, time, dye, effects, burst * effects, detail, particles, cameraDepth < 0 ? -1 : 1);
			poseStack.translate(length, 0, 0);
			poseStack.mulPose(Axis.ZP.rotationDegrees(90));
		}
		poseStack.popPose();
	}

	@Override
	public AABB getRenderBoundingBox(CustomPortalBaseBlockEntity blockEntity) {
		CompoundTag data = blockEntity.getPersistentData();
		int min = data.getInt("portalMinExtent");
		int max = data.getInt("portalMaxExtent") + 1;
		int top = Math.max(2, data.getInt("portalHeight") + 1);
		boolean northSouth = "north".equals(data.getString("rotation")) || "south".equals(data.getString("rotation"));
		int x = blockEntity.getBlockPos().getX();
		int y = blockEntity.getBlockPos().getY();
		int z = blockEntity.getBlockPos().getZ();
		return northSouth
			? new AABB(x + min - BORDER_OVERLAP, y, z + .5f - RIM_DEPTH - SURFACE_DISPLACEMENT, x + max + BORDER_OVERLAP, y + top + 1, z + .5f + RIM_DEPTH + SURFACE_DISPLACEMENT)
			: new AABB(x + .5f - RIM_DEPTH - SURFACE_DISPLACEMENT, y, z + min - BORDER_OVERLAP, x + .5f + RIM_DEPTH + SURFACE_DISPLACEMENT, y + top + 1, z + max + BORDER_OVERLAP);
	}

	@Override
	public int getViewDistance() {
		return Math.max(128, Minecraft.getInstance().options.getEffectiveRenderDistance() * 24 + 32);
	}

	@Override
	public boolean shouldRenderOffScreen(CustomPortalBaseBlockEntity blockEntity) {
		return true;
	}

	private static void edge(VertexConsumer out, PoseStack.Pose pose, int length, int seed, float time,
			int dye, float effects, float burst, float detail, ParticleStatus particles, int face) {
		int count = detail > 0 ? length * 2 : 1;
		float step = (float) length / count;
		int tint = 0xff000000 | dye;
		int bright = 0xffffffff;
		int glass = FastColor.ARGB32.lerp(.72f, tint, 0xff0e071f);
		int glint = FastColor.ARGB32.lerp(.58f, tint, bright);
		float inset = RIM_INSET + .055f * burst;
		float seam = .019f + .017f * burst;
		float halo = .11f + .08f * burst;
		float z = face * RIM_DEPTH;
		int glow = ((int) (145 * detail) << 24) | (dye & 0xffffff);
		int clear = dye & 0xffffff;
		float a = inset;
		for (int i = 0; i < count; ++i) {
			float phase = ((seed + i * 73) & 255) * .127f;
			float pulse = Mth.sin(phase + time * .074f) * effects;
			// Keep the first and last segments straight so the corners stay square during pulses.
			float b = i == 0 || i >= count - 2 ? inset : inset + .018f * pulse;
			float x = i * step;
			strip(out, pose, length, x, x + step, 0, 0, a - seam, b - seam, z, glass, tint);
			strip(out, pose, length, x, x + step, a - seam, b - seam, a + seam, b + seam, z, glint, bright);
			if (detail == 0) continue;
			strip(out, pose, length, x, x + step, a + seam, b + seam, a + halo, b + halo, z, glow, clear);
			boolean chip = particles != ParticleStatus.MINIMAL && (i + seed) % (particles == ParticleStatus.ALL ? 4 : 8) == 0;
			a = b;
			// Leave room for chips to swing clear of both adjoining edges.
			if (!chip || x < 1 || x > length - 1) continue;
			// A loose chip keeps its bright cut edge as it rocks away from the seam.
			float size = detail * (.11f + .028f * Mth.cos(phase) + .025f * pulse + .045f * burst);
			float y = a + .20f + .07f * pulse + .2f * burst;
			float tip = x + size * (Mth.sin(phase) + .5f * pulse);
			float depth = face * (.21f + .08f * pulse);
			point(out, pose, x, y, depth, bright);
			point(out, pose, x + size, y - size * .45f, depth, glint);
			point(out, pose, tip, y + size * 1.65f, depth, glass);
			point(out, pose, x, y, depth, bright);
			point(out, pose, x, y, depth, glint);
			point(out, pose, tip, y + size * 1.65f, depth, tint);
			point(out, pose, x - size * .52f, y + size * .4f, depth + face * size, glass);
			point(out, pose, x, y, depth, glint);
		}
	}

	private static void strip(VertexConsumer out, PoseStack.Pose pose, int length, float start, float end, float a, float b,
			float c, float d, float z, int outer, int inner) {
		// Miter each band along the corner diagonal so adjacent sides share an edge.
		point(out, pose, Math.max(start, a), a, z, outer);
		point(out, pose, Math.min(end, length - b), b, z, outer);
		point(out, pose, Math.min(end, length - d), d, z, inner);
		point(out, pose, Math.max(start, c), c, z, inner);
	}

	static void point(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int color) {
		out.addVertex(pose, x, y, z).setColor(color).setUv(.986f, .5f)
			.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
	}
}
