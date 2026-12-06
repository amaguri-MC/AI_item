package dev.pixelforge.render.mixin.client;

import dev.pixelforge.render.client.DrawnArmorRenderer;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 着た姿: equipment asset が oekaki:drawn_armor のときだけ、バニラの層テクスチャの代わりに
 * アイテムの ARMOR_SKIN から作った 128x64 の動的テクスチャで同じ模型（humanoid / humanoid_leggings）を描き、バニラ処理を止める。
 * 9 引数版の renderLayers はこの 11 引数版に委ねるので、こちらだけに入れる。
 */
@Mixin(EquipmentLayerRenderer.class)
public abstract class EquipmentLayerRendererMixin {
	@Inject(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",
		at = @At("HEAD"), cancellable = true)
	private <S> void oekaki$renderDrawnArmor(EquipmentClientInfo.LayerType layerType, ResourceKey<EquipmentAsset> asset, Model<? super S> model, S state,
			ItemStack stack, PoseStack poseStack, SubmitNodeCollector collector, int light, Identifier playerTexture, int outlineColor, int order, CallbackInfo ci) {
		if (DrawnArmorRenderer.render(layerType, asset, model, state, stack, poseStack, collector, light, outlineColor, order)) ci.cancel();
	}
}
