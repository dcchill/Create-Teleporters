package net.createteleporters.configuration;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class CTPClientConfiguration {
	public static final ModConfigSpec SPEC;
	public static final ModConfigSpec.BooleanValue GLASS_CUSTOM_PORTAL;
	public static final ModConfigSpec.BooleanValue PORTAL_CAMERA_SHAKE;

	static {
		ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
		GLASS_CUSTOM_PORTAL = builder
			.comment("Render the custom portal as breakable glass. The original key is kept for existing configurations.")
			.define("Liquid Custom Portal", true);
		PORTAL_CAMERA_SHAKE = builder
			.define("Portal Camera Shake", true);
		SPEC = builder.build();
	}

	private CTPClientConfiguration() {
	}
}
