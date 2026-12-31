package net.createteleporters.block;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.createteleporters.init.CreateteleportersModItems;
import net.createteleporters.util.CustomPortalTeleportMode;
import net.createteleporters.world.inventory.QuantumDialerMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;

@EventBusSubscriber(modid = CreateteleportersMod.MODID)
public final class QuantumDialerBlock extends Block implements EntityBlock, IWrenchable {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    private static final VoxelShape NORTH = box(1, 1, 10, 15, 15, 16);
    private static final VoxelShape EAST = box(0, 1, 1, 6, 15, 15);
    private static final VoxelShape SOUTH = box(1, 1, 0, 15, 15, 6);
    private static final VoxelShape WEST = box(10, 1, 1, 16, 15, 15);
    private static final String KEY = "block.createteleporters.quantum_dialer.";

    public QuantumDialerBlock() {
        super(Properties.of().sound(SoundType.COPPER).strength(1.5f, 6).requiresCorrectToolForDrops().noOcclusion());
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public QuantumDialerBlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new QuantumDialerBlockEntity(pos, state);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction side = context.getClickedFace();
        if (!side.getAxis().isHorizontal()) return null;
        var level = context.getLevel();
        var support = context.getClickedPos().relative(side.getOpposite());
        if (!(level.getBlockEntity(support) instanceof CustomPortalBaseBlockEntity base)
                || QuantumDialerBlockEntity.attached(base) != null) return null;
        return defaultBlockState().setValue(FACING, side);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction side = state.getValue(FACING);
        BlockState support = level.getBlockState(pos.relative(side.getOpposite()));
        return support.getBlock() instanceof CustomPortalBaseBlock
            && support.getValue(CustomPortalBaseBlock.FACING).getAxis() == side.getAxis();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        if (side == state.getValue(FACING).getOpposite() && !canSurvive(state, level, pos))
            return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, side, neighbor, level, pos, neighborPos);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case EAST -> EAST;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            default -> NORTH;
        };
    }

    @Override
    public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return side != null;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos from, boolean moving) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof QuantumDialerBlockEntity dialer)
            dialer.updateSelection();
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof QuantumDialerBlockEntity dialer) dialer.updateSelection();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!level.isClientSide && !next.is(this) && !moving
                && level.getBlockEntity(pos) instanceof QuantumDialerBlockEntity dialer && !dialer.isRemoved())
            dialer.dropLinks();
        super.onRemove(state, level, pos, next, moving);
    }

    private static boolean isLink(ItemStack stack) {
        return stack.is(CreateteleportersModItems.ADV_TPLINK.get()) || stack.is(CreateteleportersModItems.TP_LINK.get());
    }

    // Sneaking normally skips block use when either hand holds an item. Let the
    // dial open before a held TP Link can save the dial itself as its destination.
    @SubscribeEvent
    public static void allowLinkEditing(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity().isShiftKeyDown()
                && event.getUseBlock().isDefault() && (event.getItemStack().isEmpty() || isLink(event.getItemStack()))
                && event.getLevel().getBlockState(event.getPos()).getBlock() instanceof QuantumDialerBlock)
            event.setUseBlock(TriState.TRUE);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (player.isShiftKeyDown() || !isLink(stack))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && player.mayBuild() && level.getBlockEntity(pos) instanceof QuantumDialerBlockEntity dialer) {
            if (dialer.insert(stack, player.isCreative())) {
                showSelection(player, dialer);
            } else {
                String error = !QuantumDialerBlockEntity.isSavedLink(stack) ? "unsaved" : dialer.power() > 0 ? "occupied" : "full";
                player.displayClientMessage(Component.translatable(KEY + error), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isShiftKeyDown() && isLink(player.getOffhandItem()))
            return InteractionResult.PASS;
        if (!level.isClientSide && player.mayBuild() && level.getBlockEntity(pos) instanceof QuantumDialerBlockEntity dialer) {
            if (player.isShiftKeyDown()) {
                player.openMenu(new SimpleMenuProvider((id, inventory, viewer) ->
                    new QuantumDialerMenu(id, inventory, dialer), getName()));
            } else {
                dialer.cycle();
                showSelection(player, dialer);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null || !player.mayBuild()) return InteractionResult.PASS;
        if (!level.isClientSide && level.getBlockEntity(context.getClickedPos()) instanceof QuantumDialerBlockEntity dialer) {
            dialer.cycle();
            showSelection(player, dialer);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void showSelection(Player player, QuantumDialerBlockEntity dialer) {
        BlockPos support = dialer.getBlockPos().relative(dialer.getBlockState().getValue(FACING).getOpposite());
        if (!CustomPortalTeleportMode.isCoordinateMode(player.level(), support)) {
            player.displayClientMessage(Component.translatable(KEY + "inactive"), true);
        } else if (dialer.selectedSlot() == 0) {
            player.displayClientMessage(Component.translatable(KEY + "unsaved"), true);
        } else {
            String key = dialer.power() > 0 ? "powered" : "selected";
            player.displayClientMessage(Component.translatable(KEY + key, dialer.selectedSlot(), dialer.destination()), true);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(KEY + "mount").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(KEY + "store").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(KEY + "cycle").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(KEY + "signal").withStyle(ChatFormatting.LIGHT_PURPLE));
    }
}
