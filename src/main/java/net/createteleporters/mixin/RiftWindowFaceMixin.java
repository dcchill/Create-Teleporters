package net.createteleporters.mixin;

import net.createteleporters.integration.RiftWindow;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "qouteall.imm_ptl.core.portal.Portal", remap = false)
public abstract class RiftWindowFaceMixin extends Entity implements RiftWindow.Face {
    @Unique private boolean ctp$temporaryRift;

    protected RiftWindowFaceMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public void ctp$markTemporaryRift() {
        ctp$temporaryRift = true;
    }

    // Skip disk persistence only. Revamped still needs its normal pairing and sync packets.
    @Override
    public boolean saveAsPassenger(CompoundTag tag) {
        return !ctp$temporaryRift && super.saveAsPassenger(tag);
    }
}
