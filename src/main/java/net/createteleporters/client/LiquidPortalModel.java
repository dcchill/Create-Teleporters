package net.createteleporters.client;

import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

final class LiquidPortalModel extends BakedModelWrapper<BakedModel> {
	private static final ModelProperty<Boolean> REPLACED = new ModelProperty<>();

	LiquidPortalModel(BakedModel original) {
		super(original);
	}

	@Override
	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		return super.getModelData(level, pos, state, data).derive()
			.with(REPLACED, CustomPortalSurfaceClient.owner(level, pos) != null).build();
	}

	@Override
	public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
		return Boolean.TRUE.equals(data.get(REPLACED)) ? List.of() : super.getQuads(state, side, random, data, type);
	}
}
