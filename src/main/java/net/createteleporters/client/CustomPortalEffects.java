package net.createteleporters.client;

import net.createteleporters.CreateteleportersMod;
import net.createteleporters.configuration.CTPClientConfiguration;
import net.createteleporters.network.CustomPortalEffectPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

@EventBusSubscriber(modid = CreateteleportersMod.MODID, value = Dist.CLIENT)
public final class CustomPortalEffects {
	private static byte phase = CustomPortalEffectPayload.CANCEL;
	private static int age = 1;
	private static int duration = 1;
	private static int color = 0xB24CFF;
	private static float cancelStart;

	private CustomPortalEffects() {
	}

	public static void accept(CustomPortalEffectPayload message) {
		color = message.color();
		if (message.phase() == CustomPortalEffectPayload.CANCEL) {
			cancelStart = intensity(0);
			duration = 5;
		} else {
			duration = message.duration() > 0 ? message.duration() : message.phase() == CustomPortalEffectPayload.CHARGE ? 11 : 15;
		}
		phase = message.phase();
		age = 0;
	}

	@SubscribeEvent
	public static void tick(ClientTickEvent.Post event) {
		if (!Minecraft.getInstance().isPaused() && age < duration)
			age++;
	}

	@SubscribeEvent
	public static void glow(RenderGuiEvent.Pre event) {
		if (age >= duration) return;
		float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
		float strength = intensity(partial) * Minecraft.getInstance().options.screenEffectScale().get().floatValue();
		int alpha = (int) (105 * strength);
		if (alpha == 0) return;

		var gui = event.getGuiGraphics();
		int width = gui.guiWidth(), height = gui.guiHeight();
		int edge = Math.round(height * (.09f + strength * .18f));
		int clear = color & 0xffffff;
		int tint = (alpha << 24) | clear;
		gui.fillGradient(0, 0, width, edge, tint, clear);
		gui.fillGradient(0, height - edge, width, height, clear, tint);
	}

	@SubscribeEvent
	public static void camera(ViewportEvent.ComputeCameraAngles event) {
		if (!CTPClientConfiguration.PORTAL_CAMERA_SHAKE.get()) return;
		float strength = intensity((float) event.getPartialTick())
			* Minecraft.getInstance().options.screenEffectScale().get().floatValue();
		if (strength <= 0.001f)
			return;
		double time = age + event.getPartialTick();
		event.setRoll(event.getRoll() + (float) Math.sin(time * 1.8) * 2.5f * strength);
		event.setPitch(event.getPitch() + (float) Math.sin(time * 2.7) * 0.75f * strength);
	}

	private static float intensity(float partialTick) {
		if (age >= duration)
			return 0;
		float progress = Mth.clamp((age + partialTick) / duration, 0, 1);
		if (phase == CustomPortalEffectPayload.CHARGE)
			return progress * progress;
		if (phase == CustomPortalEffectPayload.ARRIVAL)
			return (1 - progress) * (1 - progress);
		return cancelStart * (1 - progress);
	}
}
