package net.createteleporters.mixin;

import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = SingleBlockEntityEdgePoint.class, remap = false)
public abstract class PortalStationMixin {
	// Track propagation can remove a node across a portal. Create passes the level
	// of the rail update, but only the station's own block entity can reattach it.
	@ModifyVariable(method = "invalidate", at = @At("HEAD"), argsOnly = true)
	private LevelAccessor ctp$stationLevel(LevelAccessor level) {
		if (!((Object) this instanceof GlobalStation station) || !(level instanceof ServerLevel source)) return level;
		var dimension = station.getBlockEntityDimension();
		if (dimension == null || dimension == source.dimension()) return level;
		ServerLevel target = source.getServer().getLevel(dimension);
		return target == null ? level : target;
	}
}
