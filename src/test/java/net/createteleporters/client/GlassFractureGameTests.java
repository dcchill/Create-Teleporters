package net.createteleporters.client;

import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createteleporters")
@PrefixGameTestTemplate(false)
public final class GlassFractureGameTests {
	@GameTest(template = "train_test")
	public static void glassShardsReassemble(GameTestHelper helper) {
		for (int seed = 0; seed < 100; seed++) {
			int width = 1 + seed % 21, height = 1 + (seed * 11) % 21;
			float x = seed % 3 == 0 ? 0 : width * .5f;
			float y = seed % 4 == 0 ? height : height * .5f;
			var glass = new GlassFracture(width, height, x, y, seed);
			double area = 0;
			int moving = 0;
			for (var shard : glass.shards) {
				if (shard.dz() != 0) moving++;
				helper.assertTrue(GlassFracture.travel(0, shard.delay()) == 0
					&& GlassFracture.travel(8, shard.delay()) > .8f
					&& GlassFracture.travel(CustomPortalBaseBlockEntity.SHATTER_TICKS, shard.delay()) == 0,
					"Shards start flat, break apart and return");
				var a = shard.corners().getLast();
				for (var b : shard.corners()) {
					area += ((double) a.x() * b.y() - (double) a.y() * b.x()) * .5;
					if (b.x() == 0 || b.y() == 0 || b.x() == width || b.y() == height)
						helper.assertTrue(shard.dz() == 0, "The frame stays pinned");
					a = b;
				}
			}
			helper.assertTrue(Math.abs(area - width * height) < .002, "The reassembled pane covers the opening");
			if (width >= 3 && height >= 3) helper.assertTrue(moving > 0, "Interior glass breaks free");
		}
		helper.succeed();
	}
}
