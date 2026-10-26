package net.createteleporters.mixin;

import net.createteleporters.integration.AeronauticsPortalIntegration;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "qouteall.imm_ptl.core.compat.ship_portals.IPShipPortals", remap = false)
public abstract class AeronauticsMountedPortalMixin {
    @Inject(method = "isShipMounted", at = @At("HEAD"), cancellable = true)
    private static void ctp$recognizeEitherMountedEnd(@Coerce Entity portal, CallbackInfoReturnable<Boolean> cir) {
        // The fork only examines the holder's this-side driver; our destination may have its own carrier.
        if (AeronauticsPortalIntegration.isMounted(portal)) cir.setReturnValue(true);
    }
}
