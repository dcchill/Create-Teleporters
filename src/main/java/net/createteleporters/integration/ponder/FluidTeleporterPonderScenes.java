package net.createteleporters.integration.ponder;

import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createteleporters.init.CreateteleportersModFluids;
import net.createteleporters.init.CreateteleportersModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

final class FluidTeleporterPonderScenes {
	private static final BlockPos TELEPORTER = new BlockPos(2, 1, 3);
	private static final BlockPos RECEIVER = TELEPORTER.east(3);
	private static final BlockPos WATER = TELEPORTER.west(2);
	private static final BlockPos FUEL = TELEPORTER.above(2);
	private static final BlockPos LEVER = TELEPORTER.north();

	static void transfer(SceneBuilder scene, SceneBuildingUtil util) {
		var builder = new CreateSceneBuilder(scene);
		builder.title("fluid_teleporter", "Sending Fluids to a Tank");
		builder.configureBasePlate(0, 0, 7);
		builder.scaleSceneView(0.83f);
		builder.showBasePlate();
		builder.idle(8);
		builder.world().showSection(util.select().position(RECEIVER), Direction.DOWN);
		builder.idle(14);

		var link = new ItemStack(CreateteleportersModItems.TP_LINK.get());
		var face = RECEIVER.getCenter().add(0, 0, -0.5);
		builder.overlay().showControls(face, Pointing.DOWN, 60).rightClick().whileSneaking().withItem(link);
		builder.overlay().showOutline(PonderPalette.GREEN, "target", util.select().position(RECEIVER), 85);
		builder.overlay().showText(85)
			.text("Sneak and right-click the receiving tank with a TP Link. Choose a face that accepts fluid.")
			.attachKeyFrame().pointAt(face);
		builder.idle(95);
		builder.overlay().showControls(face, Pointing.DOWN, 70).withItem(new ItemStack(CreateteleportersModItems.ADV_TPLINK.get()));
		builder.overlay().showText(110)
			.text("A TP Link uses the Item Teleporter range in the same dimension. An Advanced TP Link reaches any distance, even across dimensions.")
			.attachKeyFrame().pointAt(face);
		builder.idle(120);

		builder.world().showSection(util.select().position(TELEPORTER), Direction.DOWN);
		builder.idle(12);
		builder.overlay().showLine(PonderPalette.BLUE, face, TELEPORTER.getCenter(), 45);
		builder.overlay().showControls(TELEPORTER.getCenter().add(0, 0, -0.5), Pointing.UP, 50).rightClick().withItem(link);
		builder.overlay().showText(75)
			.text("Right-click the Fluid Teleporter with the saved link to install it.")
			.attachKeyFrame().pointAt(TELEPORTER.getCenter());
		builder.idle(85);

		var juice = CreateteleportersModFluids.QUANTUM_FLUID.get();
		builder.world().showSection(util.select().fromTo(2, 2, 3, 2, 3, 4), Direction.DOWN);
		fill(builder, FUEL, juice, 6000);
		builder.world().setKineticSpeed(util.select().fromTo(2, 2, 4, 2, 3, 4), -32);
		builder.world().setKineticSpeed(util.select().position(TELEPORTER.above()), 32);
		builder.idle(15);
		builder.overlay().showOutline(PonderPalette.BLUE, "fuel", util.select().fromTo(TELEPORTER.above(), FUEL), 80);
		builder.overlay().showText(80)
			.text("Pump Telejuice into the top. Each bucket delivered costs 100 mB of Telejuice.")
			.attachKeyFrame().pointAt(TELEPORTER.above().getCenter());
		builder.idle(90);

		builder.world().showSection(util.select().fromTo(0, 1, 3, 1, 1, 4), Direction.EAST);
		fill(builder, WATER, Fluids.WATER, 6500);
		builder.world().setKineticSpeed(util.select().fromTo(0, 1, 4, 1, 1, 4), -32);
		builder.world().setKineticSpeed(util.select().position(TELEPORTER.west()), 32);
		builder.idle(15);
		builder.overlay().showOutline(PonderPalette.GREEN, "cargo", util.select().fromTo(WATER, TELEPORTER.west()), 75);
		builder.overlay().showText(75)
			.text("Pump the fluid you want to send into any side or the bottom.")
			.attachKeyFrame().pointAt(TELEPORTER.west().getCenter());
		builder.idle(85);

		var lever = util.select().position(LEVER);
		builder.world().showSection(lever, Direction.DOWN);
		builder.idle(12);
		builder.overlay().showControls(LEVER.getCenter(), Pointing.UP, 40).rightClick();
		builder.world().toggleRedstonePower(lever);
		builder.effects().indicateRedstone(LEVER);
		builder.overlay().showText(105)
			.text("Keep the teleporter powered to send fluid. A full or unloaded destination pauses transfers without wasting fuel.")
			.attachKeyFrame().pointAt(LEVER.getCenter());
		for (int sent = 250; sent <= 5000; sent += 250) {
			fill(builder, WATER, Fluids.WATER, 6500 - sent);
			fill(builder, FUEL, juice, 6000 - sent / 10);
			fill(builder, RECEIVER, Fluids.WATER, sent);
			PonderTeleportEffects.itemTransfer(builder, new Vec3(2, 1, 3), RECEIVER.getCenter().add(0, 0.3, 0));
			builder.idle(5);
		}
		builder.world().toggleRedstonePower(lever);
		builder.effects().indicateSuccess(RECEIVER);
		builder.idle(20);
		builder.overlay().showControls(TELEPORTER.getCenter().add(0, 0, -0.5), Pointing.UP, 45).rightClick();
		builder.overlay().showText(95)
			.text("Right-click with an empty hand to check the tanks and transfer status. Sneak and right-click to retrieve the link.")
			.attachKeyFrame().pointAt(TELEPORTER.getCenter());
		builder.idle(50);
		builder.overlay().showControls(TELEPORTER.getCenter().add(0, 0, -0.5), Pointing.UP, 45).rightClick().whileSneaking();
		builder.idle(55);
	}

	private static void fill(CreateSceneBuilder builder, BlockPos pos, Fluid fluid, int amount) {
		builder.world().modifyBlockEntity(pos, FluidTankBlockEntity.class,
			tank -> tank.getTankInventory().setFluid(new FluidStack(fluid, amount)));
	}
}
