package net.createteleporters.block.entity;

import javax.annotation.Nullable;
import net.createteleporters.configuration.CTPConfigConfiguration;
import net.createteleporters.init.CreateteleportersModBlockEntities;
import net.createteleporters.init.CreateteleportersModFluids;
import net.createteleporters.init.CreateteleportersModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

public final class FluidTeleporterBlockEntity extends BlockEntity {
    private static final int BATCH = 250;
    private static final int CARGO_PER_FUEL = 10;
    private static final String TEXT = "block.createteleporters.fluid_teleporter.";

    private final FluidTank cargo = new Tank();
    private final FluidTank fuel = new Tank().setValidator(stack -> stack.is(CreateteleportersModFluids.QUANTUM_FLUID.get())
        || stack.is(CreateteleportersModFluids.FLOWING_QUANTUM_FLUID.get()));
    private ItemStack link = ItemStack.EMPTY;
    @Nullable private Target target;
    private int prepaid;

    public FluidTeleporterBlockEntity(BlockPos pos, BlockState state) {
        super(CreateteleportersModBlockEntities.FLUID_TELEPORTER.get(), pos, state);
    }

    private final class Tank extends FluidTank {
        private Tank() { super(8000); }
        @Override protected void onContentsChanged() { setChanged(); }
    }

    public IFluidHandler getFluidHandler(@Nullable Direction side) {
        return side == Direction.UP ? fuel : cargo;
    }

    public boolean install(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        Target next = Target.read(held);
        if (next == null) return false;
        if (player.isCreative()) {
            if (!link.isEmpty()) player.getInventory().placeItemBackInInventory(link);
            link = held.copyWithCount(1);
        } else {
            player.setItemInHand(hand, link);
            link = held;
        }
        target = next;
        setChanged();
        return true;
    }

    public ItemStack removeLink() {
        ItemStack previous = link;
        link = ItemStack.EMPTY;
        target = null;
        setChanged();
        return previous;
    }

    public Component status(ServerLevel source) {
        var contents = cargo.isEmpty() ? Component.translatable(TEXT + "empty")
            : Component.translatable(TEXT + "amount", cargo.getFluid().getHoverName(), cargo.getFluidAmount());
        return Component.translatable(TEXT + "summary", contents, fuel.getFluidAmount(),
            Component.translatable(TEXT + transfer(source, FluidAction.SIMULATE)));
    }

    public void transfer(ServerLevel source) {
        transfer(source, FluidAction.EXECUTE);
    }

    private String transfer(ServerLevel source, FluidAction action) {
        if (target == null) return "invalid";
        BlockPos pos = target.pos;
        if (!target.advanced && ((target.dimension != null && target.dimension != source.dimension())
                || worldPosition.distManhattan(pos) > CTPConfigConfiguration.ITEM_TP_RANGE.get())) return "range";
        if ((target.dimension == null || target.dimension == source.dimension()) && pos.equals(worldPosition)) return "self";
        if (cargo.isEmpty()) return "no_cargo";
        int budget = fuel.getFluidAmount() * CARGO_PER_FUEL + prepaid;
        if (budget <= 0) return "no_fuel";
        if (!source.hasNeighborSignal(worldPosition)) return "power";

        ServerLevel destination = target.dimension == null ? source : source.getServer().getLevel(target.dimension);
        if (destination == null || !destination.isInWorldBounds(pos) || !destination.getWorldBorder().isWithinBounds(pos)
                || destination.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return "unavailable";
        var receiver = destination.getCapability(Capabilities.FluidHandler.BLOCK, pos, target.face);
        if (receiver == null) return "no_tank";

        // Offer a copy. The destination's actual acceptance determines both deductions.
        var offer = cargo.drain(Math.min(BATCH, budget), FluidAction.SIMULATE);
        int sent = receiver.fill(offer, action);
        if (sent <= 0) return "blocked";
        if (action.execute()) {
            // One mB buys ten mB of transfer, even across partial fills and world saves.
            int cost = (sent - prepaid + CARGO_PER_FUEL - 1) / CARGO_PER_FUEL;
            prepaid += cost * CARGO_PER_FUEL - sent;
            cargo.drain(sent, FluidAction.EXECUTE);
            fuel.drain(cost, FluidAction.EXECUTE);
            particles(source, worldPosition);
            particles(destination, pos);
        }
        return "ready";
    }

    private static void particles(ServerLevel level, BlockPos pos) {
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + .5, pos.getY() + 1.05, pos.getZ() + .5, 2, .22, .1, .22, .01);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Fuel", fuel.writeToNBT(registries, new CompoundTag()));
        tag.put("Cargo", cargo.writeToNBT(registries, new CompoundTag()));
        tag.putInt("Prepaid", prepaid);
        if (!link.isEmpty()) tag.put("Link", link.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        fuel.readFromNBT(registries, tag.getCompound("Fuel"));
        cargo.readFromNBT(registries, tag.getCompound("Cargo"));
        prepaid = Mth.clamp(tag.getInt("Prepaid"), 0, CARGO_PER_FUEL - 1);
        link = ItemStack.parseOptional(registries, tag.getCompound("Link"));
        target = Target.read(link);
    }

    private record Target(BlockPos pos, Direction face, @Nullable ResourceKey<Level> dimension, boolean advanced) {
        @Nullable
        static Target read(ItemStack stack) {
            boolean advanced = stack.is(CreateteleportersModItems.ADV_TPLINK.get());
            if (!advanced && !stack.is(CreateteleportersModItems.TP_LINK.get())) return null;
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (!tag.contains("xpo", Tag.TAG_ANY_NUMERIC) || !tag.contains("ypo", Tag.TAG_ANY_NUMERIC)
                    || !tag.contains("zpo", Tag.TAG_ANY_NUMERIC)) return null;
            double x = tag.getDouble("xpo"), y = tag.getDouble("ypo"), z = tag.getDouble("zpo");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return null;
            BlockPos pos = BlockPos.containing(x, y, z);
            if (!Level.isInSpawnableBounds(pos)) return null;

            // Older links have no clicked face. Regular links used only local coordinates.
            Direction face = tag.contains("targetFace") ? Direction.byName(tag.getString("targetFace")) : Direction.UP;
            if (face == null) return null;
            if (!advanced && !tag.contains("savedDimension") && !tag.contains("dimension"))
                return new Target(pos, face, null, false);
            String id = tag.getString(!advanced && tag.contains("savedDimension") ? "savedDimension" : "dimension");
            ResourceLocation dim = ResourceLocation.tryParse(id);
            if (id.isBlank() || dim == null) return null;
            return new Target(pos, face, ResourceKey.create(Registries.DIMENSION, dim), advanced);
        }
    }
}
