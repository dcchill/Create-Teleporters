package net.createteleporters.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;

import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.world.phys.Vec3;
import net.createteleporters.integration.train.PortalCarriageEntity;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.init.RiftSounds;
import net.createteleporters.rift.RiftEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Only tracked rifts participate. Sound follows the listener even when the entity is culled. */
@EventBusSubscriber(modid = CreateteleportersMod.MODID, value = Dist.CLIENT)
public final class RiftEffects {
	private static final IdentityHashMap<RiftEntity, RiftEffects> TRACKED = new IdentityHashMap<>();
	private static final ArrayList<RiftEffects> BY_DISTANCE = new ArrayList<>();
	private static final Comparator<RiftEffects> NEAREST = Comparator.comparingDouble(view -> view.distance);

	private final RiftEntity entity;
	private RiftMesh mesh;
	private double distance;
	private int visibleTicks;
	private boolean near;
	private boolean mid;
	float detail;
	float fragments;
	private int phase = -1;
	private SoundInstance channel;

	private RiftEffects(RiftEntity entity) {
		this.entity = entity;
	}

	@SubscribeEvent(priority = EventPriority.LOWEST)
	public static void join(EntityJoinLevelEvent event) {
		if (event.getLevel().isClientSide() && event.getEntity() instanceof RiftEntity rift) {
			RiftEffects view = new RiftEffects(rift);
			TRACKED.put(rift, view);
			BY_DISTANCE.add(view);
		}
	}

	// Create interpolates the wheels a little behind the server. Place the glass
	// row at the opening in the rendered carriage, using the synced row if the
	// player cannot see the tear or this is a different section of a tight curve.
	public static int exitRow(CarriageContraptionEntity car, CarriageContraption cc, int row) {
		if (row == Integer.MIN_VALUE || row == Integer.MAX_VALUE) return row;
		for (var effect : BY_DISTANCE) {
			var rift = effect.entity;
			if (rift.level() != car.level() || rift.phase() != RiftEntity.OPEN
				|| !car.trainId.equals(rift.exitTrain().orElse(null))) continue;
			var forward = Vec3.atLowerCornerOf(cc.getAssemblyDirection().getOpposite().getNormal());
			var axis = car.applyRotation(forward, .5f);
			var center = rift.getPosition(.5f).add(0, RiftEntity.TRACK_OFFSET, 0);
			int local = Mth.floor(center.subtract(car.getPosition(.5f)).dot(axis) + .5);
			return Math.abs(local - row) <= 3 ? local : row;
		}
		return row;
	}

	@SubscribeEvent
	public static void renderRider(RenderLivingEvent.Pre<?, ?> event) {
		var rider = event.getEntity();
		if (!(rider.getVehicle() instanceof CarriageContraptionEntity car)
			|| !((PortalCarriageEntity)car).ctp$emerging() || car.getContraption() == null) return;
		var seat = car.getContraption().getSeatOf(rider.getUUID());
		if (seat != null && car.getContraption().isHiddenInPortal(seat)) event.setCanceled(true);
	}

	@SubscribeEvent
	public static void leave(EntityLeaveLevelEvent event) {
		if (event.getLevel().isClientSide() && event.getEntity() instanceof RiftEntity rift) {
			RiftEffects view = TRACKED.remove(rift);
			if (view == null) return;
			view.silence(Minecraft.getInstance().getSoundManager());
			BY_DISTANCE.remove(view);
			if (TRACKED.isEmpty()) RiftRefraction.release();
		}
	}

	@SubscribeEvent
	public static void unload(LevelEvent.Unload event) {
		if (!event.getLevel().isClientSide()) return;
		for (int i = BY_DISTANCE.size() - 1; i >= 0; i--) {
			RiftEffects view = BY_DISTANCE.get(i);
			if (view.entity.level() == event.getLevel()) {
				view.silence(Minecraft.getInstance().getSoundManager());
				TRACKED.remove(view.entity);
				BY_DISTANCE.remove(i);
				if (TRACKED.isEmpty()) RiftRefraction.release();
			}
		}
	}

