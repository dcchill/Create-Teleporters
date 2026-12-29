package net.createteleporters.mixin;

import com.simibubi.create.content.trains.TrainHUD;
import net.createteleporters.client.WarpHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TrainHUD.class, remap = false)
public abstract class WarpHudMixin {
	@Inject(method = "renderOverlay", at = @At("TAIL"))
	private static void ctp$renderWarp(GuiGraphics graphics, DeltaTracker delta, CallbackInfo ci) {
		WarpHud.render(graphics, delta.getGameTimeDeltaPartialTick(false));
	}
}
