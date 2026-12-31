package net.createteleporters.block.entity;

import net.createmod.catnip.animation.AnimationTickHolder;
import net.createteleporters.block.CustomPortalBaseBlock;
import net.createteleporters.block.QuantumDialerBlock;
import net.createteleporters.init.CreateteleportersModBlockEntities;
import net.createteleporters.init.CreateteleportersModItems;
import net.createteleporters.util.CustomPortalSetup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.StringUtil;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

public final class QuantumDialerBlockEntity extends BlockEntity {
    public static final int SLOTS = 15;
    public static final int MAX_NAME_LENGTH = 50;
    private final SimpleContainer links = new SimpleContainer(SLOTS);
    // Slot numbers match signal strengths. Zero means there is no manual selection.
    private int manual;
    private int selected;
    private float previousAngle;
    private int turnStarted = -10;

    public QuantumDialerBlockEntity(BlockPos pos, BlockState state) {
        super(CreateteleportersModBlockEntities.QUANTUM_DIALER.get(), pos, state);
        links.addListener(container -> {
            // Editing other slots must keep the route stable, even under redstone control.
            if (link(manual).isEmpty()) manual = nextSlot(manual, false);
            setChanged();
            if (level != null && !level.isClientSide) updateSelection();
        });
    }

    @Nullable
    public static QuantumDialerBlockEntity attached(CustomPortalBaseBlockEntity base) {
        Level level = base.getLevel();
        if (level == null) return null;
        var front = base.getBlockState().getValue(CustomPortalBaseBlock.FACING);
        var dialer = onSide(level, base.getBlockPos(), front);
        return dialer != null ? dialer : onSide(level, base.getBlockPos(), front.getOpposite());
    }

    @Nullable
    private static QuantumDialerBlockEntity onSide(Level level, BlockPos base, Direction side) {
        BlockPos pos = base.relative(side);
        if (!level.isClientSide && !CustomPortalSetup.loaded(level, pos)) return null;
        return level.getBlockEntity(pos) instanceof QuantumDialerBlockEntity dialer
            && dialer.getBlockState().getValue(QuantumDialerBlock.FACING) == side ? dialer : null;
    }

    public static boolean isSavedLink(ItemStack stack) {
        if (!stack.is(CreateteleportersModItems.ADV_TPLINK.get())) return false;
        CompoundTag data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String dim = data.getString("dimension").trim();
        if (dim.isEmpty() || ResourceLocation.tryParse(dim) == null || !Float.isFinite(data.getFloat("yawpo"))) return false;
        for (String key : new String[] {"xpo", "ypo", "zpo"})
            if (!data.contains(key, Tag.TAG_ANY_NUMERIC) || !Double.isFinite(data.getDouble(key))) return false;
        return Level.isInSpawnableBounds(BlockPos.containing(data.getDouble("xpo"), data.getDouble("ypo"), data.getDouble("zpo")));
    }

    public int selectedSlot() {
        return selected;
    }

    public ItemStack selectedLink() {
        return link(selected);
    }

    public ItemStack link(int slot) {
        return links.getItem(slot - 1);
    }

    public Container linkInventory() {
        return links;
    }

    public boolean rename(int slot, String name) {
        ItemStack stack = link(slot);
        if (stack.isEmpty() || name.length() > MAX_NAME_LENGTH || !StringUtil.filterText(name).equals(name)) return false;
        String label = name.strip();
        if (label.isEmpty()) stack.remove(DataComponents.CUSTOM_NAME);
        else stack.set(DataComponents.CUSTOM_NAME, Component.literal(label));
        setChanged();
        return true;
    }

    public boolean dial(int slot) {
        if (link(slot).isEmpty() || power() != 0) return false;
        manual = slot;
        updateSelection();
        return true;
    }

    public Component destination() {
        ItemStack link = selectedLink();
        if (link.isEmpty()) return Component.translatable("createteleporters.display_source.no_destination");
        if (link.has(DataComponents.CUSTOM_NAME)) return link.getHoverName();
        CompoundTag data = link.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return Component.literal(data.getString("dimension") + " " + target(data).toShortString());
    }

    public static BlockPos target(CompoundTag data) {
        return BlockPos.containing(data.getDouble("xpo"), data.getDouble("ypo"), data.getDouble("zpo"));
    }

    private int nextSlot(int start, boolean empty) {
        for (int step = 0; step < SLOTS; step++) {
            int index = (start + step) % SLOTS;
            if (links.getItem(index).isEmpty() == empty) return index + 1;
        }
        return 0;
    }

    public int power() {
        return level.getBestNeighborSignal(worldPosition);
    }

    public boolean insert(ItemStack stack, boolean creative) {
        if (!isSavedLink(stack)) return false;
        int power = power();
        int slot = power == 0 ? nextSlot(0, true) : power;
        if (slot == 0 || !link(slot).isEmpty()) return false;
        if (power == 0 || manual == 0) manual = slot;
        links.setItem(slot - 1, creative ? stack.copyWithCount(1) : stack.split(1));
        return true;
    }

    public void cycle() {
        dial(nextSlot(manual, false));
    }

    public ItemStack removeSelected() {
        return links.removeItem(selected - 1, 1);
    }

    public void dropLinks() {
        Containers.dropContents(level, worldPosition, links.getItems());
    }

    public void updateSelection() {
        int power = power();
        int slot = power == 0 ? manual : power;
        if (selected == slot) return;
        selected = slot;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.35f, 0.8f + slot * 0.035f);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!level.isClientSide) level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, links.getItems(), registries);
        tag.putInt("Manual", manual);
        tag.putInt("Selected", selected);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        links.getItems().clear();
        ContainerHelper.loadAllItems(tag, links.getItems(), registries);
        manual = Mth.clamp(tag.getInt("Manual"), 0, SLOTS);
        int slot = Mth.clamp(tag.getInt("Selected"), 0, SLOTS);
        if (slot != selected && level != null && level.isClientSide) {
            previousAngle = needleAngle(0);
            turnStarted = AnimationTickHolder.getTicks(level);
        }
        selected = slot;
    }

    public float needleAngle(float partialTick) {
        // Ponder uses its own animation clock while the integrated server is paused.
        int age = AnimationTickHolder.getTicks(level) - turnStarted;
        if (age < 0 || age >= 5) return selected * 22.5f;
        float t = (age + partialTick) / 5f;
        return Mth.rotLerp(t * t * (3 - 2 * t), previousAngle, selected * 22.5f);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Selected", selected);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
