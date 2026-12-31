package net.createteleporters.integration;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.util.CustomPortalTeleportMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/** Optional Immersive Portals Revamped API access; no Immersive Portals or Sable classes enter our signatures. */
public final class AeronauticsPortalIntegration {
    private static final String SHIP_PORTALS_API = "iprevamped.api.IPShipPortalsAPI";
    private static final String REVAMPED_API = "iprevamped.api.IPRevampedAPI";
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Set<Entity> mountedPortals = new HashSet<>();
    private AeronauticsPortalIntegration() {}

    public static boolean isRevampedLoaded() {
        return ModList.get().isLoaded("immersive_portals_revamped");
    }

    public record FramePose(Object ship, Vec3 localCenter, Vec3 center, Vec3 localWidthAxis, Vec3 widthAxis, Vec3 upAxis) {
        public UUID carrier() throws ReflectiveOperationException {
            return ship == null ? null : (UUID) ship.getClass().getMethod("getUniqueId").invoke(ship);
        }
    }

    public static Object containing(Level level, BlockPos pos) throws ReflectiveOperationException {
        if (!ModList.get().isLoaded("sable")) return null;
        Object helper = Class.forName("dev.ryanhcode.sable.Sable").getField("HELPER").get(null);
        return Class.forName("dev.ryanhcode.sable.companion.SableCompanion")
            .getMethod("getContaining", Level.class, net.minecraft.core.Position.class).invoke(helper, level, Vec3.atCenterOf(pos));
    }

    public static boolean isStoragePosition(Level level, BlockPos pos) {
        if (!ModList.get().isLoaded("sable")) return false;
        try {
            Object helper = Class.forName("dev.ryanhcode.sable.Sable").getField("HELPER").get(null);
            // Reflect on the common interface: the concrete helper also has client-only signatures.
            return (boolean) Class.forName("dev.ryanhcode.sable.companion.SableCompanion")
                .getMethod("isInPlotGrid", Level.class, net.minecraft.core.Vec3i.class).invoke(helper, level, pos);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("Could not determine Sable storage bounds", failure);
        }
    }

