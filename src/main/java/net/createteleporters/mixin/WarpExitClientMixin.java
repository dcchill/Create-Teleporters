package net.createteleporters.mixin;

import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createteleporters.client.RiftEffects;
import net.createteleporters.integration.train.PortalCarriageEntity;
import net.createteleporters.integration.train.PortalCarriageState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CarriageContraptionEntity.class, remap = false)
public abstract class WarpExitClientMixin {
	@Unique private boolean ctp$renderingExit;

	// Create can reset its portal bounds as it binds a freshly tracked carriage.
	// Apply the warp section after binding, before either rendering backend sees it.
	@Inject(method = "tickContraption", at = @At("TAIL"))
	private void ctp$revealExit(CallbackInfo ci) {
		var entity = (CarriageContraptionEntity)(Object)this;
		var warp = (PortalCarriageEntity)entity;
		if (!ctp$renderingExit && !warp.ctp$emerging()) return;
		var car = entity.getCarriage();
		if (car == null || !(entity.getContraption() instanceof CarriageContraption cc)) return;
		var portion = PortalCarriageState.forEntity(car, entity);
		if (!warp.ctp$emerging() || portion.pivot != null || PortalCarriageState.of(car).active()) {
			if (ctp$renderingExit) portion.updateRenderedCutoff();
			ctp$renderingExit = false;
			return;
		}

		int min = RiftEffects.exitRow(entity, cc, warp.ctp$warpMin());
		int max = RiftEffects.exitRow(entity, cc, warp.ctp$warpMax());
		// A late wheel correction must not pull a revealed row back into the tear.
		if (ctp$renderingExit && !cc.notInPortal()) {
			min = Math.min(min, cc.portalCutoffMin);
			max = Math.max(max, cc.portalCutoffMax);
		}
		ctp$renderingExit = true;
		if (cc.portalCutoffMin == min && cc.portalCutoffMax == max) return;
		cc.portalCutoffMin = min;
		cc.portalCutoffMax = max;
		entity.updateRenderedPortalCutoff();
		cc.invalidateClientContraptionStructure();
		cc.invalidateClientContraptionChildren();
	}
}
