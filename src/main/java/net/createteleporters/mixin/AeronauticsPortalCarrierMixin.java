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
@Mixin(targets = "qouteall.imm_ptl.core.compat.ship_portals.IPShipPortalAnchors", remap = false)
public abstract class AeronauticsPortalCarrierMixin {
    @Inject(method = "isCarriedBy", at = @At("HEAD"), cancellable = true)
    private static void ctp$excludeBothCarriers(@Coerce Entity portal, @Coerce Object ship, CallbackInfoReturnable<Boolean> cir) {
        if (AeronauticsPortalIntegration.isCarrier(portal, ship)) cir.setReturnValue(true);
    }
}
