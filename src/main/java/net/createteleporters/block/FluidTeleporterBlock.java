package net.createteleporters.block;

import java.util.List;
import net.createteleporters.block.entity.FluidTeleporterBlockEntity;
import net.createteleporters.init.CreateteleportersModItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidUtil;

public final class FluidTeleporterBlock extends Block implements EntityBlock {
    public FluidTeleporterBlock() {
        super(Properties.of().strength(2, 12).sound(SoundType.COPPER).requiresCorrectToolForDrops().noOcclusion());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FluidTeleporterBlockEntity(pos, state);
    }

    @Override
    public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return side != null;
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (!(level instanceof ServerLevel server)) return null;
        return (world, pos, block, entity) -> {
            if ((world.getGameTime() + pos.asLong()) % 5 == 0 && entity instanceof FluidTeleporterBlockEntity teleporter)
                teleporter.transfer(server);
        };
    }

    private static boolean isLink(ItemStack stack) {
        return stack.is(CreateteleportersModItems.TP_LINK.get()) || stack.is(CreateteleportersModItems.ADV_TPLINK.get());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                               Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        boolean link = isLink(stack);
        if (!link && stack.getCapability(Capabilities.FluidHandler.ITEM) == null)
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (player.mayBuild() && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof FluidTeleporterBlockEntity teleporter) {
            if (link) {
                if (!teleporter.install(player, hand)) {
                    player.displayClientMessage(Component.translatable(getDescriptionId() + ".invalid"), true);
                    return ItemInteractionResult.CONSUME;
                }
            } else {
                FluidUtil.interactWithFluidHandler(player, hand, teleporter.getFluidHandler(hit.getDirection()));
            }
            player.displayClientMessage(teleporter.status(server), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty() || isLink(player.getOffhandItem())) return InteractionResult.PASS;
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof FluidTeleporterBlockEntity teleporter) {
            if (player.isShiftKeyDown() && player.mayBuild()) player.setItemInHand(InteractionHand.MAIN_HAND, teleporter.removeLink());
            player.displayClientMessage(teleporter.status(server), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && !moving && !level.isClientSide()
                && level.getBlockEntity(pos) instanceof FluidTeleporterBlockEntity teleporter && !teleporter.isRemoved())
            popResource(level, pos, teleporter.removeLink());
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        for (String key : List.of("link", "ports", "rate", "inspect"))
            lines.add(Component.translatable(getDescriptionId() + "." + key).withStyle(ChatFormatting.GRAY));
    }
}
