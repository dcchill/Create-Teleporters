package net.createteleporters.mixin;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageSyncData;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import net.createteleporters.rift.WarpDrive;
import net.minecraft.network.syncher.EntityDataAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = CarriageContraptionEntity.class, remap = false)
public abstract class WarpControlsMixin implements WarpDrive.Controls {
	@Shadow @Final private static EntityDataAccessor<CarriageSyncData> CARRIAGE_DATA;
	@Shadow double navDistanceTotal;
	@Unique private UUID ctp$approach;
	@Unique private boolean ctp$accelerating;

	@Override
	public void ctp$warpSync(UUID station, double distance) {
		var entity = (CarriageContraptionEntity)(Object)this;
		if (entity.getControllingPlayer().isPresent()) {
			ctp$approach = station;
			ctp$accelerating = true;
			navDistanceTotal = distance;
		}
		entity.syncCarriage();
		entity.getEntityData().set(CARRIAGE_DATA, entity.getCarriageData(), true);
	}

	// Create normally cancels arrival as soon as Space is released. Feed its regular
	// arrival branch until docking, then wait for the driver to release acceleration.
	@ModifyVariable(method = "control", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Collection<Integer> ctp$keepBraking(Collection<Integer> held) {
		var entity = (CarriageContraptionEntity)(Object)this;
		if (ctp$approach == null || entity.getCarriage() == null || held.contains(5)) return held;
		var train = entity.getCarriage().train;
		boolean accelerating = held.contains(0) || held.contains(1);
		if (train.navigation.destination != null && ctp$approach.equals(train.navigation.destination.id)) {
			ctp$accelerating = accelerating;
			return List.of(4);
		}
		if (ctp$approach.equals(train.currentStation) && ctp$accelerating && accelerating) return List.of(4);
		ctp$approach = null;
		return held;
	}
}
