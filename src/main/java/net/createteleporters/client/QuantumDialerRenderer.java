package net.createteleporters.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.block.QuantumDialerBlock;
import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;

public final class QuantumDialerRenderer implements BlockEntityRenderer<QuantumDialerBlockEntity> {
    static final ModelResourceLocation NEEDLE = ModelResourceLocation.standalone(
        ResourceLocation.fromNamespaceAndPath(CreateteleportersMod.MODID, "block/quantum_dialer_needle"));
    private final ModelBlockRenderer renderer;

    public QuantumDialerRenderer(BlockEntityRendererProvider.Context context) {
        renderer = context.getBlockRenderDispatcher().getModelRenderer();
    }

    @Override
    public void render(QuantumDialerBlockEntity dialer, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        var state = dialer.getBlockState();
        var facing = state.getValue(QuantumDialerBlock.FACING);
        var needle = Minecraft.getInstance().getModelManager().getModel(NEEDLE);
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        pose.mulPose(Axis.ZP.rotationDegrees(dialer.needleAngle(partialTick)));
        pose.translate(-.5, -.5, -.5);
        renderer.renderModel(pose.last(), buffers.getBuffer(RenderType.cutout()), state, needle,
            1, 1, 1, light, overlay, ModelData.EMPTY, null);
        pose.popPose();
    }
}
