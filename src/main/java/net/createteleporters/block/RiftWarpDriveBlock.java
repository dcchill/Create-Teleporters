package net.createteleporters.block;

import java.util.List;
import net.createteleporters.rift.RiftSettings;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;

/** The assembled carriage owns the fuel and movement. This block is a passive upgrade. */
public final class RiftWarpDriveBlock extends Block {
	public RiftWarpDriveBlock() {
		super(Properties.of().strength(2, 19).sound(SoundType.COPPER).requiresCorrectToolForDrops()
			.noOcclusion().lightLevel(state -> 9));
	}

	@Override
	public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
		lines.add(Component.translatable("block.createteleporters.rift_warp_drive.use").withStyle(ChatFormatting.GRAY));
		lines.add(Component.translatable("block.createteleporters.rift_warp_drive.cost", RiftSettings.costPerCarriage())
			.withStyle(ChatFormatting.LIGHT_PURPLE));
	}
}
