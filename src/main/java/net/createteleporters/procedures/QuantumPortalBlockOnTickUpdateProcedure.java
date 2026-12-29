package net.createteleporters.procedures;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.BlockPos;

import net.createteleporters.block.QuantumPortalBlockBlock;

public class QuantumPortalBlockOnTickUpdateProcedure {
	public static void execute(LevelAccessor world, double x, double y, double z) {
		BlockPos portalPos = BlockPos.containing(x, y, z);

		BlockPos basePos = QuantumPortalBlockBlock.findPortalBase(world, portalPos);
		BlockEntity controller = basePos == null ? null : world.getBlockEntity(basePos);
		if (controller == null || !controller.getPersistentData().getBoolean("portalActive")) {
			if (!world.isClientSide()) {
				world.setBlock(portalPos, Blocks.AIR.defaultBlockState(), 3);
			}
			return;
		}

		if (world instanceof ServerLevel level) {
			// Each cell ticks every three ticks. Keep the expected particle count
			// and packet rate bounded as the opening grows.
			var data = controller.getPersistentData();
			int width = data.getInt("portalMaxExtent") - data.getInt("portalMinExtent") - 1;
			int area = width * (data.getInt("portalHeight") - 1);
			if (area <= 6 || level.random.nextInt(area) < 6)
				level.sendParticles(ParticleTypes.PORTAL, x, y, z, 1, 1, 1, 1, 0.1);
		}
	}
}
