package net.createteleporters.integration;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.createteleporters.block.CustomPortalBaseBlock;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.saveddata.SavedData;

/** Durable reciprocal-link repairs for controllers whose counterpart is unloaded during assembly. */
public final class PortalLinkRelocations extends SavedData {
    private final List<CompoundTag> pending = new ArrayList<>();
    final Set<UUID> removedCarriers = new HashSet<>();
    final Set<UUID> portalCarriers = new HashSet<>();
    private static final Map<Object, List<Move>> moving = new IdentityHashMap<>();
    private record Move(BlockPos from, BlockPos to, ServerLevel destination, CompoundTag link) {}

    public static PortalLinkRelocations get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(PortalLinkRelocations::new,
            (tag, registries) -> load(tag)), "createteleporters_portal_relocations");
    }

    static PortalLinkRelocations load(CompoundTag tag) {
        PortalLinkRelocations data = new PortalLinkRelocations();
        for (Tag entry : tag.getList("pending", Tag.TAG_COMPOUND)) data.pending.add(((CompoundTag) entry).copy());
        for (Tag entry : tag.getList("removedCarriers", Tag.TAG_COMPOUND)) data.removedCarriers.add(((CompoundTag) entry).getUUID("id"));
        for (Tag entry : tag.getList("portalCarriers", Tag.TAG_COMPOUND)) data.portalCarriers.add(((CompoundTag) entry).getUUID("id"));
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        for (CompoundTag entry : pending) entries.add(entry.copy());
        tag.put("pending", entries);
        ListTag removed = new ListTag();
        for (UUID id : removedCarriers) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", id);
            removed.add(entry);
        }
        tag.put("removedCarriers", removed);
        ListTag carriers = new ListTag();
        for (UUID id : portalCarriers) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", id);
            carriers.add(entry);
        }
        tag.put("portalCarriers", carriers);
        return tag;
    }

    public static void beforeMove(ServerLevel level, Object transform, Iterable<BlockPos> positions) {
        if (!AeronauticsPortalIntegration.isRevampedLoaded()) return;
        try {
            List<Move> moves = new ArrayList<>();
            ServerLevel destination = (ServerLevel) transform.getClass().getMethod("getLevel").invoke(transform);
            for (BlockPos pos : positions) {
                BlockEntity controller = level.getBlockEntity(pos);
                if (controller == null || !(controller.getBlockState().getBlock() instanceof CustomPortalBaseBlock)) continue;
                BlockPos to = (BlockPos) transform.getClass().getMethod("apply", BlockPos.class).invoke(transform, pos);
                CompoundTag link = controller.getPersistentData().copy();
                String id = link.getString("immersivePortalClusterId");
                if (!id.isEmpty()) for (var portal : ImmersivePortalsIntegration.ownedPortals(level, id)) portal.discard();
                controller.getPersistentData().remove("immersivePortalClusterId");
                controller.getPersistentData().putBoolean("immersivePortalCreated", false);
                moves.add(new Move(pos.immutable(), to, destination, link));
            }
            if (!moves.isEmpty()) moving.put(transform, moves);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // Moving an unhandled portal entity would corrupt its world-space geometry.
            throw new IllegalStateException("Cannot safely move Create Teleporters portal frames", failure);
        }
    }

    public static void afterMove(ServerLevel level, Object transform) {
        List<Move> moves = moving.remove(transform);
        if (moves == null) return;
        PortalLinkRelocations data = get(level.getServer());
        for (Move move : moves) {
            BlockEntity controller = move.destination.getBlockEntity(move.to);
            if (controller == null) continue;
            CompoundTag tag = controller.getPersistentData();
            tag.remove("immersivePortalClusterId");
            tag.putBoolean("immersivePortalCreated", false);
            tag.putBoolean("portalVisualActive", false);
            tag.putString("rotation", controller.getBlockState().getValue(CustomPortalBaseBlock.FACING).getName());
            controller.setChanged();
            move.destination.scheduleTick(move.to, controller.getBlockState().getBlock(), 1);
            Direction horizontal = controller.getBlockState().getValue(CustomPortalBaseBlock.FACING).getAxis() == Direction.Axis.X
                ? Direction.SOUTH : Direction.EAST;
            for (int offset : new int[] {-1, 1}) {
                BlockEntity dummy = move.destination.getBlockEntity(move.to.relative(horizontal, offset));
                if (dummy != null && dummy.getBlockState().is(CreateteleportersModBlocks.CUSTOM_PORTAL_BASE_DUMMY_BLOCK.get())) {
                    dummy.getPersistentData().putDouble("main_x", move.to.getX());
                    dummy.getPersistentData().putDouble("main_y", move.to.getY());
                    dummy.getPersistentData().putDouble("main_z", move.to.getZ());
                    dummy.setChanged();
                    move.destination.sendBlockUpdated(dummy.getBlockPos(), dummy.getBlockState(), dummy.getBlockState(), 3);
                }
            }
            if (!move.link.getBoolean("isLinked")) continue;
            String targetDim = move.link.getString("linkedDim");
            BlockPos target = BlockPos.containing(move.link.getDouble("linkedX"), move.link.getDouble("linkedY"), move.link.getDouble("linkedZ"));
            for (Move other : moves) {
                if (targetDim.equals(level.dimension().location().toString()) && other.from.equals(target)) {
                    target = other.to;
                    targetDim = other.destination.dimension().location().toString();
                    break;
                }
            }
            CompoundTag repair = new CompoundTag();
            repair.putString("controllerDim", targetDim);
            repair.putLong("controllerPos", target.asLong());
            repair.putString("oldDim", level.dimension().location().toString());
            repair.putLong("oldPos", move.from.asLong());
            repair.putString("newDim", move.destination.dimension().location().toString());
            repair.putLong("newPos", move.to.asLong());
            repair.putDouble("yaw", controller.getBlockState().getValue(CustomPortalBaseBlock.FACING).toYRot());
            // A previously deferred repair may itself be addressed to a controller that is now moving.
            for (CompoundTag previous : data.pending) {
                if (previous.getString("controllerDim").equals(level.dimension().location().toString())
                        && previous.getLong("controllerPos") == move.from.asLong()) {
                    previous.putString("controllerDim", move.destination.dimension().location().toString());
                    previous.putLong("controllerPos", move.to.asLong());
                }
            }
            data.pending.add(repair);
        }
        data.setDirty();
        data.applyLoaded(level.getServer());
    }

    public void applyLoaded(MinecraftServer server) {
        boolean changed = pending.removeIf(repair -> {
            ResourceLocation dimension = ResourceLocation.tryParse(repair.getString("controllerDim"));
            ServerLevel level = dimension == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
            BlockPos pos = BlockPos.of(repair.getLong("controllerPos"));
            if (level == null || !level.hasChunkAt(pos)) return false;
            try {
                if (AeronauticsPortalIntegration.isStoragePosition(level, pos) && AeronauticsPortalIntegration.containing(level, pos) == null)
                    return false;
            } catch (ReflectiveOperationException | LinkageError failure) {
                throw new IllegalStateException("Cannot resolve pending portal link repair", failure);
            }
            BlockEntity controller = level.getBlockEntity(pos);
            if (controller != null && controller.getBlockState().getBlock() instanceof CustomPortalBaseBlock) {
                CompoundTag link = controller.getPersistentData();
                if (link.getBoolean("isLinked") && link.getString("linkedDim").equals(repair.getString("oldDim"))
                        && BlockPos.containing(link.getDouble("linkedX"), link.getDouble("linkedY"), link.getDouble("linkedZ"))
                            .asLong() == repair.getLong("oldPos")) {
                    BlockPos target = BlockPos.of(repair.getLong("newPos"));
                    link.putString("linkedDim", repair.getString("newDim"));
                    link.putDouble("linkedX", target.getX()); link.putDouble("linkedY", target.getY()); link.putDouble("linkedZ", target.getZ());
                    link.putDouble("linkedYaw", repair.getDouble("yaw"));
                    link.putBoolean("immersivePortalCreated", false);
                    link.remove("immersivePortalClusterId");
                    controller.setChanged();
                    level.sendBlockUpdated(pos, controller.getBlockState(), controller.getBlockState(), 3);
                }
            }
            return true;
        });
        if (changed) setDirty();
    }

    public static void clearTransientState() { moving.clear(); }
}
