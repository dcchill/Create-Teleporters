package net.createteleporters.integration;

import java.util.List;
import java.util.UUID;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.init.CreateteleportersModBlocks;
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

/** Optional IP Aeronautics API access; no fork or Sable classes enter our signatures. */
public final class AeronauticsPortalIntegration {
    private static final String SHIP_PORTALS = "qouteall.imm_ptl.core.compat.ship_portals.IPShipPortals";
    private static final String DRIVER = "qouteall.imm_ptl.core.compat.ship_portals.IPShipPortalDriver";
    private static final Set<Entity> mountedPortals = new HashSet<>();
    private AeronauticsPortalIntegration() {}

    public static boolean isForkLoaded() {
        return ModList.get().isLoaded("ip_aeronautics");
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
        if (!isForkLoaded() || !(world instanceof ServerLevel level)) return false;
        var controller = level.getBlockEntity(base);
        if (controller == null) return false;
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
        if (!isForkLoaded() || !(boolean) Class.forName(SHIP_PORTALS).getMethod("isEnabled").invoke(null))
            throw new IllegalStateException("Ship-mounted immersive portals are unavailable or disabled");
        Class.forName(DRIVER).getConstructor(ResourceKey.class, UUID.class, Vec3.class, Vec3.class,
            Class.forName("qouteall.q_misc_util.my_util.DQuaternion"));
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
        // The reference states may use plot coordinates; the entities themselves always stay in world space.
        Object animation = root.getClass().getField("animation").get(root);
        mountSide(root, animation, "this", source, sourceWidth);
        mountSide(root, animation, "other", target, targetWidth);
        root.getClass().getMethod("rectifyClusterPortals", boolean.class).invoke(root, true);
        root.getClass().getMethod("reloadAndSyncClusterToClientNextTick").invoke(root);
        var data = PortalLinkRelocations.get(root.getServer());
        boolean changed = source.ship != null && data.portalCarriers.add(source.carrier());
        if (target.ship != null) changed |= data.portalCarriers.add(target.carrier());
        if (changed) data.setDirty();
    }

