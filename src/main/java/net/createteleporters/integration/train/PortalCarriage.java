package net.createteleporters.integration.train;

import net.minecraft.nbt.CompoundTag;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import java.util.Map;

public interface PortalCarriage {
	CarriageContraption ctp$structure(ServerLevel level);
	Map<ResourceKey<Level>, Carriage.DimensionalCarriageEntity> ctp$entities();
	Map<Integer, CompoundTag> ctp$passengers();
	PortalCarriageState ctp$state();
}
