package net.createteleporters.rift;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class RiftSettings {
	private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
	private static final ModConfigSpec.IntValue COST = BUILDER
		.comment("Telejuice in mB consumed per carriage on a successful train warp.")
		.defineInRange("telejuicePerCarriage", 250, 1, 1_000_000);
	public static final ModConfigSpec SPEC = BUILDER.build();

	private RiftSettings() {}

	public static int costPerCarriage() {
		return SPEC.isLoaded() ? COST.getAsInt() : COST.getDefault();
	}
}
