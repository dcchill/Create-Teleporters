package net.createteleporters.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.createteleporters.configuration.CTPConfigConfiguration;
import net.createteleporters.procedures.CustomPortalBaseOnTickUpdateProcedure;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.util.CustomPortalTeleportMode;
import net.createteleporters.util.CustomPortalArrival;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

public class ImmersivePortalsIntegration {
    public static final int COMPAT_VERSION = 3;
    private static final String CLUSTER_ID = "immersivePortalClusterId";
    private static final String COORDINATE_ROUTE = "immersiveCoordinateRoute";
    private static final String OWNER_PREFIX = "createteleporters:";
    private static final ResourceKey<Block> PLACEHOLDER = ResourceKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath("immersive_portals", "nether_portal_block"));
    private static Boolean isImmersivePortalsLoaded;

    public static boolean isImmersivePortalsLoaded() {
        if (isImmersivePortalsLoaded == null) {
            isImmersivePortalsLoaded = ModList.get().isLoaded("immersive_portals_revamped") || ModList.get().isLoaded("immersive_portals") ||
                ModList.get().isLoaded("immersive_portals_core") ||
                ModList.get().isLoaded("immersiveportals") || ModList.get().isLoaded("immersive-portals");
            CreateteleportersMod.LOGGER.info("Immersive Portals loaded: {}", isImmersivePortalsLoaded);
        }
        return isImmersivePortalsLoaded;
    }

    /** Maintain two entrance faces at the source. The exit is a position, with no portal entity. */
    public static String updateCoordinatePortal(CustomPortalBaseBlockEntity controller) {
        if (!(controller.getLevel() instanceof ServerLevel level)) return "Destination unavailable";
        BlockPos base = controller.getBlockPos();
        PortalFrame source = frame(level, base, true, true);
        CoordinateDestination destination = coordinateDestination(controller);
        if (source == null || destination == null) {
            removeImmersivePortal(level, base.getX(), base.getY(), base.getZ());
            return "Missing saved Advanced TP Link or destination unavailable";
        }

        CompoundTag route = coordinateRoute(source, destination);
        CompoundTag data = controller.getPersistentData();
        String id = data.getString(CLUSTER_ID);
        try {
            if (!controllerLoaded(level, base)) return "Waiting for Immersive Portal Setup";
            if (!id.isEmpty() && data.getBoolean("immersivePortalCreated")
                    && data.getInt("immersivePortalCompatVersion") == COMPAT_VERSION
                    && route.equals(data.getCompound(COORDINATE_ROUTE))
                    && (level.getGameTime() % 20 != 0 || validCoordinateCluster(source, destination, id))) {
                return "Portal Ready (IP)";
            }
            if (!removeImmersivePortal(level, base.getX(), base.getY(), base.getZ()))
                return "Waiting for Immersive Portal Cleanup";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            CreateteleportersMod.LOGGER.error("Failed to verify coordinate Immersive Portal", failure);
            return "Immersive coordinate portal setup failed";
        }
        String newId = UUID.randomUUID().toString();
        try {
            var pose = geometry(source);
            for (int side : new int[] {1, -1}) {
                Entity face = createCoordinateFace(source, pose, destination, newId, route, side);
                if (!level.addFreshEntity(face) || face.isRemoved())
                    throw new IllegalStateException("Could not spawn coordinate portal face");
                if (pose.ship() != null) {
                    var entrance = coordinateFacePose(pose, side);
                    var exit = new AeronauticsPortalIntegration.FramePose(null, destination.center(source.height),
                        destination.center(source.height), destination.widthAxis(), destination.widthAxis(), new Vec3(0, 1, 0));
                    AeronauticsPortalIntegration.mount(face, entrance, exit, entrance.localWidthAxis(), exit.localWidthAxis());
                }
            }
            if (!validCoordinateCluster(source, destination, newId))
                throw new IllegalStateException("Coordinate portal faces are incomplete or misaligned");
            data.remove("immersivePortalError");
            markCreated(controller, newId, route);
            return "Portal Ready (IP)";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            CreateteleportersMod.LOGGER.error("Failed to create coordinate Immersive Portal", failure);
            try { for (Entity face : ownedPortals(level, newId)) face.discard(); }
            catch (ReflectiveOperationException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
            clearCreated(controller);
            return "Immersive coordinate portal setup failed";
        }
    }

    private static Entity createCoordinateFace(PortalFrame source, AeronauticsPortalIntegration.FramePose pose,
            CoordinateDestination destination, String id, CompoundTag route, int side) throws ReflectiveOperationException {
        Class<?> portal = Class.forName("qouteall.imm_ptl.core.portal.Portal");
        Class<?> extension = Class.forName("qouteall.imm_ptl.core.portal.PortalExtension");
        Entity face = (Entity) portal.getConstructor(EntityType.class, Level.class)
            .newInstance(portal.getField("ENTITY_TYPE").get(null), source.level);
        extension.getField("bindCluster").setBoolean(extension.getMethod("get", portal).invoke(null, face), false);
        portal.getField("portalTag").set(face, OWNER_PREFIX + id);
        face.setNoGravity(true);
        portal.getMethod("setOriginPos", Vec3.class).invoke(face, pose.center());
        portal.getMethod("setOrientationAndSize", Vec3.class, Vec3.class, double.class, double.class)
            .invoke(face, pose.widthAxis().scale(side), pose.upAxis(), (double) source.width, (double) source.height);
        portal.getMethod("setDestinationDimension", ResourceKey.class).invoke(face, destination.level.dimension());
        portal.getMethod("setDestination", Vec3.class).invoke(face, destination.center(source.height));
        // The other-side orientation faces outward along the saved heading.
        portal.getMethod("setOtherSideOrientation", Class.forName("qouteall.q_misc_util.my_util.DQuaternion"))
            .invoke(face, AeronauticsPortalIntegration.orientation(destination.widthAxis(), new Vec3(0, 1, 0)));
        CompoundTag data = face.getPersistentData();
        data.put(COORDINATE_ROUTE, route.copy());
        data.putInt("ctpCoordinateSide", side);
        data.putBoolean("ctpSourceFace", true);
        data.putString("ctpSourceDim", source.level.dimension().location().toString());
        data.putLong("ctpSourceBase", source.base.asLong());
        data.putBoolean("ctpMountedCluster", pose.ship() != null);
        if (pose.ship() != null) {
            data.putUUID("ctpSourceCarrier", pose.carrier());
            portal.getMethod("disableDefaultAnimation").invoke(face);
        }
        return face;
    }

    private static AeronauticsPortalIntegration.FramePose coordinateFacePose(AeronauticsPortalIntegration.FramePose pose, int side) {
        return new AeronauticsPortalIntegration.FramePose(pose.ship(), pose.localCenter(), pose.center(),
            pose.localWidthAxis().scale(side), pose.widthAxis().scale(side), pose.upAxis());
    }

    private static boolean validCoordinateCluster(PortalFrame source, CoordinateDestination destination, String id)
            throws ReflectiveOperationException {
        List<Entity> faces = ownedPortals(source.level, id);
        if (faces.size() != 2) return false;
        var pose = geometry(source);
        int sides = 0;
        for (Entity face : faces) {
            Class<?> portal = face.getClass();
            int side = face.getPersistentData().getInt("ctpCoordinateSide");
            if (side != 1 && side != -1) return false;
            sides += side;
            if (face.level() != source.level
                    || !coordinateRoute(source, destination).equals(face.getPersistentData().getCompound(COORDINATE_ROUTE))
                    || !destination.level.dimension().equals(portal.getMethod("getDestDim").invoke(face))
                    || vector(face, "getDestPos").distanceToSqr(destination.center(source.height)) > 1e-6
                    || Math.abs((Double) portal.getMethod("getWidth").invoke(face) - source.width) > 1e-6
                    || Math.abs((Double) portal.getMethod("getHeight").invoke(face) - source.height) > 1e-6
                    || !(Boolean) portal.getMethod("isPortalValid").invoke(face)) return false;
            if (pose.ship() != null) {
                if (!AeronauticsPortalIntegration.mountedSideMatches(face, coordinateFacePose(pose, side), true)) return false;
            } else if (face.position().distanceToSqr(source.center) > 1e-6
                    || vector(face, "getAxisW").distanceToSqr(localWidth(source).scale(side)) > 1e-6
                    || vector(face, "getAxisH").distanceToSqr(new Vec3(0, 1, 0)) > 1e-6
                    || ((Vec3) portal.getMethod("transformLocalVec", Vec3.class).invoke(face, vector(face, "getNormal").scale(-1)))
                        .distanceToSqr(destination.forward()) > 1e-6
                    || ((Vec3) portal.getMethod("transformLocalVec", Vec3.class).invoke(face, new Vec3(0, 1, 0)))
                        .distanceToSqr(new Vec3(0, 1, 0)) > 1e-6) return false;
        }
        return sides == 0;
    }

    private static CoordinateDestination coordinateDestination(CustomPortalBaseBlockEntity controller) {
        if (!(controller.getLevel() instanceof ServerLevel source)) return null;
        var dialer = QuantumDialerBlockEntity.attached(controller);
        ItemStack link = dialer == null ? controller.getItem(0) : dialer.selectedLink();
        if (!QuantumDialerBlockEntity.isSavedLink(link)) return null;
        CompoundTag data = link.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        ResourceLocation dimension = ResourceLocation.tryParse(data.getString("dimension").trim());
        ServerLevel target = source.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (target == null || !source.getServer().isLevelEnabled(target)) return null;
        Vec3 feet = CustomPortalArrival.savedLinkFeet(data.getDouble("xpo"), data.getDouble("ypo"), data.getDouble("zpo"), dialer != null);
        if (target.isOutsideBuildHeight(BlockPos.containing(feet)) || !target.getWorldBorder().isWithinBounds(BlockPos.containing(feet))) return null;
        return new CoordinateDestination(target, feet, data.getFloat("yawpo"));
    }

    private static CompoundTag coordinateRoute(PortalFrame source, CoordinateDestination destination) {
        CompoundTag route = new CompoundTag();
        route.putString("dimension", destination.level.dimension().location().toString());
        route.putDouble("x", destination.feet.x);
        route.putDouble("y", destination.feet.y);
        route.putDouble("z", destination.feet.z);
        route.putFloat("yaw", destination.yaw);
        route.putDouble("sourceX", source.center.x);
        route.putDouble("sourceY", source.center.y);
        route.putDouble("sourceZ", source.center.z);
        route.putString("rotation", source.rotation);
        route.putInt("width", source.width);
        route.putInt("height", source.height);
        return route;
    }

    private record CoordinateDestination(ServerLevel level, Vec3 feet, float yaw) {
        Vec3 center(int height) { return feet.add(0, height / 2.0, 0); }
        Vec3 forward() { return Vec3.directionFromRotation(0, yaw); }
        Vec3 widthAxis() { return new Vec3(0, 1, 0).cross(forward()); }
    }

    
    public static boolean createImmersivePortal(LevelAccessor world, double x, double y, double z,
            String rotation, int portalWidth, int portalHeight, int minExtent, int maxExtent,
            String targetDim, double targetX, double targetY, double targetZ) {
        if (!isImmersivePortalsLoaded() || !(world instanceof ServerLevel level)) return false;
        PortalFrame source = frame(level, BlockPos.containing(x, y, z), true);
        ResourceLocation dim = ResourceLocation.tryParse(targetDim);
        ServerLevel targetLevel = dim == null ? null : level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        
        if (!controllerLoaded(level, BlockPos.containing(x, y, z))
                || targetLevel != null && !controllerLoaded(targetLevel, BlockPos.containing(targetX, targetY, targetZ))) return false;
        PortalFrame target = targetLevel == null ? null : frame(targetLevel, BlockPos.containing(targetX, targetY, targetZ), true);
        if (source == null || target == null || source.controller == target.controller
                || !linksTo(source, target) || !linksTo(target, source) || !sameProportions(source, target)) {
            removeImmersivePortal(level, x, y, z);
            return false;
        }

        String id = source.controller.getPersistentData().getString(CLUSTER_ID);
        if (id.isEmpty()) id = target.controller.getPersistentData().getString(CLUSTER_ID);
        String newId = UUID.randomUUID().toString();
        try {
            if (!id.isEmpty() && source.controller.getPersistentData().getInt("immersivePortalCompatVersion") == COMPAT_VERSION
                    && target.controller.getPersistentData().getInt("immersivePortalCompatVersion") == COMPAT_VERSION
                    && validCluster(level, id, source, target)) {
                markCreated(source.controller, id);
                markCreated(target.controller, id);
                return true;
            }
            if (!removeImmersivePortal(level, x, y, z)
                    || !removeImmersivePortal(targetLevel, targetX, targetY, targetZ)) return false;

            String rootTag = "ctp_root_" + newId;
            var sourcePose = geometry(source);
            var targetPose = geometry(target);
            Vec3 center = sourcePose.center();
            double scale = target.width / (double) source.width;
            
            String command = String.format(Locale.ROOT,
                "portal euler make_portal %.16f %.16f %.16f %.1f 0 %d %d %.16f {Tags:[\"%s\"],portalTag:\"%s%s\",NoGravity:1b}",
                center.x, center.y, center.z, getPortalNormal(source.rotation).toYRot(),
                source.width, source.height, scale, rootTag, OWNER_PREFIX, newId);
            level.getServer().getCommands().performPrefixedCommand(commandSource(level, center), command);
            Entity portal = level.getEntities((Entity) null, new AABB(center, center).inflate(0.05),
                e -> isPortal(e) && e.getTags().contains(rootTag)).stream().findFirst().orElseThrow();

            portal.getClass().getMethod("setOrientation", Vec3.class, Vec3.class)
                .invoke(portal, sourcePose.widthAxis(), sourcePose.upAxis());
            executeAsPortal(portal, String.format(Locale.ROOT, "portal set_portal_destination %s %.16f %.16f %.16f",
                targetLevel.dimension().location(), targetPose.center().x, targetPose.center().y, targetPose.center().z));
            if (!targetLevel.dimension().equals(portal.getClass().getMethod("getDestDim").invoke(portal))
                    || vector(portal, "getDestPos").distanceToSqr(targetPose.center()) > 1e-6) {
                throw new IllegalStateException("Immersive portal destination was not applied");
            }
            portal.getClass().getMethod("setOtherSideOrientation", Class.forName("qouteall.q_misc_util.my_util.DQuaternion"))
                .invoke(portal, AeronauticsPortalIntegration.orientation(targetPose.widthAxis(), targetPose.upAxis()));
            executeAsPortal(portal, "portal complete_bi_way_bi_faced_portal");
            for (Entity face : ownedPortals(level, newId)) {
                boolean atSource = face.level() == source.level && face.position().distanceToSqr(sourcePose.center()) < 1e-6;
                CompoundTag data = face.getPersistentData();
                data.putBoolean("ctpSourceFace", atSource);
                data.putBoolean("ctpMountedCluster", sourcePose.ship() != null || targetPose.ship() != null);
                data.putString("ctpSourceDim", source.level.dimension().location().toString());
                data.putLong("ctpSourceBase", source.base.asLong());
                data.putString("ctpTargetDim", target.level.dimension().location().toString());
                data.putLong("ctpTargetBase", target.base.asLong());
                if (sourcePose.ship() != null) data.putUUID("ctpSourceCarrier", sourcePose.carrier());
                if (targetPose.ship() != null) data.putUUID("ctpTargetCarrier", targetPose.carrier());
                if (data.getBoolean("ctpMountedCluster")) face.getClass().getMethod("disableDefaultAnimation").invoke(face);
                AeronauticsPortalIntegration.track(face);
            }
            if (sourcePose.ship() != null || targetPose.ship() != null) {
                portal.getPersistentData().putBoolean("ctpAnimationRoot", true);
                AeronauticsPortalIntegration.mount(portal, sourcePose, targetPose, localWidth(source), localWidth(target));
            }
            if (!validCluster(level, newId, source, target)) {
                throw new IllegalStateException("Immersive portal cluster is incomplete or misaligned");
            }
            markCreated(source.controller, newId);
            markCreated(target.controller, newId);
            source.controller.getPersistentData().remove("immersivePortalError");
            target.controller.getPersistentData().remove("immersivePortalError");
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            CreateteleportersMod.LOGGER.error("Failed to create Immersive Portals cluster", failure);
            try { for (Entity portal : ownedPortals(level, newId)) portal.discard(); }
            catch (ReflectiveOperationException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
            clearCreated(source.controller);
            clearCreated(target.controller);
            source.controller.getPersistentData().putString("immersivePortalError", "Ship portal setup failed; check mounted-portals setting and server log");
            target.controller.getPersistentData().putString("immersivePortalError", "Ship portal setup failed; check mounted-portals setting and server log");
            return false;
        }
    }

    
    public static boolean hasMatchingProportions(LevelAccessor world, BlockPos base) {
        if (!(world instanceof ServerLevel level)) return false;
        PortalFrame source = frame(level, base, true);
        PortalFrame target = source == null ? null : linkedFrame(source.controller, true);
        return target != null && sameProportions(source, target);
    }

    private static boolean sameProportions(PortalFrame source, PortalFrame target) {
        return source.width * target.height == target.width * source.height;
    }

    public static boolean hasImmersivePortal(LevelAccessor world, double x, double y, double z) {
        if (!isImmersivePortalsLoaded() || !(world instanceof ServerLevel level)) return false;
        BlockPos base = BlockPos.containing(x, y, z);
        if (level.getBlockEntity(base) instanceof CustomPortalBaseBlockEntity controller
                && CustomPortalTeleportMode.isCoordinateMode(level, base)) {
            PortalFrame source = frame(level, base, true, true);
            CoordinateDestination destination = coordinateDestination(controller);
            String id = controller.getPersistentData().getString(CLUSTER_ID);
            if (source == null || destination == null || id.isEmpty()) return false;
            try { return validCoordinateCluster(source, destination, id); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                CreateteleportersMod.LOGGER.warn("Could not verify Immersive coordinate portal", failure);
                return false;
            }
        }
        PortalFrame source = frame(level, BlockPos.containing(x, y, z), true);
        if (source == null) return false;
        PortalFrame target = linkedFrame(source.controller, true);
        String id = source.controller.getPersistentData().getString(CLUSTER_ID);
        if (target == null || !sameProportions(source, target) || id.isEmpty() || !linksTo(target, source)
                || !id.equals(target.controller.getPersistentData().getString(CLUSTER_ID))) return false;
        if (!controllerLoaded(source.level, source.base) || !controllerLoaded(target.level, target.base)) return true;
        try { return validCluster(level, id, source, target); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            CreateteleportersMod.LOGGER.warn("Could not verify Immersive Portals cluster", failure);
            return false;
        }
    }

    public static boolean isPlaceholder(BlockState state) {
        return state.is(PLACEHOLDER);
    }

    public static boolean immersiveArrival(BlockEntity base) {
        // A world can retain old compat flags after the optional mod is uninstalled.
        return isImmersivePortalsLoaded() && (base.getPersistentData().getBoolean("immersivePortalCreated")
            || base.getPersistentData().contains(CLUSTER_ID));
    }

    public static boolean removeImmersivePortal(LevelAccessor world, double x, double y, double z) {
        if (!(world instanceof ServerLevel level)) return false;
        BlockEntity controller = level.getBlockEntity(BlockPos.containing(x, y, z));
        if (controller == null) return true;
        String id = controller.getPersistentData().getString(CLUSTER_ID);
        boolean created = controller.getPersistentData().getBoolean("immersivePortalCreated");
        if (id.isEmpty() && !created) return true;
        if (!isImmersivePortalsLoaded()) {
            clearCreated(controller);
            return true;
        }
        PortalFrame target = controller.getPersistentData().contains(COORDINATE_ROUTE) ? null : linkedFrame(controller, false);
        if (!controllerLoaded(level, controller.getBlockPos())
                || target != null && !controllerLoaded(target.level, target.base)) return false;
        try {
            if (!id.isEmpty()) {
                for (Entity portal : ownedPortals(level, id)) portal.discard();
            } else if (created) {
                removeLegacy(frame(level, controller.getBlockPos(), false));
                if (target != null && target.controller.getPersistentData().getString(CLUSTER_ID).isEmpty()) removeLegacy(target);
            }
            clearCreated(controller);
            if (target != null && id.equals(target.controller.getPersistentData().getString(CLUSTER_ID))) clearCreated(target.controller);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            CreateteleportersMod.LOGGER.error("Failed to remove Immersive Portals cluster", failure);
            return false;
        }
    }

    public static boolean isQuantumPortal(String portalTag) {
        return portalTag != null && portalTag.startsWith(OWNER_PREFIX)
            && !portalTag.startsWith(OWNER_PREFIX + "rift/");
    }

    static boolean isCoordinatePortal(CompoundTag data) {
        return data.contains(COORDINATE_ROUTE);
    }

    // Each of the four faces records the original pair and which end it belongs to.
    private static CustomPortalBaseBlockEntity endpoint(Entity portal, String portalTag, boolean departure) {
        CompoundTag data = portal.getPersistentData();
        String side = data.getBoolean("ctpSourceFace") == departure ? "Source" : "Target";
        if (!(portal.level() instanceof ServerLevel level) || !data.contains("ctp" + side + "Base")) return null;
        ResourceLocation dim = ResourceLocation.tryParse(data.getString("ctp" + side + "Dim"));
        ServerLevel endpointLevel = dim == null ? null : level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        BlockPos pos = BlockPos.of(data.getLong("ctp" + side + "Base"));
        if (endpointLevel == null || !controllerLoaded(endpointLevel, pos)
                || !(endpointLevel.getBlockEntity(pos) instanceof CustomPortalBaseBlockEntity controller)
                || !portalTag.equals(OWNER_PREFIX + controller.getPersistentData().getString(CLUSTER_ID))) return null;
        return controller;
    }

    public static boolean hasTravelFuel(Entity portal, String portalTag) {
        if (!CTPConfigConfiguration.IMMERSIVE_PORTALS_COMPAT.get()) return false;
        if (portal.getPersistentData().contains(COORDINATE_ROUTE)) {
            var controller = endpoint(portal, portalTag, true);
            if (controller == null || !controller.getPersistentData().getBoolean("portalActive")
                    || controller.getFluidTank().getFluidAmount() < 256) return false;
            PortalFrame source = frame((ServerLevel) controller.getLevel(), controller.getBlockPos(), true, true);
            CoordinateDestination destination = coordinateDestination(controller);
            return source != null && destination != null
                && coordinateRoute(source, destination).equals(portal.getPersistentData().getCompound(COORDINATE_ROUTE));
        }
        for (boolean departure : new boolean[] { true, false }) {
            var controller = endpoint(portal, portalTag, departure);
            if (controller == null || !controller.getPersistentData().getBoolean("portalActive")
                    || CustomPortalTeleportMode.COORDINATE.equals(CustomPortalTeleportMode.getOrMigrate(controller))
                    || controller.getFluidTank().getFluidAmount() < 256) return false;
        }
        return true;
    }

    public static void consumeTravelFuel(Entity portal, String portalTag) {
        var payer = endpoint(portal, portalTag, true);
        if (payer != null) CustomPortalBaseOnTickUpdateProcedure.drainTelejuice(payer.getLevel(), payer.getBlockPos(), 4);
    }

    public static void teleportEntity(Entity entity, ServerLevel targetLevel,
            double targetX, double targetY, double targetZ, float yaw) {
        entity.teleportTo(targetLevel, targetX, targetY, targetZ, java.util.Set.of(), yaw, entity.getXRot());
    }

    private static boolean validCluster(ServerLevel level, String id, PortalFrame source, PortalFrame target)
            throws ReflectiveOperationException {
        List<Entity> portals = ownedPortals(level, id);
        if (portals.size() != 4) return false;
        var sourcePose = geometry(source);
        var targetPose = geometry(target);
        boolean mounted = sourcePose.ship() != null || targetPose.ship() != null;
        boolean rootAtSource = true;
        if (mounted) {
            Entity root = portals.stream().filter(p -> p.getPersistentData().getBoolean("ctpAnimationRoot")).findFirst().orElse(null);
            if (root == null) return false;
            rootAtSource = root.getPersistentData().getLong("ctpSourceBase") == source.base.asLong()
                && root.getPersistentData().getString("ctpSourceDim").equals(source.level.dimension().location().toString());
            if (!AeronauticsPortalIntegration.mountedSideMatches(root, rootAtSource ? sourcePose : targetPose, true)
                    || !AeronauticsPortalIntegration.mountedSideMatches(root, rootAtSource ? targetPose : sourcePose, false)) return false;
        }
        int sourceCount = 0;
        for (Entity portal : portals) {
            boolean atSource = mounted ? portal.getPersistentData().getBoolean("ctpSourceFace") == rootAtSource
                : portal.level() == source.level && portal.position().distanceToSqr(source.center) < 1e-6;
            PortalFrame from = atSource ? source : target;
            PortalFrame to = atSource ? target : source;
            if (atSource) sourceCount++;
            if (portal.level() != from.level
                    || !to.level.dimension().equals(portal.getClass().getMethod("getDestDim").invoke(portal))
                    || Math.abs((Double) portal.getClass().getMethod("getWidth").invoke(portal) - from.width) > 1e-6
                    || Math.abs((Double) portal.getClass().getMethod("getHeight").invoke(portal) - from.height) > 1e-6
                    || !mounted && (portal.position().distanceToSqr(from.center) > 1e-6
                    || vector(portal, "getDestPos").distanceToSqr(to.center) > 1e-6
                    || vector(portal, "getAxisH").distanceToSqr(new Vec3(0, 1, 0)) > 1e-6
                    || ((Vec3) portal.getClass().getMethod("transformLocalVec", Vec3.class)
                        .invoke(portal, new Vec3(0, 1, 0))).distanceToSqr(new Vec3(0, to.width / (double) from.width, 0)) > 1e-6
                    || Math.abs(vector(portal, "getNormal").dot(Vec3.atLowerCornerOf(getPortalNormal(from.rotation).getNormal()))) < 0.999)
                    || !(Boolean) portal.getClass().getMethod("isPortalValid").invoke(portal)) return false;
        }
        return sourceCount == 2;
    }

    static List<Entity> ownedPortals(ServerLevel level, String id) throws ReflectiveOperationException {
        
        List<Entity> portals = new ArrayList<>();
        for (ServerLevel dimension : level.getServer().getAllLevels()) for (Entity entity : dimension.getAllEntities()) {
            if (!entity.isRemoved() && isPortal(entity) && (OWNER_PREFIX + id).equals(entity.getClass().getField("portalTag").get(entity))) portals.add(entity);
        }
        return portals;
    }

    private static void removeLegacy(PortalFrame frame) throws ReflectiveOperationException {
        if (frame == null) return;
        
        List<Entity> portals = frame.level.getEntities((Entity) null, new AABB(frame.center, frame.center).inflate(0.05),
            e -> isPortal(e) && e.position().distanceToSqr(frame.center) < 1e-6);
        for (Entity portal : portals) {
            Object tag = portal.getClass().getField("portalTag").get(portal);
            if (!portal.isRemoved() && (tag == null || !tag.toString().startsWith(OWNER_PREFIX))
                    && portal.getTags().stream().anyMatch(marker -> marker.startsWith("ctp_root_"))) {
                executeAsPortal(portal, "portal eradicate_portal_cluster");
                if (!portal.isRemoved()) throw new IllegalStateException("Legacy portal removal failed");
            }
        }
    }

    private static Vec3 vector(Entity portal, String method) throws ReflectiveOperationException {
        return (Vec3) portal.getClass().getMethod(method).invoke(portal);
    }

    private static boolean isPortal(Entity entity) {
        return "immersive_portals:portal".equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
    }

    private static CommandSourceStack commandSource(ServerLevel level, Vec3 position) {
        return new CommandSourceStack(CommandSource.NULL, position, net.minecraft.world.phys.Vec2.ZERO,
            level, 4, "", Component.literal(""), level.getServer(), null).withSuppressedOutput();
    }

    private static void executeAsPortal(Entity portal, String command) {
        ServerLevel level = (ServerLevel) portal.level();
        level.getServer().getCommands().performPrefixedCommand(commandSource(level, portal.position()).withEntity(portal), command);
    }

    private static PortalFrame linkedFrame(BlockEntity controller, boolean active) {
        if (!(controller.getLevel() instanceof ServerLevel level)) return null;
        CompoundTag tag = controller.getPersistentData();
        ResourceLocation dim = ResourceLocation.tryParse(tag.getString("linkedDim"));
        ServerLevel target = dim == null ? null : level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        return target == null || !tag.getBoolean("isLinked") ? null : frame(target,
            BlockPos.containing(tag.getDouble("linkedX"), tag.getDouble("linkedY"), tag.getDouble("linkedZ")), active);
    }

    private static boolean linksTo(PortalFrame from, PortalFrame to) {
        CompoundTag tag = from.controller.getPersistentData();
        return tag.getBoolean("isLinked") && tag.getString("linkedDim").equals(to.level.dimension().location().toString())
            && BlockPos.containing(tag.getDouble("linkedX"), tag.getDouble("linkedY"), tag.getDouble("linkedZ")).equals(to.base);
    }

    private static PortalFrame frame(ServerLevel level, BlockPos base, boolean active) {
        return frame(level, base, active, false);
    }

    private static PortalFrame frame(ServerLevel level, BlockPos base, boolean active, boolean coordinate) {
        if (!level.getBlockState(base).is(CreateteleportersModBlocks.CUSTOM_PORTAL_BASE.get())) return null;
        BlockEntity controller = level.getBlockEntity(base);
        if (controller == null) return null;
        CompoundTag tag = controller.getPersistentData();
        String rotation = tag.getString("rotation");
        if (!List.of("north", "south", "east", "west").contains(rotation)
                || !tag.contains("portalMinExtent") || !tag.contains("portalMaxExtent") || !tag.contains("portalHeight")) return null;
        int min = tag.getInt("portalMinExtent"), max = tag.getInt("portalMaxExtent"), height = tag.getInt("portalHeight");
        if (min > -2 || max < 2 || height < 4 || height > 22 || max - min < 4 || max - min > 22) return null;
        if (active && (!tag.getBoolean("portalActive") || CustomPortalTeleportMode.isCoordinateMode(level, base) != coordinate)) return null;
        double horizontal = (min + max + 1) / 2.0;
        double y = base.getY() + 1 + (height - 1) / 2.0;
        Vec3 center = rotation.equals("north") || rotation.equals("south")
            ? new Vec3(base.getX() + horizontal, y, base.getZ() + 0.5)
            : new Vec3(base.getX() + 0.5, y, base.getZ() + horizontal);
        return new PortalFrame(level, base, center, max - min - 1, height - 1, rotation, controller);
    }

    private static Direction getPortalNormal(String rotation) {
        return Direction.byName(rotation).getOpposite();
    }

    private static Vec3 localWidth(PortalFrame frame) {
        return new Vec3(0, 1, 0).cross(Vec3.atLowerCornerOf(getPortalNormal(frame.rotation).getNormal()));
    }

    private static AeronauticsPortalIntegration.FramePose geometry(PortalFrame frame) throws ReflectiveOperationException {
        return AeronauticsPortalIntegration.pose(frame.level, frame.base, frame.center, localWidth(frame));
    }

    static boolean controllerLoaded(ServerLevel level, BlockPos pos) {
        try {
            return AeronauticsPortalIntegration.containing(level, pos) != null || level.areEntitiesLoaded(new ChunkPos(pos).toLong());
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }

    private static void markCreated(BlockEntity controller, String id) {
        markCreated(controller, id, null);
    }

    private static void markCreated(BlockEntity controller, String id, CompoundTag coordinateRoute) {
        CompoundTag tag = controller.getPersistentData();
        if (coordinateRoute == null) tag.remove(COORDINATE_ROUTE);
        else tag.put(COORDINATE_ROUTE, coordinateRoute);
        tag.putString(CLUSTER_ID, id);
        tag.putBoolean("immersivePortalCreated", true);
        tag.putInt("immersivePortalCompatVersion", COMPAT_VERSION);
        tag.putBoolean("portalVisualActive", true);
        sync(controller);
    }

    private static void clearCreated(BlockEntity controller) {
        clearTracking(controller.getPersistentData());
        sync(controller);
    }

    static void clearTracking(CompoundTag data) {
        data.remove(CLUSTER_ID);
        data.remove(COORDINATE_ROUTE);
        data.putBoolean("immersivePortalCreated", false);
        data.putBoolean("portalVisualActive", false);
    }

    private static void sync(BlockEntity controller) {
        controller.setChanged();
        if (controller.getLevel() instanceof ServerLevel level) level.sendBlockUpdated(controller.getBlockPos(), controller.getBlockState(), controller.getBlockState(), 3);
    }

    private record PortalFrame(ServerLevel level, BlockPos base, Vec3 center, int width, int height, String rotation, BlockEntity controller) {}
}
