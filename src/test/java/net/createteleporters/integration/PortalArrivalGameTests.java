package net.createteleporters.integration;

import net.createteleporters.block.entity.CustomPortalBaseBlockEntity;
import net.createteleporters.init.CreateteleportersModBlocks;
import net.createteleporters.init.CreateteleportersModFluids;
import net.createteleporters.init.CreateteleportersModItems;
import net.createteleporters.procedures.CustomPortalBaseOnTickUpdateProcedure;
import net.createteleporters.procedures.ScalablePortalCheckerProcedure;
import net.createteleporters.util.CustomPortalTeleportMode;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createteleporters")
@PrefixGameTestTemplate(false)
public final class PortalArrivalGameTests {
    @GameTest(template = "rift_test", batch = "ordinary_arrival")
    public static void ordinaryPortalUsesOutboundLink(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos a = helper.absolutePos(new BlockPos(28, 40, 28));
        BlockPos b = a.south(8);
        var first = frame(level, a, b);
        var second = frame(level, b, a);
        first.setItem(0, new ItemStack(CreateteleportersModItems.ADV_TPLINK.get()));
        Entity traveler = EntityType.PIG.create(level);
        traveler.setPos(Vec3.atBottomCenterOf(a.above()));
        level.addFreshEntity(traveler);
        try {
            traverse(helper, level, traveler, a, b);
            helper.assertTrue(first.getFluidTank().getFluidAmount() == 996, "Spend 4 mB at the sending portal");
            helper.assertTrue(second.getFluidTank().getFluidAmount() == 1000, "Receiving portal does not pay twice");
            tick(level, b);
            helper.assertTrue(traveler.blockPosition().equals(b.above()), "No immediate return through B");
            traveler.getPersistentData().remove("PortalTeleportCooldown");
            traverse(helper, level, traveler, b, a);
            helper.assertTrue(second.getFluidTank().getFluidAmount() == 996, "B still routes to A and pays once");
        } finally {
            traveler.discard();
            remove(level, a);
            remove(level, b);
        }
        helper.succeed();
    }

    static void traverse(GameTestHelper helper, ServerLevel level, Entity traveler, BlockPos from, BlockPos to) {
        for (int i = 0; i < 11; i++) tick(level, from);
        helper.assertTrue(traveler.position().distanceToSqr(Vec3.atBottomCenterOf(to.above())) < 1e-6, "Use linked base");
        helper.assertTrue(traveler.getPersistentData().getInt("PortalTeleportCooldown") == 20, "Apply arrival cooldown");
    }

    public static void tick(ServerLevel level, BlockPos pos) {
        CustomPortalBaseOnTickUpdateProcedure.execute(level, pos.getX(), pos.getY(), pos.getZ());
    }

    public static CustomPortalBaseBlockEntity frame(ServerLevel level, BlockPos pos, BlockPos link) {
        for (int x = -2; x <= 2; x++) for (int y = 0; y <= 4; y++) {
            level.setBlock(pos.offset(x, y, 0), (Math.abs(x) == 2 || y == 4
                ? CreateteleportersModBlocks.QUANTUM_CASING.get() : Blocks.AIR).defaultBlockState(), 2);
        }
        level.setBlock(pos, CreateteleportersModBlocks.CUSTOM_PORTAL_BASE.get().defaultBlockState(), 2);
        var base = (CustomPortalBaseBlockEntity) level.getBlockEntity(pos);
        base.getFluidTank().setFluid(new FluidStack(CreateteleportersModFluids.QUANTUM_FLUID.get(), 1000));
        var tag = base.getPersistentData();
        tag.putString(CustomPortalTeleportMode.TAG, CustomPortalTeleportMode.PORTAL_TO_PORTAL);
        tag.putBoolean("isLinked", true);
        tag.putString("linkedDim", level.dimension().location().toString());
        tag.putDouble("linkedX", link.getX());
        tag.putDouble("linkedY", link.getY());
        tag.putDouble("linkedZ", link.getZ());
        tag.putDouble("linkedYaw", 180);
        ScalablePortalCheckerProcedure.execute(level, pos.getX(), pos.getY(), pos.getZ());
        return base;
    }

    public static void remove(ServerLevel level, BlockPos pos) {
        CustomPortalBaseOnTickUpdateProcedure.releasePortalChunks(level, pos);
        ((CustomPortalBaseBlockEntity) level.getBlockEntity(pos)).clearContent();
        for (int x = -2; x <= 2; x++) for (int y = 0; y <= 4; y++)
            level.removeBlock(pos.offset(x, y, 0), false);
    }
}
