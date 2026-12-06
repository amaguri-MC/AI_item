package dev.pixelforge.render.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.pixelforge.common.Oekaki;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.ArmorSkin;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;

/** 描いた防具の着た姿（EquipmentLayerRendererMixin から呼ぶ）。 */
public final class DrawnArmorRenderer {
	private DrawnArmorRenderer() {}

	/** item 担当が equippable に入れる asset id。 */
	public static final Identifier ASSET_ID = Oekaki.id("drawn_armor");

	/**
	 * oekaki:drawn_armor なら自分で描いて true（バニラ処理を止める）。それ以外は false。
	 * HEAD/CHEST/FEET は humanoid 層、LEGS は humanoid_leggings 層の模型が渡される（HumanoidArmorLayer が部位で選ぶ）。
	 * 絵が無い・壊れている・テクスチャが作れないときは何も描かずに true（透明。紫黒の欠けテクスチャを出さない）。
	 * それ以外の層（子ども用など UV が違うもの）はバニラに任せる（asset JSON に層が無いので何も出ない）。
	 */
	public static <S> boolean render(EquipmentClientInfo.LayerType layerType, ResourceKey<EquipmentAsset> asset, Model<? super S> model, S state,
			ItemStack stack, PoseStack poseStack, SubmitNodeCollector collector, int light, int outlineColor, int order) {
		if (asset == null || !ASSET_ID.equals(asset.identifier())) return false;
		if (layerType != EquipmentClientInfo.LayerType.HUMANOID && layerType != EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS) return false;
		try {
			ArmorSkin skin = stack == null ? null : stack.get(OekakiComponents.ARMOR_SKIN);
			Identifier tex = DrawingTextures.get(skin);
			if (tex == null) return true;
			collector.order(order).submitModel(model, state, poseStack, RenderTypes.armorCutoutNoCull(tex), light, OverlayTexture.NO_OVERLAY, -1, null, outlineColor, null);
			if (stack.hasFoil())
				collector.order(order + 1).submitModel(model, state, poseStack, RenderTypes.armorEntityGlint(), light, OverlayTexture.NO_OVERLAY, -1, null, outlineColor, null);
		} catch (RuntimeException e) {
			// 落とさない（何も描かない）
		}
		return true;
	}
}
