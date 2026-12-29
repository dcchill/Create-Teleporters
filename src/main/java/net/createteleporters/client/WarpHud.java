package net.createteleporters.client;

import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsHandler;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import java.util.Locale;
import java.util.UUID;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.network.WarpPackets.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = CreateteleportersMod.MODID, value = Dist.CLIENT)
public final class WarpHud {
	private static final KeyMapping WARP = new KeyMapping("key.createteleporters.warp", GLFW.GLFW_KEY_G, "key.categories.createteleporters");
	private static Status status;
	private static float glow;
	private static int rush;
	private static UUID jumping;
	private static boolean pressed;

	@EventBusSubscriber(modid = CreateteleportersMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
	public static class Keys {
		@SubscribeEvent public static void register(RegisterKeyMappingsEvent event) { event.register(WARP); }
	}

	public static void status(Status value) { status = value; }

	public static boolean warping(CarriageContraptionEntity cab) {
		return rush > 0 && jumping.equals(cab.trainId);
	}

	public static void jump(Jump message) {
		var mc = Minecraft.getInstance();
		if (mc.level == null) return;
		if (message.rider()) {
			rush = 14;
			jumping = message.train();
		}
		var train = Create.RAILWAYS.sided(mc.level).trains.get(message.train());
		if (train == null) return;
		for (var car : train.carriages) {
			var part = car.getDimensionalIfPresent(mc.level.dimension());
			if (part != null && part.entity.get() != null) {
				part.pointsInitialised = false;
				part.entity.get().firstPositionUpdate = true;
			}
		}
	}

	private static boolean driving() {
		return status != null && ControlsHandler.getContraption() instanceof CarriageContraptionEntity cab
			&& !cab.isRemoved() && status.train().equals(cab.trainId);
	}

	@SubscribeEvent
	public static void tick(ClientTickEvent.Post event) {
		var mc = Minecraft.getInstance();
		if (mc.isPaused()) return;
		if (mc.level == null) rush = 0;
		if (rush > 0) rush--;
		boolean click = WARP.consumeClick();
		while (WARP.consumeClick()) { /* discard keyboard repeats */ }
		if (!driving()) {
			status = null;
			glow = 0;
		} else {
			boolean ready = status.state() == State.READY;
			float brightness = switch (status.state()) {
				case OFF, ARRIVING -> 0;
				case READY, LOADING -> 1;
				default -> .45f;
			};
			glow = Mth.approach(glow, brightness, .22f);
			if (ready && mc.screen == null && click && !pressed)
				PacketDistributor.sendToServer(new Request(status.train(), status.station()));
		}
		pressed = WARP.isDown();
	}

	private static int tint(int color, float amount) {
		return (int)(255 * Mth.clamp(amount, 0, 1)) << 24 | color;
	}

	private static void star(GuiGraphics g, int x, int y, int radius, float strength) {
		if (radius > 0) {
			int glow = tint(0xe2adff, strength * .8f);
			g.fill(x - radius, y, x + radius + 1, y + 1, glow);
			g.fill(x, y - radius, x + 1, y + radius + 1, glow);
		}
		g.fill(x, y, x + 1, y + 1, tint(0xffffff, strength));
	}

	public static void render(GuiGraphics g, float partial) {
		if (!driving() || status.state() == State.OFF && glow == 0) return;
		var mc = Minecraft.getInstance();
		int mid = g.guiWidth() / 2, x = mid - 91, y = g.guiHeight() - 29;
		float time = (mc.level.getGameTime() % 24000) + partial;
		boolean minimal = mc.options.particles().get() == ParticleStatus.MINIMAL;
		if (glow > 0) {
			// Keep the throttle pointer, direction indicator and Create's segmented outline readable.
			g.fill(x, y, x + 182, y + 5, tint(0x9138ed, glow * .64f));
			for (int i = 0; i < 5; i++) {
				int left = (int)(time * 2.5f + i * 45) % 225 - 26;
				for (int row = 0; row < 5; row++) {
					int start = left - row;
					if (start < 0 || start >= 182) continue;
					g.fill(x + start, y + row, x + Math.min(182, start + 9), y + row + 1, tint(0xf0bcff, glow * .48f));
					g.fill(x + start, y + row, x + Math.min(182, start + 2), y + row + 1, tint(0xffffff, glow * .7f));
				}
			}
			if (!minimal) for (int i = 0; i < 23; i++) {
				float life = ((time + i * 7) % 28) / 28;
				float shine = Mth.sin(life * Mth.PI);
				int dx = (int)((i * 61 + time * .32f) % 180);
				star(g, x + dx, y + 4 - (int)(life * (6 + i % 9)), i % 3 == 0 ? (int)(shine * 2.5f) : 0, glow * shine);
			}
		}
		if (status.state() == State.OFF || status.state() == State.ARRIVING) return;
		var font = mc.font;
		var key = WARP.getTranslatedKeyMessage();
		var name = font.plainSubstrByWidth(status.name(), Math.max(38, g.guiWidth() - 182));
		String prefix = "hud.createteleporters.warp.";
		var text = Component.translatable(prefix + status.state().name().toLowerCase(Locale.ROOT), key, name, status.cost());
		int width = font.width(text);
		float scale = Math.min(1, (g.guiWidth() - 16f) / Math.max(1, width));
		g.pose().pushPose();
		g.pose().translate(mid, y - 43, 110);
		g.pose().scale(scale, scale, 1);
		int w = width / 2 + 6;
		boolean active = status.state() == State.READY || status.state() == State.LOADING;
		g.fill(-w, -2, w, 11, 0xde160e24);
		g.fill(-w, 10, w, 11, active ? 0xffbd7cff : 0xffc17e61);
		g.drawCenteredString(font, text, 0, 0, active ? 0xfff4dbff : 0xffffc59d);
		g.pose().popPose();
	}

	@SubscribeEvent
	public static void streaks(RenderGuiEvent.Post event) {
		if (rush == 0) return;
		var mc = Minecraft.getInstance();
		float strength = mc.options.screenEffectScale().get().floatValue();
		if (strength <= 0 || mc.options.particles().get() == ParticleStatus.MINIMAL) return;
		var g = event.getGuiGraphics();
		float time = 1 - (rush - event.getPartialTick().getGameTimeDeltaPartialTick(false)) / 14f;
		float fade = Mth.sin(time * Mth.PI) * strength;
		int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
		g.fill(0, 0, g.guiWidth(), g.guiHeight(), tint(0x983aff, .22f * fade));
		for (int i = 0; i < 80; i++) {
			float angle = i * 2.39996f, radius = .12f + (time * 1.2f + i * .371f) % 1.25f;
			float u = cx * Mth.cos(angle), v = cy * Mth.sin(angle);
			for (int j = 0; j < 8; j++) {
				float r = radius - j * .009f;
				star(g, cx + (int)(u * r), cy + (int)(v * r), j == 0 ? 1 : 0, fade * (1 - j / 8f));
			}
		}
	}
}