    public static boolean waitingForCarrier(LevelAccessor world, BlockPos base) {
        if (!isRevampedLoaded() || !(world instanceof ServerLevel level)) return false;
        var controller = level.getBlockEntity(base);
        if (controller == null) return false;
        if (CustomPortalTeleportMode.COORDINATE.equals(CustomPortalTeleportMode.getOrMigrate(controller))) return false;
        CompoundTag tag = controller.getPersistentData();
        if (!tag.getBoolean("isLinked")) return false;
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("linkedDim"));
        ServerLevel target = dimension == null ? null : level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (target == null) return false;
        BlockPos pos = BlockPos.containing(tag.getDouble("linkedX"), tag.getDouble("linkedY"), tag.getDouble("linkedZ"));
        try {
            return isStoragePosition(target, pos) && containing(target, pos) == null;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return true;
        }
    }

    public static FramePose pose(ServerLevel level, BlockPos base, Vec3 center, Vec3 widthAxis)
            throws ReflectiveOperationException {
        Object ship = containing(level, base);
        Vec3 up = new Vec3(0, 1, 0);
        if (ship == null) return new FramePose(null, center, center, widthAxis, widthAxis, up);
        if (!isRevampedLoaded() || !(boolean) Class.forName(REVAMPED_API).getMethod("areShipPortalsOn", MinecraftServer.class)
                .invoke(null, level.getServer()))
            throw new IllegalStateException("Ship-mounted immersive portals are unavailable or disabled");
        Object pose = ship.getClass().getMethod("logicalPose").invoke(ship);
        Class<?> poseType = Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc");
        Vec3 world = (Vec3) poseType.getMethod("transformPosition", Vec3.class).invoke(pose, center);
        Quaterniondc orientation = (Quaterniondc) poseType.getMethod("orientation").invoke(pose);
        return new FramePose(ship, center, world, widthAxis, rotate(orientation, widthAxis), rotate(orientation, up));
    }

    private static Vec3 rotate(Quaterniondc rotation, Vec3 vector) {
        Vector3d result = rotation.transform(new Vector3d(vector.x, vector.y, vector.z));
        return new Vec3(result.x, result.y, result.z);
    }

    static Object orientation(Vec3 width, Vec3 up) throws ReflectiveOperationException {
        return Class.forName("qouteall.imm_ptl.core.portal.PortalManipulation")
            .getMethod("getPortalOrientationQuaternion", Vec3.class, Vec3.class).invoke(null, width, up);
    }

    static void mount(Entity root, FramePose source, FramePose target, Vec3 sourceWidth, Vec3 targetWidth)
            throws ReflectiveOperationException {
        if (source.ship == null && target.ship == null) return;
        // Each end on a ship is mounted by its pose in the ship's plot; the portals themselves stay in world space.
        mountEnd(root, "NEAR", source, sourceWidth);
        mountEnd(root, "FAR", target, targetWidth);
        var data = PortalLinkRelocations.get(root.getServer());
        boolean changed = source.ship != null && data.portalCarriers.add(source.carrier());
        if (target.ship != null) changed |= data.portalCarriers.add(target.carrier());
        if (changed) data.setDirty();
    }

    private static void mountEnd(Entity root, String end, FramePose frame, Vec3 localWidth) throws ReflectiveOperationException {
        if (frame.ship == null) return;
        Object refused = shipPortals("mount", root, end(end), frame.ship, frame.localCenter, orientation(localWidth, UP));
        if (refused != null) throw new IllegalStateException("Could not mount the portal on its ship: " + refused);
    }

    static boolean mountedSideMatches(Entity root, FramePose frame, boolean source) throws ReflectiveOperationException {
        Object mount = shipPortals("mountOf", root, end(source ? "NEAR" : "FAR"));
        if (mount == null || frame.ship == null) return mount == null && frame.ship == null;
        Class<?> quaternion = Class.forName("qouteall.q_misc_util.my_util.DQuaternion");
        return frame.carrier().equals(mount.getClass().getMethod("carrier").invoke(mount))
            && frame.localCenter.equals(mount.getClass().getMethod("plotPos").invoke(mount))
            && (boolean) quaternion.getMethod("isClose", quaternion, quaternion).invoke(null,
                mount.getClass().getMethod("plotOrientation").invoke(mount), orientation(frame.localWidthAxis, UP));
    }

    private static Object shipPortals(String name, Object... args) throws ReflectiveOperationException {
        for (Method method : Class.forName(SHIP_PORTALS_API).getMethods())
            if (method.getName().equals(name) && method.getParameterCount() == args.length) return method.invoke(null, args);
        throw new NoSuchMethodException(SHIP_PORTALS_API + "." + name);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object end(String name) throws ClassNotFoundException {
        return Enum.valueOf((Class) Class.forName(SHIP_PORTALS_API + "$End"), name);
    }

    public static void carrierRemoved(Object ship, Object reason) {
        if (!"REMOVED".equals(reason.toString()) || !isRevampedLoaded()) return;
        try {
            if (ship.getClass().getMethod("getLevel").invoke(ship) instanceof ServerLevel level) {
                var data = PortalLinkRelocations.get(level.getServer());
                UUID id = (UUID) ship.getClass().getMethod("getUniqueId").invoke(ship);
                if (!data.portalCarriers.remove(id)) return;
                data.removedCarriers.add(id);
                data.setDirty();
                tick(level.getServer());
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            CreateteleportersMod.LOGGER.error("Could not clean up portals on a removed Sable carrier", failure);
        }
    }

    public static void tick(MinecraftServer server) {
        if (!isRevampedLoaded()) return;
        PortalLinkRelocations relocations = PortalLinkRelocations.get(server);
        relocations.applyLoaded(server);
        Map<String, List<Entity>> clusters = new HashMap<>();
        mountedPortals.removeIf(Entity::isRemoved);
        for (Entity entity : mountedPortals) {
            if (entity.getServer() == server) {
                try {
                    Object owner = entity.getClass().getField("portalTag").get(entity);
                    if (owner instanceof String id && id.startsWith("createteleporters:"))
                        clusters.computeIfAbsent(id, key -> new ArrayList<>()).add(entity);
                } catch (ReflectiveOperationException failure) {
                    CreateteleportersMod.LOGGER.error("Could not inspect mounted portal ownership", failure);
                }
            }
        }
        for (List<Entity> cluster : clusters.values()) {
            CompoundTag tag = cluster.getFirst().getPersistentData();
            try {
                int source = endpointState(server, tag, "Source", relocations);
                int target = ImmersivePortalsIntegration.isCoordinatePortal(tag) ? 1 : endpointState(server, tag, "Target", relocations);
                if (source < 0 || target < 0) {
                    cluster.forEach(Entity::discard);
                    continue;
                }
                boolean ready = source > 0 && target > 0;
                for (Entity portal : cluster) {
                    if ((boolean) portal.getClass().getMethod("getTeleportable").invoke(portal) != ready) {
                        portal.getClass().getMethod("setTeleportable", boolean.class).invoke(portal, ready);
                        portal.getClass().getMethod("setIsVisible", boolean.class).invoke(portal, ready);
                        portal.getClass().getMethod("reloadAndSyncToClient").invoke(portal);
                    }
                }
            } catch (ReflectiveOperationException | LinkageError failure) {
                cluster.forEach(Entity::discard);
                CreateteleportersMod.LOGGER.error("Could not maintain mounted portal cluster", failure);
            }
        }
    }

    public static void track(Entity entity) {
        if (!entity.level().isClientSide() && entity.getPersistentData().getBoolean("ctpMountedCluster")) mountedPortals.add(entity);
    }

    public static void stop() {
        mountedPortals.clear();
        PortalLinkRelocations.clearTransientState();
    }

    // -1: destroyed, 0: unloaded, 1: ready. An unloaded carrier must never be mistaken for a destroyed frame.
    private static int endpointState(MinecraftServer server, CompoundTag tag, String side, PortalLinkRelocations relocations)
            throws ReflectiveOperationException {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("ctp" + side + "Dim"));
        ServerLevel level = dimension == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (level == null) return 0;
        BlockPos base = BlockPos.of(tag.getLong("ctp" + side + "Base"));
        String carrierKey = "ctp" + side + "Carrier";
        if (tag.hasUUID(carrierKey)) {
            UUID carrier = tag.getUUID(carrierKey);
            if (relocations.removedCarriers.contains(carrier)) return -1;
            Object ship = containing(level, base);
            if (ship == null) return 0;
            if (!carrier.equals(ship.getClass().getMethod("getUniqueId").invoke(ship))) return -1;
        } else if (!level.areEntitiesLoaded(new net.minecraft.world.level.ChunkPos(base).toLong())) return 0;
        return level.getBlockState(base).is(CreateteleportersModBlocks.CUSTOM_PORTAL_BASE.get()) ? 1 : -1;
    }
}
