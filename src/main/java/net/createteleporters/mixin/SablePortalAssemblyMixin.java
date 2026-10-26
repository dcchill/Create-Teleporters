package net.createteleporters.mixin;

import net.createteleporters.integration.PortalLinkRelocations;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper", remap = false)
public abstract class SablePortalAssemblyMixin {
    @Inject(method = "moveOtherStuff", at = @At("HEAD"))
    private static void ctp$beforeEntitiesMove(ServerLevel level, @Coerce Object transform,
            Iterable<BlockPos> positions, @Coerce Object bounds, CallbackInfo ci) {
        PortalLinkRelocations.beforeMove(level, transform, positions);
    }

    @Inject(method = "moveBlocks", at = @At("RETURN"))
    private static void ctp$afterBlocksMove(ServerLevel level, @Coerce Object transform,
            Iterable<BlockPos> positions, CallbackInfo ci) {
        PortalLinkRelocations.afterMove(level, transform);
    }
}
