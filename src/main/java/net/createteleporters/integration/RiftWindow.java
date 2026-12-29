package net.createteleporters.integration;

import net.createteleporters.CreateteleportersMod;
import net.createteleporters.rift.RiftSettings;
import net.createteleporters.rift.RiftEntity;
import net.createteleporters.rift.RiftShape;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A two-sided, view-only aperture. WarpDrive retains control of the train and riders. */
public record RiftWindow(Entity front, Entity back) {
    private static final Vec3 UP = new Vec3(0, 1, 0);

    public interface Face {
        void ctp$markTemporaryRift();
        Vec3 getDestPos();
    }

    public static boolean enabled() {
        return RiftSettings.immersiveViews() && ImmersivePortalsIntegration.isImmersivePortalsLoaded();
    }

    public void discard() {
        if (!front.isRemoved()) front.discard();
        if (!back.isRemoved()) back.discard();
    }

    @Nullable
    public static RiftWindow create(RiftEntity rift, RiftEntity target) {
        ServerLevel level = (ServerLevel)rift.level();
        RiftWindow pair = null;
        boolean complete = false;
        try {
            Object mask = mask(new RiftShape(rift.seed()));
            Object flipped = mask.getClass().getMethod("getFlipped").invoke(mask);
            pair = new RiftWindow(face(rift, target, mask, 1), face(rift, target, flipped, -1));
            complete = level.addFreshEntity(pair.front) && level.addFreshEntity(pair.back)
                && !pair.front.isRemoved() && !pair.back.isRemoved();
            return complete ? pair : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            CreateteleportersMod.LOGGER.warn("Could not open Immersive Portals rift views, using the star field", failure);
            return null;
        } finally {
            if (!complete && pair != null) pair.discard();
        }
    }

    // Revamped represents a special flat portal in normalized [-1, 1] coordinates.
    // The two sides meet at the crown, so the last strip contains only one triangle.
    private static Object mask(RiftShape shape) throws ReflectiveOperationException {
        Class<?> meshType = Class.forName("qouteall.q_misc_util.my_util.Mesh2D");
        Object mesh = meshType.getConstructor().newInstance();
        var triangle = meshType.getMethod("addTriangle", double.class, double.class, double.class,
            double.class, double.class, double.class);
        for (int i = 1; i < RiftShape.ROWS; i++) {
            double y0 = shape.y(i - 1) / 2.0 - 1, y1 = shape.y(i) / 2.0 - 1;
            double l0 = shape.x(-1, i - 1) / 1.5, r0 = shape.x(1, i - 1) / 1.5;
            double l1 = shape.x(-1, i) / 1.5, r1 = shape.x(1, i) / 1.5;
            triangle.invoke(mesh, l0, y0, r0, y0, r1, y1);
            if (l1 < r1) triangle.invoke(mesh, l0, y0, r1, y1, l1, y1);
        }
        return Class.forName("qouteall.imm_ptl.core.portal.shape.SpecialFlatPortalShape")
            .getConstructor(meshType).newInstance(mesh);
    }

    private static Entity face(RiftEntity rift, RiftEntity target,
            Object shape, int side) throws ReflectiveOperationException {
        Class<?> portal = Class.forName("qouteall.imm_ptl.core.portal.Portal");
        Class<?> quaternion = Class.forName("qouteall.q_misc_util.my_util.DQuaternion");
        Class<?> extension = Class.forName("qouteall.imm_ptl.core.portal.PortalExtension");
        Entity face = (Entity)portal.getConstructor(EntityType.class, Level.class)
            .newInstance(portal.getField("ENTITY_TYPE").get(null), rift.level());
        ((Face)face).ctp$markTemporaryRift();
        float size = rift.size(0);
        extension.getField("bindCluster").setBoolean(extension.getMethod("get", portal).invoke(null, face), false);
        portal.getField("portalTag").set(face, "createteleporters:rift/" + rift.getUUID());
        double yaw = Math.toRadians(rift.planeYaw());
        var right = new Vec3(side * Math.cos(yaw), 0, side * Math.sin(yaw));
        portal.getMethod("setOriginPos", Vec3.class).invoke(face, rift.position().add(0, 2 * size, 0));
        portal.getMethod("setOrientationAndSize", Vec3.class, Vec3.class, double.class, double.class)
            .invoke(face, right, UP, 3.0 * size, 4.0 * size);
        portal.getMethod("setPortalShape", Class.forName("qouteall.imm_ptl.core.portal.shape.PortalShape")).invoke(face, shape);
        portal.getMethod("setDestinationDimension", ResourceKey.class).invoke(face, target.level().dimension());
        portal.getMethod("setDestination", Vec3.class).invoke(face, target.position().add(0, 2 * target.size(0), 0));
        // Both track poses use the train's forward axis, including when driving in reverse.
        double turn = rift.planeYaw() - target.planeYaw();
        Object rotation = quaternion.getMethod("rotationByDegrees", Vec3.class, double.class).invoke(null, UP, turn);
        portal.getMethod("setRotationTransformationD", quaternion).invoke(face, rotation);
        portal.getMethod("setTeleportable", boolean.class).invoke(face, false);
        portal.getMethod("setInteractable", boolean.class).invoke(face, false);
        portal.getMethod("setCrossPortalCollisionEnabled", boolean.class).invoke(face, false);
        portal.getMethod("setDoRenderPlayer", boolean.class).invoke(face, false);
        portal.getMethod("disableDefaultAnimation").invoke(face);
        return face;
    }
}
