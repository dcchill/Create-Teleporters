package net.createteleporters.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.rift.RiftShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import static org.lwjgl.opengl.GL30.*;

/** A pair of depth-tested ribbons bends just the scenery bordering the fracture. */
final class RiftRefraction {
	private static ShaderInstance shader;
	static final RenderType BAND = RenderType.create("createteleporters_refraction",
		DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS, 32768,
		RenderType.CompositeState.builder()
			.setShaderState(new RenderStateShard.ShaderStateShard(() -> shader))
			.setWriteMaskState(RenderStateShard.COLOR_WRITE)
			.setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
			.setCullState(RenderStateShard.NO_CULL).createCompositeState(false));
	private static final Matrix4f projection = new Matrix4f();
	private static final Matrix4f firstView = new Matrix4f();
	private static final Vector3f vertex = new Vector3f();
	private static final Vector4f clip = new Vector4f();
	private static int snapshot, width, height;
	private static int left, right, bottom, top;
	private static int copiedLeft, copiedRight, copiedBottom, copiedTop;
	private static long copiedTick = Long.MIN_VALUE;
	private static boolean pending;
	private static MethodHandle portalView;
	private static boolean unknownView;

	private RiftRefraction() {}

	static void register(RegisterShadersEvent event) {
		release();
		shader = null;
		try {
			var id = ResourceLocation.fromNamespaceAndPath(CreateteleportersMod.MODID, "rift_refraction");
			event.registerShader(new ShaderInstance(event.getResourceProvider(), id,
				DefaultVertexFormat.POSITION_TEX_COLOR), s -> shader = s);
		} catch (IOException error) {
			CreateteleportersMod.LOGGER.warn("Rift refraction unavailable. Keeping the animated fracture.", error);
		}
		// A nested portal view may contain a different world. Use IP's clipped entity
		// material there and never copy pixels across views.
		if (ModList.get().isLoaded("immersive_portals_revamped")) {
			try {
				portalView = MethodHandles.publicLookup().unreflect(
					Class.forName("iprevamped.api.IPPortalRenderAPI").getMethod("currentView"))
					.asType(MethodType.methodType(Object.class));
				unknownView = false;
			} catch (ReflectiveOperationException | LinkageError e) {
				disableSnapshot(e);
			}
		}
	}

	private static void disableSnapshot(Throwable error) {
		portalView = null;
		unknownView = true;
		CreateteleportersMod.LOGGER.warn("Cannot identify the active portal view. Using standard rift materials.", error);
	}

	static boolean nestedView() {
		if (portalView == null) return unknownView;
		try {
			return (Object) portalView.invokeExact() != null;
		} catch (Throwable error) {
			disableSnapshot(error);
			return true;
		}
	}

	static void release() {
		pending = false;
		copiedTick = Long.MIN_VALUE;
		if (snapshot != 0) {
			TextureUtil.releaseTextureId(snapshot);
			snapshot = 0;
		}
	}

