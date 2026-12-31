package net.createteleporters.integration.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.block.entity.QuantumDialerBlockEntity;
import net.createteleporters.init.CreateteleportersModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class QuantumDialerPonderScenes {
	private static final BlockPos CONTROLLER = new BlockPos(2, 1, 3);
	private static final BlockPos DIAL = CONTROLLER.north();
	private static final BlockPos LEVER = DIAL.north();
	private static final BlockPos DISPLAY = new BlockPos(3, 6, 3);
	private static final Vec3 FACE = new Vec3(2.5, 1.5, 2.65);

	static void selectDestination(SceneBuilder scene, SceneBuildingUtil util) {
		var builder = new CreateSceneBuilder(scene);
		builder.title("quantum_dialer", "Choosing a Portal Destination");
		builder.configureBasePlate(0, 0, 5);
		builder.scaleSceneView(0.75f);
		builder.setSceneOffsetY(-1.35f);
		setPortal(builder, util, false);
		builder.showBasePlate();
		builder.idle(8);
		builder.world().showSection(util.select().fromTo(0, 1, 3, 4, 5, 3), Direction.DOWN);
		builder.idle(20);
		builder.overlay().showControls(CONTROLLER.getCenter(), Pointing.DOWN, 50).rightClick();
		builder.overlay().showText(85)
			.text("Supply the controller with Telejuice and select Coordinates mode. Leave its link slot empty.")
			.attachKeyFrame().pointAt(CONTROLLER.getCenter()).placeNearTarget();
		builder.idle(95);

		builder.overlay().showControls(FACE, Pointing.UP, 55).rightClick().whileSneaking()
			.withItem(new ItemStack(CreateteleportersModItems.QUANTUM_DIALER.get()));
		builder.overlay().showText(75)
			.text("Sneak and place the Quantum Dialer on the front or back of the controller.")
			.attachKeyFrame().pointAt(FACE).placeNearTarget();
		builder.idle(15);
		builder.world().showSection(util.select().position(DIAL), Direction.SOUTH);
		builder.idle(70);

		var link = new ItemStack(CreateteleportersModItems.ADV_TPLINK.get());
		builder.overlay().showText(100)
			.text("Save each arrival spot on a separate Advanced TP Link. You can name the destinations later on the dial.")
			.attachKeyFrame().pointAt(new Vec3(4.5, 1, 0.5)).placeNearTarget();
		for (int x : new int[] {4, 0}) {
			builder.overlay().showOutline(PonderPalette.GREEN, "arrival", util.select().position(x, 0, 0), 45);
			builder.overlay().showControls(new Vec3(x + 0.5, 1, 0.5), Pointing.DOWN, 40).rightClick().withItem(link);
			builder.idle(55);
		}

		builder.overlay().showText(95)
			.text("Right-click the dial with each saved link. Each one takes the first free slot and becomes the selected destination.")
			.attachKeyFrame().pointAt(FACE).placeNearTarget();
		for (int slot = 1; slot <= 2; slot++) {
			builder.overlay().showControls(FACE, Pointing.UP, 35).rightClick().withItem(link);
			builder.idle(10);
			select(builder, util, slot);
			if (slot == 1) setPortal(builder, util, true);
			builder.effects().indicateSuccess(DIAL);
			builder.idle(42);
		}

		builder.world().showSection(util.select().position(DIAL.west()), Direction.SOUTH);
		builder.world().showSection(util.select().layer(6), Direction.DOWN);
		builder.world().setKineticSpeed(util.select().fromTo(0, 6, 3, 0, 6, 4), 32);
		builder.idle(15);
		builder.overlay().showText(95)
			.text("Attach a Display Link to the controller and choose Portal Destination to show the selected name on a Display Board.")
			.attachKeyFrame().pointAt(DIAL.west().getCenter()).placeNearTarget();
		builder.overlay().showLine(PonderPalette.BLUE, DIAL.west().getCenter(), DISPLAY.getCenter(), 45);
		showName(builder, "farm");
		builder.idle(105);

		builder.overlay().showControls(FACE, Pointing.UP, 45).rightClick();
		builder.overlay().showText(80)
			.text("Right-click empty-handed to cycle through saved destinations. The dial skips empty slots.")
			.attachKeyFrame().pointAt(FACE).placeNearTarget();
		builder.idle(15);
		select(builder, util, 1);
		showName(builder, "mine");
		PonderTeleportEffects.trail(builder, FACE, new Vec3(4.5, 1, 0.5));
		builder.idle(65);

		var lever = util.select().position(LEVER);
		builder.world().showSection(lever, Direction.DOWN);
		builder.idle(12);
		builder.overlay().showControls(LEVER.getCenter(), Pointing.UP, 35).rightClick();
		builder.world().toggleRedstonePower(lever);
		builder.effects().indicateRedstone(LEVER);
		select(builder, util, 15);
		setPortal(builder, util, false);
		builder.world().setDisplayBoardText(DISPLAY, 0, Component.translatable("createteleporters.display_source.no_destination"));
		builder.overlay().showText(100)
			.text("Signal strengths 1 to 15 lock the matching slot. This lever selects empty slot 15, closing the portal.")
			.attachKeyFrame().pointAt(LEVER.getCenter()).placeNearTarget();
		builder.idle(110);
		builder.world().toggleRedstonePower(lever);
		select(builder, util, 1);
		setPortal(builder, util, true);
		showName(builder, "mine");
		builder.overlay().showText(70)
			.text("Switch off the signal to restore your manual selection.")
			.attachKeyFrame().pointAt(FACE).placeNearTarget();
		builder.idle(80);

		builder.overlay().showControls(FACE, Pointing.UP, 50).rightClick().whileSneaking();
		builder.overlay().showText(100)
			.text("Sneak and right-click to move links between slots. Click a label to rename a destination or dial it.")
			.attachKeyFrame().pointAt(FACE).placeNearTarget();
		builder.idle(55);
		select(builder, util, 2);
		showName(builder, "farm");
		builder.idle(55);
	}

	private static void select(CreateSceneBuilder builder, SceneBuildingUtil util, int slot) {
		builder.world().modifyBlockEntityNBT(util.select().position(DIAL), QuantumDialerBlockEntity.class,
			tag -> tag.putInt("Selected", slot));
	}

	private static void showName(CreateSceneBuilder builder, String name) {
		builder.world().flashDisplayLink(DIAL.west());
		builder.world().setDisplayBoardText(DISPLAY, 0, Component.translatable("createteleporters.ponder.quantum_dialer." + name));
	}

	private static void setPortal(CreateSceneBuilder builder, SceneBuildingUtil util, boolean active) {
		var opening = util.select().fromTo(1, 2, 3, 3, 4, 3);
		if (active) builder.world().restoreBlocks(opening);
		else builder.world().setBlocks(opening, Blocks.AIR.defaultBlockState(), false);
		builder.world().modifyBlockEntity(CONTROLLER, CustomPortalBaseBlockEntity.class,
			base -> base.getPersistentData().putBoolean("portalVisualActive", active));
	}
}
