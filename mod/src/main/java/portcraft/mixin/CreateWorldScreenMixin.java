package portcraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import portcraft.client.MenuButtons;

@Mixin(CreateWorldScreen.class)
abstract class CreateWorldScreenMixin extends Screen {
	@Unique
	private static final int PORTCRAFT$GAP = 4;

	@Unique
	private AbstractWidget portcraft$map;

	private CreateWorldScreenMixin(Component title) {
		super(title);
	}

	/**
	 * Une ligne de plus au-dessus de « Créer » et « Annuler ». Le bas de l'écran grandit d'autant : le jeu y adapte lui-même le trait
	 * et la place des onglets, y compris ceux des autres mods. La ligne du jeu, rendue telle quelle, n'est pas modifiée.
	 */
	@WrapOperation(method = "init", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/layouts/HeaderAndFooterLayout;addToFooter(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
	private LayoutElement portcraft$addMapRow(HeaderAndFooterLayout layout, LayoutElement row, Operation<LayoutElement> original) {
		portcraft$map = MenuButtons.createWorld(this);
		if (portcraft$map == null) return original.call(layout, row);
		LinearLayout rows = LinearLayout.vertical().spacing(PORTCRAFT$GAP);
		rows.defaultCellSetting().alignHorizontallyCenter();
		rows.addChild(portcraft$map);
		rows.addChild(row);
		layout.setFooterHeight(layout.getFooterHeight() + portcraft$map.getHeight() + PORTCRAFT$GAP);
		original.call(layout, rows);
		return row;
	}

	/** Cet écran garde ses boutons : au retour de celui de la carte, init() n'est pas rappelé. Seul ceci l'est, et le choix a pu changer. */
	@Inject(method = "repositionElements", at = @At("HEAD"))
	private void portcraft$refreshMapButton(CallbackInfo info) {
		if (portcraft$map == null) return;
		AbstractWidget now = MenuButtons.createWorld(this);
		if (now != null) portcraft$map.setMessage(now.getMessage());
	}
}
