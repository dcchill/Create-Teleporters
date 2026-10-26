package net.createteleporters.mixin;

import net.createteleporters.integration.AeronauticsPortalIntegration;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap = false)
public abstract class SablePortalRemovalMixin {
    @WrapOperation(method = "removeSubLevel(IILdev/ryanhcode/sable/sublevel/storage/SubLevelRemovalReason;)V",
        at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/SubLevel;onRemove()V"))
    private void ctp$carrierRemoved(@Coerce Object ship, Operation<Void> original, int x, int z, @Coerce Object reason) {
        AeronauticsPortalIntegration.carrierRemoved(ship, reason);
        original.call(ship);
    }
}
