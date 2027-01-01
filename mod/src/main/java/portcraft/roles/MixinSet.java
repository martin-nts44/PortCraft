package portcraft.roles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import portcraft.Platform;

/** Ajoute les mixins qui ne servent que parfois : selon la version de Minecraft et le chargeur de mods de ce jar, ou selon les autres mods présents. */
public final class MixinSet implements IMixinConfigPlugin {
	private static final String GAME = "portcraft.mixin";
	private static final List<String> OPTIONAL_GAME = List.of("ChunkRetryMixin", "PackRepositoryMixin");
	/** Les mixins qui visent un autre mod, d'après l'identifiant de ce mod. */
	private static final Map<String, List<String>> OTHER_MODS = Map.of(
			"armourers_workshop", List.of("ArmourersWorkshopMixin"),
			"cumulus_menus", List.of("CumulusMixin"),
			"e4mc", List.of("E4mcMixin"),
			"essential", List.of("EssentialMixin"),
			"fzzy_config", List.of("FzzyConfigMixin", "FzzyConfigRightsMixin"),
			"sable", List.of("SableHostMixin", "SableGuestMixin"),
			"skinrestorer", List.of("SkinRestorerMojangMixin", "SkinRestorerPlayerMixin"));
	private static final List<String> OPTIONAL_ROLES = List.of("ArmorStandMixin", "ItemFirstUseMixin", "MissingChannelMixin", "ModdedMenuMixin", "NautilusMixin", "SpearMixin", "WhitelistMixin");

	private String mixins;

	@Override
	public void onLoad(String mixinPackage) {
		mixins = mixinPackage;
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		boolean game = mixins.equals(GAME);
		List<String> wanted = new ArrayList<>(game ? OPTIONAL_GAME : OPTIONAL_ROLES);
		if (game) OTHER_MODS.forEach((mod, names) -> { if (Platform.isModLoaded(mod)) wanted.addAll(names); });
		wanted.removeIf(name -> MixinSet.class.getClassLoader().getResource(mixins.replace('.', '/') + "/" + name + ".class") == null);
		return wanted;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
