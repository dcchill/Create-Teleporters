package net.createteleporters.init;

import net.createteleporters.CreateteleportersMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class RiftSounds {
	public static final DeferredRegister<SoundEvent> SOUNDS =
		DeferredRegister.create(Registries.SOUND_EVENT, CreateteleportersMod.MODID);
	public static final DeferredHolder<SoundEvent, SoundEvent> CHARGE = register("rift_charge");
	public static final DeferredHolder<SoundEvent, SoundEvent> FRACTURE = register("rift_fracture");
	public static final DeferredHolder<SoundEvent, SoundEvent> HUM = register("rift_hum");
	public static final DeferredHolder<SoundEvent, SoundEvent> WARNING = register("rift_warning");
	public static final DeferredHolder<SoundEvent, SoundEvent> CLOSE = register("rift_close");
	public static final DeferredHolder<SoundEvent, SoundEvent> CANCEL = register("rift_cancel");

	private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
		return SOUNDS.register(name, SoundEvent::createVariableRangeEvent);
	}

	private RiftSounds() {}
}
