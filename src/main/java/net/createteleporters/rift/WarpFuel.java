package net.createteleporters.rift;

import com.simibubi.create.content.trains.entity.Train;
import java.util.ArrayList;
import java.util.List;
import net.createteleporters.CreateteleportersMod;
import net.createteleporters.init.CreateteleportersModFluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*;

final class WarpFuel {
	private record Draw(IFluidHandler tanks, FluidStack stack) {}
	private final List<Draw> draws = new ArrayList<>();
	private final List<Draw> paid = new ArrayList<>();

	static WarpFuel simulate(Train train, int cost) {
		var plan = new WarpFuel();
		if (cost <= 0) return null;
		for (var carriage : train.carriages) {
			if (carriage.storage == null) continue;
			var tanks = carriage.storage.getFluids();
			if (tanks == null) continue;
			for (var type : List.of(CreateteleportersModFluids.QUANTUM_FLUID, CreateteleportersModFluids.FLOWING_QUANTUM_FLUID)) {
				FluidStack request = new FluidStack(type.get(), cost);
				FluidStack available = tanks.drain(request, SIMULATE);
				if (available.isEmpty() || !FluidStack.isSameFluidSameComponents(request, available)) continue;
				plan.draws.add(new Draw(tanks, available.copy()));
				cost -= available.getAmount();
				if (cost == 0) return plan;
			}
		}
		return null;
	}

	boolean pay() {
		if (!paid.isEmpty()) return false;
		for (var draw : draws) {
			var taken = draw.tanks.drain(draw.stack.copy(), EXECUTE);
			if (!taken.isEmpty()) paid.add(new Draw(draw.tanks, taken.copy()));
			if (taken.getAmount() != draw.stack.getAmount() || !FluidStack.isSameFluidSameComponents(taken, draw.stack)) {
				refund();
				return false;
			}
		}
		return true;
	}

	void refund() {
		for (var draw : paid.reversed())
			if (draw.tanks.fill(draw.stack.copy(), EXECUTE) != draw.stack.getAmount())
				CreateteleportersMod.LOGGER.error("A mounted tank refused a warp refund of {}", draw.stack);
		paid.clear();
	}
}
