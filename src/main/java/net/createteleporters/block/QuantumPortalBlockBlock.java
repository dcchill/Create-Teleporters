package net.createteleporters.block;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.util.RandomSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.integration.ImmersivePortalsIntegration;
import net.createteleporters.util.CustomPortalSetup;
import net.createteleporters.procedures.QuantumPortalBlockOnTickUpdateProcedure;

import java.util.Map;
import java.util.HashMap;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public class QuantumPortalBlockBlock extends IronBarsBlock {
	private static final int PORTAL_BASE_SEARCH_RADIUS = 23;
	private static final String PORTAL_COLOR_TAG = "portalColor";
	public static final EnumProperty<DyeColor> COLOR = EnumProperty.create("color", DyeColor.class);
	private static final Map<String, String> BOUND_TRAIN_TRACK_REFRESH_KEYS = new ConcurrentHashMap<>();
	private static final Map<LevelAccessor, Map<BlockPos, BlockPos>> PORTAL_BASE_CACHE = new WeakHashMap<>();

	public QuantumPortalBlockBlock() {
		super(BlockBehaviour.Properties.of().sound(SoundType.GLASS).strength(-1, 3600000).lightLevel(state -> 15).noOcclusion().hasPostProcess((bs, br, bp) -> true).emissiveRendering((bs, br, bp) -> true).isRedstoneConductor((bs, br, bp) -> false));
		this.registerDefaultState(this.defaultBlockState().setValue(COLOR, DyeColor.PURPLE));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(COLOR);
	}

	@Override
	protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level world, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (!(stack.getItem() instanceof DyeItem dyeItem)) {
			return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
		}
		if (world.isClientSide()) {
			return ItemInteractionResult.SUCCESS;
		}

		DyeColor color = dyeItem.getDyeColor();
		BlockPos basePos = findPortalBase(world, pos);
		if (basePos == null) {
			return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
		}

		boolean changed = setPortalColor(world, basePos, color);
		if (world instanceof ServerLevel serverLevel) {
			changed |= setLinkedPortalColor(serverLevel, basePos, color);
		}
		if (changed && !player.getAbilities().instabuild) {
			stack.shrink(1);
		}
		return ItemInteractionResult.SUCCESS;
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	public int getLightBlock(BlockState state, BlockGetter worldIn, BlockPos pos) {
		return 0;
	}

	@Override
	public void onPlace(BlockState blockstate, Level world, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(blockstate, world, pos, oldState, moving);
		world.scheduleTick(pos, this, 3);
		scheduleAdjacentCreateTracks(world, pos);
	}

	@Override
	public void onRemove(BlockState state, Level world, BlockPos pos, BlockState newState, boolean moving) {
		super.onRemove(state, world, pos, newState, moving);
		if (!newState.is(this)) removeCachedPortalBase(world, pos);
	}

	@Override
	public void tick(BlockState blockstate, ServerLevel world, BlockPos pos, RandomSource random) {
		super.tick(blockstate, world, pos, random);
		QuantumPortalBlockOnTickUpdateProcedure.execute(world, pos.getX(), pos.getY(), pos.getZ());
		scheduleAdjacentCreateTracks(world, pos);
		world.scheduleTick(pos, this, 3);
	}

	private static void scheduleAdjacentCreateTracks(Level world, BlockPos pos) {
		if (!(world instanceof ServerLevel serverLevel) || !hasAdjacentCreateTrack(serverLevel, pos)) {
			return;
		}

		String readyLinkKey = getReadyLinkedPortalRefreshKey(serverLevel, pos);
		if (readyLinkKey == null) {
			return;
		}

		for (Direction direction : Direction.Plane.HORIZONTAL) {
			BlockPos trackPos = pos.relative(direction);
			BlockState trackState = serverLevel.getBlockState(trackPos);
			Block trackBlock = trackState.getBlock();
			if (!isCreateTrackBlock(trackBlock)) {
				continue;
			}

			String boundTrackKey = getBoundCreatePortalTrackKey(serverLevel, trackPos);
			String trackStateKey = boundTrackKey == null ? "<unbound>" : boundTrackKey;
			if (shouldRefreshBoundPortalTrack(serverLevel, pos, trackPos, readyLinkKey, trackStateKey)) {
				serverLevel.scheduleTick(trackPos, trackBlock, 1);
			}
		}
	}

	private static boolean hasAdjacentCreateTrack(Level world, BlockPos pos) {
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			if (isCreateTrackBlock(world.getBlockState(pos.relative(direction)).getBlock())) {
				return true;
			}
		}

		return false;
	}

	private static boolean isCreateTrackBlock(Block block) {
		try {
			return Class.forName("com.simibubi.create.content.trains.track.ITrackBlock").isInstance(block);
		} catch (ClassNotFoundException | LinkageError ignored) {
			return false;
		}
	}

	private static String getReadyLinkedPortalRefreshKey(ServerLevel sourceLevel, BlockPos portalPos) {
		
		BlockPos basePos = findPortalBase(sourceLevel, portalPos);
		BlockEntity controller = basePos == null ? null : sourceLevel.getBlockEntity(basePos);
		if (controller == null) {
			return null;
		}

		CompoundTag nbt = controller.getPersistentData();
		if (!nbt.getBoolean("isLinked") || !nbt.getBoolean("portalActive") || !isLinkedTargetActive(sourceLevel, nbt)) {
			return null;
		}
		return basePos.asLong() + "|" + nbt.getString("linkedDim") + "|" + nbt.getDouble("linkedX") + "|" + nbt.getDouble("linkedY") + "|" + nbt.getDouble("linkedZ");
	}

	private static String getBoundCreatePortalTrackKey(Level world, BlockPos trackPos) {
		try {
			BlockEntity blockEntity = world.getBlockEntity(trackPos);
			if (blockEntity == null || !Class.forName("com.simibubi.create.content.trains.track.TrackBlockEntity").isInstance(blockEntity)) {
				return null;
			}

			Object boundLocation = blockEntity.getClass().getField("boundLocation").get(blockEntity);
			return boundLocation == null ? null : boundLocation.toString();
		} catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException | LinkageError ignored) {
			return null;
		}
	}

	private static boolean shouldRefreshBoundPortalTrack(ServerLevel level, BlockPos portalPos, BlockPos trackPos, String readyLinkKey, String boundTrackKey) {
		String trackRefreshKey = level.dimension().location() + "|" + portalPos.asLong() + "|" + trackPos.asLong();
		String refreshValue = readyLinkKey + "|" + boundTrackKey;
		String previousValue = BOUND_TRAIN_TRACK_REFRESH_KEYS.put(trackRefreshKey, refreshValue);
		return !refreshValue.equals(previousValue);
	}

	private static boolean isLinkedTargetActive(ServerLevel sourceLevel, CompoundTag nbt) {
		ResourceLocation targetDimLoc = ResourceLocation.tryParse(nbt.getString("linkedDim").trim());
		if (targetDimLoc == null) {
			return false;
		}

		ResourceKey<net.minecraft.world.level.Level> targetDim = ResourceKey.create(Registries.DIMENSION, targetDimLoc);
		ServerLevel targetLevel = sourceLevel.getServer().getLevel(targetDim);
		if (targetLevel == null) {
			return false;
		}

		BlockPos targetBasePos = BlockPos.containing(
			nbt.getDouble("linkedX"),
			nbt.getDouble("linkedY"),
			nbt.getDouble("linkedZ")
		);
		BlockEntity targetBlockEntity = targetLevel.getBlockEntity(targetBasePos);
		return targetBlockEntity != null && targetBlockEntity.getPersistentData().getBoolean("portalActive");
	}

	private static boolean isPortalBlock(BlockPos basePos, BlockPos pos, CompoundTag nbt, boolean frame) {
		if (!nbt.contains("portalHeight") || !nbt.contains("portalMinExtent") || !nbt.contains("portalMaxExtent")) {
			return false;
		}
		int top = nbt.getInt("portalHeight");
		int min = nbt.getInt("portalMinExtent");
		int max = nbt.getInt("portalMaxExtent");
		int y = pos.getY() - basePos.getY();
		int offset;
		switch (nbt.getString("rotation")) {
			case "east", "west" -> {
				if (pos.getX() != basePos.getX()) return false;
				offset = pos.getZ() - basePos.getZ();
			}
			case "north", "south" -> {
				if (pos.getZ() != basePos.getZ()) return false;
				offset = pos.getX() - basePos.getX();
			}
			default -> { return false; }
		}
		if (y < 0 || y > top || offset < min || offset > max) return false;
		return frame == (y == 0 || y == top || offset == min || offset == max);
	}

	public static String getStoredPortalColorName(BlockEntity controller) {
		if (controller == null) {
			return DyeColor.PURPLE.getName();
		}
		String storedColor = controller.getPersistentData().getString(PORTAL_COLOR_TAG);
		for (DyeColor color : DyeColor.values()) {
			if (color.getName().equals(storedColor)) {
				return storedColor;
			}
		}
		return DyeColor.PURPLE.getName();
	}

	public static BlockPos findPortalBase(LevelAccessor world, BlockPos portalPos) {
		Map<BlockPos, BlockPos> cache = PORTAL_BASE_CACHE.computeIfAbsent(world, level -> new HashMap<>());
		BlockPos cachedBase = cache.get(portalPos);
		if (cachedBase != null && isControllerForPortalBlock(world, cachedBase, portalPos, false, false)) return cachedBase;
		cache.remove(portalPos);
		BlockPos base = searchPortalBase(world, portalPos, false, false);
		if (base != null) cache.put(portalPos.immutable(), base);
		return base;
	}

	/** Resolve an actual hit without loading neighboring chunks or caching frame positions. */
	public static BlockPos findLoadedPortalBase(ServerLevel level, BlockPos hit) {
		if (!CustomPortalSetup.loaded(level, hit)) return null;
		BlockState state = level.getBlockState(hit);
		if (state.is(CreateteleportersModBlocks.CUSTOM_PORTAL_BASE.get())) return hit.immutable();
		boolean frame = state.is(CreateteleportersModBlocks.QUANTUM_CASING.get())
			|| state.is(CreateteleportersModBlocks.CUSTOM_PORTAL_BASE_DUMMY_BLOCK.get());
		boolean immersive = ImmersivePortalsIntegration.isPlaceholder(state);
		if (!frame && !immersive && !state.is(CreateteleportersModBlocks.QUANTUM_PORTAL_BLOCK.get())) return null;
		BlockPos base = searchPortalBase(level, hit, frame, true);
		if (immersive && base != null) {
			BlockEntity controller = level.getBlockEntity(base);
			if (controller == null || !ImmersivePortalsIntegration.immersiveArrival(controller)) return null;
		}
		return base;
	}

	private static BlockPos searchPortalBase(LevelAccessor world, BlockPos portalPos, boolean frame, boolean loadedOnly) {
		for (int yOffset = frame ? 0 : 1; yOffset < PORTAL_BASE_SEARCH_RADIUS; yOffset++) {
			int baseY = portalPos.getY() - yOffset;
			for (int horizontalOffset = -PORTAL_BASE_SEARCH_RADIUS; horizontalOffset <= PORTAL_BASE_SEARCH_RADIUS; horizontalOffset++) {
				BlockPos xCandidate = new BlockPos(portalPos.getX() - horizontalOffset, baseY, portalPos.getZ());
				if (isControllerForPortalBlock(world, xCandidate, portalPos, frame, loadedOnly)) return xCandidate;
				BlockPos zCandidate = new BlockPos(portalPos.getX(), baseY, portalPos.getZ() - horizontalOffset);
				if (isControllerForPortalBlock(world, zCandidate, portalPos, frame, loadedOnly)) return zCandidate;
			}
		}
		return null;
	}

	private static void removeCachedPortalBase(LevelAccessor world, BlockPos portalPos) {
		Map<BlockPos, BlockPos> cache = PORTAL_BASE_CACHE.get(world);
		if (cache != null) cache.remove(portalPos);
	}

	private static boolean isControllerForPortalBlock(LevelAccessor world, BlockPos basePos, BlockPos portalPos, boolean frame, boolean loadedOnly) {
		if (loadedOnly && !CustomPortalSetup.loaded(world, basePos)) return false;
		if (!world.getBlockState(basePos).is(CreateteleportersModBlocks.CUSTOM_PORTAL_BASE.get())) {
			return false;
		}
		BlockEntity controller = world.getBlockEntity(basePos);
		return controller != null && isPortalBlock(basePos, portalPos, controller.getPersistentData(), frame);
	}

	private static boolean setLinkedPortalColor(ServerLevel sourceLevel, BlockPos sourceBasePos, DyeColor color) {
		BlockEntity sourceController = sourceLevel.getBlockEntity(sourceBasePos);
		if (sourceController == null || !sourceController.getPersistentData().getBoolean("isLinked")) {
			return false;
		}
		CompoundTag nbt = sourceController.getPersistentData();
		ResourceLocation targetDimLoc = ResourceLocation.tryParse(nbt.getString("linkedDim"));
		if (targetDimLoc == null) {
			return false;
		}
		ServerLevel targetLevel = sourceLevel.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, targetDimLoc));
		if (targetLevel == null) {
			return false;
		}
		BlockPos targetBasePos = BlockPos.containing(nbt.getDouble("linkedX"), nbt.getDouble("linkedY"), nbt.getDouble("linkedZ"));
		return setPortalColor(targetLevel, targetBasePos, color);
	}

	private static boolean setPortalColor(Level world, BlockPos basePos, DyeColor color) {
		BlockEntity controller = world.getBlockEntity(basePos);
		if (controller == null) {
			return false;
		}
		CompoundTag nbt = controller.getPersistentData();
		boolean changed = !color.getName().equals(getStoredPortalColorName(controller));
		nbt.putString(PORTAL_COLOR_TAG, color.getName());
		controller.setChanged();
		world.sendBlockUpdated(basePos, world.getBlockState(basePos), world.getBlockState(basePos), 3);

		if (!nbt.contains("portalHeight") || !nbt.contains("portalMinExtent") || !nbt.contains("portalMaxExtent")) {
			return changed;
		}
		int portalHeight = nbt.getInt("portalHeight");
		int interiorMin = nbt.getInt("portalMinExtent") + 1;
		int interiorMax = nbt.getInt("portalMaxExtent") - 1;
		boolean eastWest = "east".equals(nbt.getString("rotation")) || "west".equals(nbt.getString("rotation"));
		for (int y = 1; y < portalHeight; y++) {
			for (int horizontal = interiorMin; horizontal <= interiorMax; horizontal++) {
				BlockPos portalPos = eastWest ? basePos.offset(0, y, horizontal) : basePos.offset(horizontal, y, 0);
				BlockState portalState = world.getBlockState(portalPos);
				if (portalState.is(CreateteleportersModBlocks.QUANTUM_PORTAL_BLOCK.get()) && portalState.getValue(COLOR) != color) {
					world.setBlock(portalPos, portalState.setValue(COLOR, color), 3);
					changed = true;
				}
			}
		}
		return changed;
	}
}
