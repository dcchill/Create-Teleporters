package net.createteleporters.mixin;

import net.createteleporters.integration.ImmersivePortalsIntegration;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "qouteall.imm_ptl.core.portal.Portal", remap = false)
public abstract class ImmersivePortalFuelMixin {
    @Shadow public String portalTag;

    @Inject(method = "canTeleportEntity", at = @At("RETURN"), cancellable = true)
    private void ctp$checkTravelFuel(Entity traveler, CallbackInfoReturnable<Boolean> cir) {
        Entity portal = (Entity) (Object) this;
        if (cir.getReturnValue() && portal.level() instanceof ServerLevel
                && ImmersivePortalsIntegration.isQuantumPortal(portalTag)
                && !ImmersivePortalsIntegration.hasTravelFuel(portal, portalTag)) cir.setReturnValue(false);
    }

    @Inject(method = "onEntityTeleportedOnServer", at = @At("HEAD"))
    private void ctp$consumeTravelFuel(Entity traveler, CallbackInfo ci) {
        Entity portal = (Entity) (Object) this;
        if (portal.level() instanceof ServerLevel && ImmersivePortalsIntegration.isQuantumPortal(portalTag))
            ImmersivePortalsIntegration.consumeTravelFuel(portal, portalTag);
    }
}
