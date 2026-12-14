package net.createteleporters.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

public final class TrainPortalMixinPlugin implements IMixinConfigPlugin {
	public void onLoad(String mixinPackage) { }
	public String getRefMapperConfig() { return null; }
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		try {
			if ((mixinClassName.endsWith("SablePortalAssemblyMixin") || mixinClassName.endsWith("SablePortalRemovalMixin"))
					&& LoadingModList.get().getModFileById("immersive_portals_revamped") == null)
				return false;
			MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
			return true;
		} catch (ClassNotFoundException | java.io.IOException absent) {
			return false;
		}
	}
	public void acceptTargets(Set<String> mine, Set<String> others) { }
	public List<String> getMixins() { return null; }
	public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) { }
	public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) { }
}