	static void emit(MultiBufferSource buffers, Matrix4f pose, RiftMesh mesh, RiftMesh.Frame f) {
		// Maintain a traveling bend during quiet periods, with stronger displacement on impact.
		float impulse = f.preview || f.close > 0 ? 1 : Math.max(f.warn,
			Math.max(1 - f.age / 14, 1 - f.ripple / 18));
		float scale = f.minor * f.effects * Mth.clamp((f.distance - 1.2f) / 1.4f, 0, 1);
		scale *= .84f + .16f * Mth.clamp(impulse * 2, 0, 1);
		if (shader == null || scale <= 0 || f.close >= .65f || f.preview && f.cast < .08f) return;
		var target = Minecraft.getInstance().getMainRenderTarget();
		int w = target.viewWidth, h = target.viewHeight;
		if (w <= 0 || h <= 0 || GlStateManager._getInteger(GL_DRAW_FRAMEBUFFER_BINDING) != target.frameBufferId) return;
		projection.set(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(pose);
		// Avoid projecting an edge behind the eye when crossing the rift.
		if (projection.m33() - 2.5f * Math.abs(projection.m03()) + Math.min(0, 4 * projection.m13()) < .15f) return;
		if (!pending) {
			// The first stationary rift's full transform changes with the camera, FOV or pose.
			if (!firstView.equals(projection)) copiedTick = Long.MIN_VALUE;
			firstView.set(projection);
			left = w;
			bottom = h;
			right = top = 0;
			pending = true;
		}
		if (f.preview || f.close > 0 || f.age < 14 || f.ripple < 18) copiedTick = Long.MIN_VALUE;
		var out = buffers.getBuffer(BAND);
		var shape = mesh.contour();
		float span = mesh.span(f);
		for (int side = -1; side <= 1; side += 2) {
			for (int row = 1; row < RiftShape.ROWS; row++) {
				for (int corner = 0; corner < 4; corner++) {
					int i = corner < 2 ? row - 1 : row;
					boolean outside = corner == 1 || corner == 2;
					float y = shape.y(i);
					float wave = mesh.pressure(side, i);
					float x = f.preview ? mesh.splitX(i) : shape.x(side, i) * span;
					if (outside) x += side * (.31f + wave * .48f);
					pose.transformPosition(x, y, 0, vertex);
					projection.transform(clip.set(x, y, 0, 1));
					float px = w * .5f * (1 + clip.x / clip.w);
					float py = h * .5f * (1 + clip.y / clip.w);
					left = Math.min(left, (int) px);
					right = Math.max(right, (int) px);
					bottom = Math.min(bottom, (int) py);
					top = Math.max(top, (int) py);
					// Project the tangent so the outward pull follows camera roll and either face.
					float dx = w * .5f * (projection.m00() - clip.x / clip.w * projection.m03()) / clip.w;
					float dy = h * .5f * (projection.m01() - clip.y / clip.w * projection.m03()) / clip.w;
					float pull = side * (.075f + wave * .21f);
					float shear = (.03f + wave * .07f) * Mth.sin(y * 5 + side * 2 + f.time * .11f);
					float edge = Mth.clamp(Math.min(y, 4 - y) * 3, 0, 1);
					float opacity = outside ? 0 : scale * edge * (f.preview ? wave : span);
					out.addVertex(vertex.x, vertex.y, vertex.z)
						.setUv(dx * pull - dy * shear, dy * pull + dx * shear)
						.setColor(1f, 1f, 1f, opacity);
				}
			}
		}
	}

	static void flush(MultiBufferSource.BufferSource buffers) {
		if (!pending) return;
		pending = false;
		var client = Minecraft.getInstance();
		var target = client.getMainRenderTarget();
		long tick = client.level.getGameTime();
		int previousTexture = RenderSystem.getShaderTexture(0);
		int unit = GlStateManager._getActiveTexture();
		int read = GlStateManager._getInteger(GL_READ_FRAMEBUFFER_BINDING);
		RenderSystem.activeTexture(GL_TEXTURE0);
		int bound = GlStateManager._getInteger(GL_TEXTURE_BINDING_2D);
		try {
			if (snapshot == 0 || width != target.viewWidth || height != target.viewHeight) {
				copiedTick = Long.MIN_VALUE;
				if (snapshot == 0) snapshot = TextureUtil.generateTextureId();
				width = target.viewWidth;
				height = target.viewHeight;
				TextureUtil.prepareImage(snapshot, width, height);
				GlStateManager._texParameter(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
				GlStateManager._texParameter(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
				GlStateManager._texParameter(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
				GlStateManager._texParameter(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			}
			RenderSystem.bindTexture(snapshot);
			// Reuse only the scenery within a stationary tick. Displacement animates every frame.
			// Leave 12 pixels for band movement, plus 34 for shader displacement and filtering.
			if (tick != copiedTick || left < copiedLeft || right > copiedRight || bottom < copiedBottom || top > copiedTop) {
				copiedLeft = left - 12;
				copiedRight = right + 12;
				copiedBottom = bottom - 12;
				copiedTop = top + 12;
				int x = Math.max(0, copiedLeft - 34), y = Math.max(0, copiedBottom - 34);
				int dx = Math.min(width, copiedRight + 34) - x, dy = Math.min(height, copiedTop + 34) - y;
				if (dx > 0 && dy > 0) {
					GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER, target.frameBufferId);
					GlStateManager._glCopyTexSubImage2D(GL_TEXTURE_2D, 0, x, y, x, y, dx, dy);
					copiedTick = tick;
				}
			}
			RenderSystem.setShaderTexture(0, snapshot);
			buffers.endBatch(BAND);
		} finally {
			GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
			RenderSystem.setShaderTexture(0, previousTexture);
			RenderSystem.activeTexture(GL_TEXTURE0);
			RenderSystem.bindTexture(bound);
			RenderSystem.activeTexture(unit);
		}
	}
}