    @SuppressWarnings("unchecked")
    private static void mountSide(Entity root, Object animation, String side, FramePose frame, Vec3 localWidth)
            throws ReflectiveOperationException {
        Object worldState = root.getClass().getMethod(side.equals("this") ? "getThisSideState" : "getOtherSideState").invoke(root);
        Object reference = worldState;
        if (frame.ship != null) {
            Class<?> state = Class.forName("qouteall.imm_ptl.core.portal.animation.UnilateralPortalState");
            Class<?> quaternion = Class.forName("qouteall.q_misc_util.my_util.DQuaternion");
            reference = state.getConstructor(ResourceKey.class, Vec3.class, quaternion, double.class, double.class)
                .newInstance(state.getMethod("dimension").invoke(worldState), frame.localCenter,
                    orientation(localWidth, new Vec3(0, 1, 0)), state.getMethod("width").invoke(worldState),
                    state.getMethod("height").invoke(worldState));
            Object pose = frame.ship.getClass().getMethod("logicalPose").invoke(frame.ship);
            Class<?> driverType = Class.forName(DRIVER);
            Object delta = driverType.getMethod("deltaFor", Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc"), Vec3.class)
                .invoke(null, pose, frame.localCenter);
            Object driver = driverType.getConstructor(ResourceKey.class, UUID.class, Vec3.class, Vec3.class, quaternion)
                .newInstance(state.getMethod("dimension").invoke(worldState), frame.carrier(), frame.localCenter,
                    delta.getClass().getMethod("offset").invoke(delta), delta.getClass().getMethod("rotation").invoke(delta));
            ((List<Object>) animation.getClass().getField(side + "SideAnimations").get(animation)).add(driver);
        }
        animation.getClass().getField(side + "SideReferenceState").set(animation, reference);
    }

    static boolean mountedSideMatches(Entity root, FramePose frame, boolean source) throws ReflectiveOperationException {
        Object animation = root.getClass().getField("animation").get(root);
        Object reference = animation.getClass().getField(source ? "thisSideReferenceState" : "otherSideReferenceState").get(animation);
        // IP clears the reference on a side without a driver after every tick.
        if (reference == null && frame.ship == null)
            reference = root.getClass().getMethod(source ? "getThisSideState" : "getOtherSideState").invoke(root);
        if (reference == null
                || !frame.localCenter.equals(reference.getClass().getMethod("position").invoke(reference))
                || ((Vec3) reference.getClass().getMethod("getAxisW").invoke(reference)).distanceToSqr(frame.localWidthAxis) > 1e-6
                || ((Vec3) reference.getClass().getMethod("getAxisH").invoke(reference)).distanceToSqr(new Vec3(0, 1, 0)) > 1e-6)
            return false;
        List<?> drivers = (List<?>) animation.getClass().getField(source ? "thisSideAnimations" : "otherSideAnimations").get(animation);
        for (Object driver : drivers) {
            if (driver.getClass().getName().equals(DRIVER))
                return frame.ship != null && frame.carrier().equals(driver.getClass().getField("carrier").get(driver))
                    && frame.localCenter.equals(driver.getClass().getField("plotOrigin").get(driver));
        }
        return frame.ship == null;
    }

    public static void carrierRemoved(Object ship, Object reason) {
        if (!"REMOVED".equals(reason.toString()) || !isForkLoaded()) return;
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

    public static boolean isCarrier(Entity portal, Object ship) {
        CompoundTag tag = portal.getPersistentData();
        if (!tag.getBoolean("ctpMountedCluster") && !portal.level().isClientSide()) return false;
        try {
            UUID id = (UUID) ship.getClass().getMethod("getUniqueId").invoke(ship);
            Level level = (Level) ship.getClass().getMethod("getLevel").invoke(ship);
            for (String side : List.of("Source", "Target")) {
                String key = "ctp" + side + "Carrier";
                if (tag.hasUUID(key) && tag.getUUID(key).equals(id)
                        && tag.getString("ctp" + side + "Dim").equals(level.dimension().location().toString())) return true;
            }
            // NeoForge persistent entity data is not part of IP's client portal packets; the native drivers are.
            if (portal.level().isClientSide()) for (Object driver : shipDrivers(portal)) {
                if (id.equals(driver.getClass().getField("carrier").get(driver))
                        && level.dimension().equals(driver.getClass().getField("dimension").get(driver))) return true;
            }
            return false;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("Could not identify mounted portal carrier", failure);
        }
    }

    public static boolean isMounted(Entity portal) {
        if (portal.getPersistentData().getBoolean("ctpMountedCluster")) return true;
        try { return !shipDrivers(portal).isEmpty(); }
        catch (ReflectiveOperationException | LinkageError failure) { throw new IllegalStateException("Could not inspect mounted portal drivers", failure); }
    }

    private static List<Object> shipDrivers(Entity portal) throws ReflectiveOperationException {
        Object owner = portal.getClass().getField("portalTag").get(portal);
        if (!(owner instanceof String id) || !id.startsWith("createteleporters:")) return List.of();
        Object root = portal.getClass().getMethod("getAnimationHolder").invoke(portal);
        if (root == null) return List.of();
        Object animation = root.getClass().getField("animation").get(root);
        List<Object> result = new ArrayList<>();
        for (String field : List.of("thisSideAnimations", "otherSideAnimations"))
            for (Object driver : (List<?>) animation.getClass().getField(field).get(animation))
                if (driver.getClass().getName().equals(DRIVER)) result.add(driver);
        return result;
    }

    public static void tick(MinecraftServer server) {
        if (!isForkLoaded()) return;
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
                int target = endpointState(server, tag, "Target", relocations);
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
