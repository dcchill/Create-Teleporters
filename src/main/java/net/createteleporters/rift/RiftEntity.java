package net.createteleporters.rift;

import com.simibubi.create.content.trains.entity.TravellingPoint;
import java.util.Optional;
import java.util.UUID;
import net.createteleporters.CreateteleportersMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Short-lived visual only. Never registers a portal or moves an entity crossing its surface. */
public final class RiftEntity extends Entity {
	public static final DeferredRegister<EntityType<?>> TYPES =
		DeferredRegister.create(Registries.ENTITY_TYPE, CreateteleportersMod.MODID);
	public static final DeferredHolder<EntityType<?>, EntityType<RiftEntity>> TYPE = TYPES.register("rift",
		() -> EntityType.Builder.<RiftEntity>of(RiftEntity::new, MobCategory.MISC)
			.sized(1, 1).noSave().noSummon().fireImmune().clientTrackingRange(6)
			.updateInterval(1).setShouldReceiveVelocityUpdates(false).build("createteleporters:rift"));

	public static final int CASTING = 0, OPEN = 1, CLOSING = 2, CANCELLED = 3;
	static final int WINDUP = 6;
	public static final double TRACK_OFFSET = 1.35;
	private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Integer> SEED = SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Long> START = SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.LONG);
	private static final EntityDataAccessor<Float> YAW = SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Optional<UUID>> EXIT_TRAIN = SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.OPTIONAL_UUID);
	private static final EntityDataAccessor<Float> SIZE = SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.FLOAT);

	private RiftEntity(EntityType<? extends RiftEntity> type, Level level) {
		super(type, level);
		noPhysics = true;
		setInvulnerable(true);
	}

	static RiftEntity spawn(ServerLevel level, TravellingPoint point, float scale, int seed) {
		var rift = new RiftEntity(TYPE.get(), level);
		rift.positionOnTrack(point, 0);
		return rift.spawn(level, scale, seed);
	}

	static RiftEntity spawnExit(ServerLevel level, WarpExit exit, UUID train, float scale, int seed) {
		var rift = new RiftEntity(TYPE.get(), level);
		rift.entityData.set(EXIT_TRAIN, Optional.of(train));
		exit.position(rift, 0);
		return rift.spawn(level, scale, seed);
	}

	private RiftEntity spawn(ServerLevel level, float scale, int seed) {
		entityData.set(SEED, seed);
		entityData.set(SIZE, scale);
		transition(CASTING);
		return level.addFreshEntity(this) ? this : null;
	}

	void positionOnTrack(TravellingPoint point, double overhang) {
		var direction = point.edge.getDirectionAt(point.position);
		float yaw = (float)Math.toDegrees(Math.atan2(-direction.x, direction.z));
		var foot = point.getPosition(null).add(direction.scale(overhang)).add(0, -TRACK_OFFSET, 0);
		setPos(foot);
		entityData.set(YAW, yaw);
	}

	@Override protected void defineSynchedData(SynchedEntityData.Builder data) {
		data.define(EXIT_TRAIN, Optional.empty()).define(PHASE, CASTING).define(SEED, 0).define(START, 0L).define(YAW, 0f).define(SIZE, 1f);
	}

	public Optional<UUID> exitTrain() { return entityData.get(EXIT_TRAIN); }
	public int phase() { return entityData.get(PHASE); }
	public int seed() { return entityData.get(SEED); }
	public long phaseStart() { return entityData.get(START); }
	public long phaseEnd() {
		return phaseStart() + switch (phase()) {
			case CASTING -> WINDUP;
			case OPEN -> exitTrain().isPresent() ? WarpExit.MAX_TICKS + 1 : 12;
			default -> 8;
		};
	}
	public float planeYaw() { return entityData.get(YAW); }
	public float size(float partial) { return entityData.get(SIZE); }

	void transition(int phase) {
		entityData.set(START, level().getGameTime());
		entityData.set(PHASE, phase);
	}

	@Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(5 * size(0)); }
	@Override public boolean shouldRenderAtSqrDistance(double distance) { return distance <= 80 * 80; }
	@Override public boolean canUsePortal(boolean allowPassengers) { return false; }
	@Override protected void readAdditionalSaveData(CompoundTag tag) {}
	@Override protected void addAdditionalSaveData(CompoundTag tag) {}

	@Override public void tick() {
		if (level().isClientSide || level().getGameTime() < phaseEnd()) return;
		if (phase() == OPEN) transition(CLOSING);
		else if (phase() != CASTING || level().getGameTime() > phaseEnd() + 2) discard();
	}
}
