package net.createteleporters.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.rift.RiftEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterRenderBuffersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import java.io.IOException;
import org.joml.Matrix4f;
import org.joml.Vector3f;

@EventBusSubscriber(modid = CreateteleportersMod.MODID, value = Dist.CLIENT)
public final class RiftRenderer extends EntityRenderer<RiftEntity> implements RiftMesh.Sink {
	private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
		CreateteleportersMod.MODID, "textures/entity/rift.png");
	private static ShaderInstance surface;
	private static final RenderType FALLBACK = RenderType.entityCutoutNoCull(TEXTURE, false);
	private static final RenderType SOLID = RenderType.create("createteleporters_rift",
		DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP, VertexFormat.Mode.QUADS, 65536,
		RenderType.CompositeState.builder()
			.setShaderState(new RenderStateShard.ShaderStateShard(() -> surface))
			.setTextureState(new RenderStateShard.TextureStateShard(TEXTURE, false, false))
			.setCullState(RenderStateShard.NO_CULL).createCompositeState(false));
	private static final RenderType PORTAL = RenderType.create("createteleporters_portal",
		DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP, VertexFormat.Mode.QUADS, 65536,
		RenderType.CompositeState.builder()
			.setShaderState(new RenderStateShard.ShaderStateShard(() -> surface))
			.setTextureState(new RenderStateShard.TextureStateShard(TEXTURE, false, false))
			.setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
			.setCullState(RenderStateShard.NO_CULL).createCompositeState(false));

	static final RenderType GLOW = RenderType.entityTranslucentEmissive(TEXTURE, false);
	private final Matrix4f transform = new Matrix4f();
	private final Vector3f vertex = new Vector3f();
	private final RiftMesh.Frame frame = new RiftMesh.Frame();
	private MultiBufferSource buffers;
	private VertexConsumer consumer;
	private boolean opaque;
	private final GalaxyProjection galaxy = new GalaxyProjection();

	static RenderType portalSurface() {
		return surface == null || RiftRefraction.nestedView() ? RenderType.translucentMovingBlock() : PORTAL;
	}

	static void finish(MultiBufferSource.BufferSource buffers) {
		RiftRefraction.flush(buffers);
		buffers.endBatch(SOLID);
		buffers.endBatch(FALLBACK);
		buffers.endBatch(GLOW);
	}

	@SubscribeEvent
	public static void shaders(RegisterShadersEvent event) {
		RiftRefraction.register(event);
		surface = null;
		try {
			var id = ResourceLocation.fromNamespaceAndPath(CreateteleportersMod.MODID, "rift");
			event.registerShader(new ShaderInstance(event.getResourceProvider(), id,
				DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP), shader -> surface = shader);
		} catch (IOException error) {
			CreateteleportersMod.LOGGER.warn("Using standard entity materials for rifts", error);
		}
	}

	public RiftRenderer(EntityRendererProvider.Context context) {
		super(context);
		RiftEffects.invalidateMeshes();
	}

	@SubscribeEvent
	public static void register(EntityRenderersEvent.RegisterRenderers event) {
		event.registerEntityRenderer(RiftEntity.TYPE.get(), RiftRenderer::new);
	}

	@SubscribeEvent
	public static void buffers(RegisterRenderBuffersEvent event) {
		event.registerRenderBuffer(RiftRefraction.BAND);
		event.registerRenderBuffer(SOLID);
		event.registerRenderBuffer(FALLBACK);
		event.registerRenderBuffer(PORTAL);
		event.registerRenderBuffer(GLOW);
	}

	@Override
	public boolean shouldRender(RiftEntity entity, Frustum frustum, double x, double y, double z) {
		return entity.distanceToSqr(x, y - 2, z) <= 80 * 80 && super.shouldRender(entity, frustum, x, y, z);
	}

	@Override
	public ResourceLocation getTextureLocation(RiftEntity entity) {
		return TEXTURE;
	}

	@Override
	public void render(RiftEntity entity, float yaw, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
		RiftEffects view = RiftEffects.visible(entity);
		if (view == null) return;
		long now = entity.level().getGameTime();
		int phase = entity.phase();
		float age = Math.max(0, (now - entity.phaseStart()) + partial);
		float progress = Math.min(1, age / Math.max(1, entity.phaseEnd() - entity.phaseStart()));
		frame.preview = phase == RiftEntity.CASTING || phase == RiftEntity.CANCELLED;
		frame.retracting = phase == RiftEntity.CANCELLED;
		frame.cast = frame.retracting ? 1 - progress : progress;
		frame.close = phase == RiftEntity.CLOSING ? progress : 0;
		frame.warn = phase == RiftEntity.CLOSING ? 1 : 0;
		// The opening impulse must not replay when the phase clock resets at collapse.
		frame.age = phase == RiftEntity.OPEN || phase == RiftEntity.VIEWING ? age : 7;
		frame.time = (now & 0xffff) + partial;
		frame.ripple = phase == RiftEntity.OPEN ? age : 99;
		frame.rippleSide = 1;

		var camera = entityRenderDispatcher.camera.getPosition();
		float size = entity.size(partial);
		float radians = entity.planeYaw() * Mth.DEG_TO_RAD;
		float x = (float) (camera.x - entity.getX());
		float y = (float) (camera.y - entity.getY() - 2 * size);
		float z = (float) (camera.z - entity.getZ());
		float distance = Mth.sqrt(x * x + y * y + z * z);
		float eyeX = x * Mth.cos(radians) + z * Mth.sin(radians);
		float depth = z * Mth.cos(radians) - x * Mth.sin(radians);
		frame.face = depth < 0 ? -1 : 1;
		frame.window = entity.hasView(frame.face);
		frame.pan = eyeX / Math.max(1, distance);
		frame.tilt = y / Math.max(1, distance);
		frame.distance = distance;
		frame.major = view.fragments;
		ParticleStatus particles = Minecraft.getInstance().options.particles().get();
		frame.minor = particles == ParticleStatus.MINIMAL ? 0 : view.detail;
		frame.dust = particles == ParticleStatus.MINIMAL ? 0 : particles == ParticleStatus.DECREASED ? .35f : 1;
		frame.effects = Minecraft.getInstance().options.screenEffectScale().get().floatValue();

		transform.set(stack.last().pose()).rotateY(-radians).scale(size);
		this.buffers = buffers;
		try {
			frame.singlePass = surface != null && !RiftRefraction.nestedView();
			opaque = frame.singlePass;
			if (opaque) galaxy.update(eyeX / size, y / size, depth / size, 4, now, partial);
			consumer = buffers.getBuffer(frame.singlePass ? SOLID : FALLBACK);
			var mesh = view.mesh();
			mesh.draw(this, frame);
			if (frame.singlePass && !frame.window) RiftRefraction.emit(buffers, transform, mesh, frame);
		} finally {
			consumer = null;
			this.buffers = null;
		}
	}

	@Override
	public void glow() {
		opaque = false;
		consumer = buffers.getBuffer(GLOW);
	}

	@Override
	public void galaxy(float x, float y, float dx, float dy) {
		// Keep the fallback just in front of IP's depth plane while terrain streams.
		transform.transformPosition(x, y, frame.face * .006f, vertex);
		galaxy.apply(consumer.addVertex(vertex.x, vertex.y, vertex.z).setColor(0xffffffff), x + dx, y - 2 + dy);
	}

	@Override
	public void put(float x, float y, float z, float u, float v, int argb) {
		transform.transformPosition(x, y, z, vertex);
		if (opaque) {
			// The shader skips all galaxy samples for the solid glass.
			consumer.addVertex(vertex.x, vertex.y, vertex.z).setColor(argb).setUv(0, 0).setUv2(Short.MIN_VALUE, 0);
			return;
		}
		consumer.addVertex(vertex.x, vertex.y, vertex.z, argb, u, v, OverlayTexture.NO_OVERLAY,
			LightTexture.FULL_BRIGHT, 0, 1, 0);
	}
}
