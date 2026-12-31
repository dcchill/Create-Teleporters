package net.createteleporters.util;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.integration.AeronauticsPortalIntegration;
import net.createteleporters.integration.SableAeronauticsIntegration;
import net.createteleporters.network.CustomPortalEffectPayload;
import net.createteleporters.procedures.CustomPortalBaseOnTickUpdateProcedure;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.network.PacketDistributor;

/** Arrival is independent of route selection. Never follow the receiving controller's link. */
public final class CustomPortalArrival {
    private static final String ARRIVAL_CONTACT = "PortalArrivalContact";

    private CustomPortalArrival() {}

    public enum Route { COORDINATES, LINK }

    public static Vec3 savedLinkFeet(double x, double y, double z, boolean dialed) {
        return dialed ? Vec3.atBottomCenterOf(BlockPos.containing(x, y, z).above())
            : new Vec3(x + .5, y + 1, z + .5);
    }

    public static boolean excluded(Entity entity) {
        // teleportTo can unmount players or recreate just one member in another dimension.
        return entity instanceof CarriageContraptionEntity || !entity.canUsePortal(false)
            || !entity.isAlive() || entity.isPassenger() || entity.isVehicle();
    }

    public static boolean onCooldown(Entity entity) {
        var tag = entity.getPersistentData();
        if (!tag.contains(ARRIVAL_CONTACT)) return false;
        // Each active portal scans once per tick. A full tick clear allows a new entry.
        long now = entity.level().getGameTime();
        if (now - tag.getLong(ARRIVAL_CONTACT) > 1) {
            tag.remove(ARRIVAL_CONTACT);
            return false;
        }
        tag.putLong(ARRIVAL_CONTACT, now);
        return true;
    }

    public static boolean fits(Entity entity, ServerLevel target, Vec3 feet) {
        return fits(entity, target, entity.getBoundingBox().move(feet.subtract(entity.position())));
    }

    private static boolean fits(Entity entity, ServerLevel target, AABB bounds) {
        if (bounds.minY < target.getMinBuildHeight() || bounds.maxY > target.getMaxBuildHeight()
                || !target.getWorldBorder().isWithinBounds(bounds)) return false;
        // BlockCollisions also consults the adjacent block on either side of the body.
        for (int cx = Mth.floor(bounds.minX - 1) >> 4; cx <= Mth.floor(bounds.maxX + 1) >> 4; cx++)
            for (int cz = Mth.floor(bounds.minZ - 1) >> 4; cz <= Mth.floor(bounds.maxZ + 1) >> 4; cz++)
                if (target.getChunkSource().getChunkNow(cx, cz) == null) return false;
        return target.noCollision(entity, bounds);
    }

    public static boolean transfer(Entity entity, CustomPortalBaseBlockEntity payer, ServerLevel target,
                                   Vec3 feet, float yaw, int color, Route route) {
        if (!(entity.level() instanceof ServerLevel source) || !(payer.getLevel() instanceof ServerLevel billing)
                || payer.isRemoved() || payer.getFluidTank().getFluidAmount() < 4 || excluded(entity)) return false;
        BlockPos receiving = BlockPos.containing(feet).below();
        if (route != Route.COORDINATES) {
            if (!CustomPortalSetup.loaded(target, receiving)
                    || !(target.getBlockEntity(receiving) instanceof CustomPortalBaseBlockEntity base)
                    || !base.getPersistentData().getBoolean("portalActive")) return false;
            if (!AeronauticsPortalIntegration.isStoragePosition(target, receiving) && !fits(entity, target, feet)) return false;
        }
        if (source != target) {
            if (!source.getServer().isLevelEnabled(target) || !entity.canChangeDimensions(source, target)
                    || target.getEntity(entity.getUUID()) != null) return false;
            // ServerPlayer.teleportTo already invokes this hook. Entity.teleportTo copies the
            // entity into the new dimension directly and would otherwise skip travel vetoes.
            if (!(entity instanceof ServerPlayer) && !CommonHooks.onTravelToDimension(entity, target.dimension())) return false;
        }

        var team = entity instanceof ServerPlayer player ? player.getTeam() : null;
        BlockPos departure = payer.getBlockPos().above();
        Entity arrived;
        if (source != target && !(entity instanceof ServerPlayer)
                && !AeronauticsPortalIntegration.isStoragePosition(target, receiving)) {
            // Vanilla teleportTo retires the original before NeoForge can veto the replacement.
            // Stage the same copy first so a rejected spawn leaves the original intact.
            arrived = entity.getType().create(target);
            if (arrived == null) return false;
            arrived.restoreFrom(entity);
            arrived.moveTo(feet.x, feet.y, feet.z, yaw, 0);
            if (!target.addFreshEntity(arrived) || arrived.isRemoved()) return false;
            // Both the travel and join hooks can mutate a controller or block the exit.
            if (entity.isRemoved() || payer.isRemoved()
                    || route != Route.COORDINATES && (!(target.getBlockEntity(receiving) instanceof CustomPortalBaseBlockEntity base)
                        || !base.getPersistentData().getBoolean("portalActive") || !fits(arrived, target, feet))
                    || payer.getFluidTank().getFluidAmount() < 4
                    || !CustomPortalBaseOnTickUpdateProcedure.drainTelejuice(billing, payer.getBlockPos(), 4)) {
                arrived.discard();
                return false;
            }
            if (SableAeronauticsIntegration.isSableAvailable()) SableAeronauticsIntegration.detachEntity(entity);
            entity.setRemoved(Entity.RemovalReason.CHANGED_DIMENSION);
        } else {
            // Player travel runs NeoForge's veto hook inside teleportTo. Reserve fuel before
            // calling it and return the same fluid to this controller on a refused transfer.
            var refund = payer.getFluidTank().getFluid().copyWithAmount(4);
            if (!CustomPortalBaseOnTickUpdateProcedure.drainTelejuice(billing, payer.getBlockPos(), 4)) return false;
            SableAeronauticsIntegration.teleportEntity(entity, target, feet.x, feet.y, feet.z, yaw);
            arrived = entity.level() == target ? entity : target.getEntity(entity.getUUID());
            if (arrived == null || arrived.isRemoved()) {
                if (!payer.isRemoved()) payer.getFluidTank().fill(refund, IFluidHandler.FluidAction.EXECUTE);
                return false;
            }
        }

        arrived.setYRot(yaw);
        arrived.setXRot(0);
        arrived.setYBodyRot(yaw);
        arrived.setYHeadRot(yaw);
        arrived.yRotO = yaw;
        arrived.xRotO = 0;
        if (arrived instanceof LivingEntity living) {
            living.yBodyRotO = yaw;
            living.yHeadRotO = yaw;
        }
        var data = arrived.getPersistentData();
        data.putLong(ARRIVAL_CONTACT, target.getGameTime());
        data.remove("PortalTeleportCooldown");
        data.remove("TeleportCharge");
        data.remove("TeleportChargeDuration");
        if (arrived instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new CustomPortalEffectPayload(CustomPortalEffectPayload.ARRIVAL, color, 15));
            if (team != null && player.getTeam() != team)
                player.getScoreboard().addPlayerToTeam(player.getScoreboardName(), team);
        }
        source.playSound(null, departure, SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 0.2f, 1.5f);
        target.playSound(null, receiving, SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 0.2f, 1.5f);
        return true;
    }
}