	static void invalidateMeshes() {
		for (RiftEffects view : BY_DISTANCE)
			view.mesh = null;
	}

	@SubscribeEvent
	public static void flush(RenderLevelStageEvent event) {
		// Batch across all visible entities. Finish the depth pass before translucent terrain.
		if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || TRACKED.isEmpty()) return;
		var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
		RiftRenderer.finish(buffers);
	}

	static RiftEffects visible(RiftEntity rift) {
		RiftEffects view = TRACKED.get(rift);
		// A long frame can span several client ticks. Don't reset the LOD between them.
		if (view != null) view.visibleTicks = 4;
		return view;
	}

	RiftMesh mesh() {
		if (mesh == null || mesh.seed != entity.seed())
			mesh = new RiftMesh(entity.seed());
		return mesh;
	}

	@SubscribeEvent
	public static void tick(ClientTickEvent.Post event) {
		if (BY_DISTANCE.isEmpty()) return;
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.isPaused()) return;
		var listener = minecraft.gameRenderer.getMainCamera().getPosition();
		for (int i = 0; i < BY_DISTANCE.size(); ++i) {
			RiftEffects view = BY_DISTANCE.get(i);
			RiftEntity rift = view.entity;
			view.distance = listener.distanceToSqr(rift.getX(), rift.getY() + 2 * rift.size(0), rift.getZ());
		}
		BY_DISTANCE.sort(NEAREST);
		int visible = 0;
		for (int i = 0; i < BY_DISTANCE.size(); ++i) {
			RiftEffects view = BY_DISTANCE.get(i);
			view.audio(minecraft.getSoundManager(), i < 4 && view.distance <= 28 * 28);
			// Reserve full detail for four nearby apertures, plus four at medium detail.
			// Hysteresis and short fades avoid popping when crossing a threshold.
			view.near = visible < 4 && view.distance <= (view.near ? 17 * 17 : 16 * 16);
			view.mid = visible < 8 && view.distance <= (view.mid ? 41 * 41 : 40 * 40);
			if (view.visibleTicks > 0) {
				view.detail = Mth.approach(view.detail, view.near ? 1 : 0, .2f);
				view.fragments = Mth.approach(view.fragments, view.mid ? 1 : 0, .2f);
				visible++;
				view.visibleTicks--;
			} else {
				view.detail = view.fragments = 0;
			}
		}
	}

	private void audio(SoundManager manager, boolean audible) {
		long now = entity.level().getGameTime();
		int current = entity.phase();
		if (!audible || phase != current)
			silence(manager);
		if (audible && phase != current && (phase >= 0 || now - entity.phaseStart() <= 3)) {
			switch (current) {
				case RiftEntity.CASTING -> channel = play(manager, RiftSounds.CHARGE.get(), .45f, false);
				case RiftEntity.VIEWING -> play(manager, RiftSounds.FRACTURE.get(), .7f, false);
				case RiftEntity.CANCELLED -> play(manager, RiftSounds.CANCEL.get(), .52f, false);
				case RiftEntity.CLOSING -> play(manager, RiftSounds.CLOSE.get(), .7f, false);
			}
		}
		phase = current;
		if (phase != RiftEntity.VIEWING && phase != RiftEntity.OPEN) return;
		if (audible && distance <= 15 * 15 && (channel == null || now % 20 == 0 && !manager.isActive(channel)))
			channel = play(manager, RiftSounds.HUM.get(), .33f, true);

	}

	private void silence(SoundManager manager) {
		if (channel != null) manager.stop(channel);
		channel = null;
	}

	private SoundInstance play(SoundManager manager, SoundEvent sound, float volume, boolean loop) {
		SoundInstance voice = new SimpleSoundInstance(sound.getLocation(), SoundSource.BLOCKS,
			volume, 1, SoundInstance.createUnseededRandom(), loop, 0, SoundInstance.Attenuation.LINEAR,
			entity.getX(), entity.getY() + 1.9, entity.getZ(), false);
		manager.play(voice);
		return voice;
	}
}
