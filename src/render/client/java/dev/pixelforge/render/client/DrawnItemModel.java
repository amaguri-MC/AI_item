package dev.pixelforge.render.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 焼き上がった SpecialModelWrapper（DrawingSpecialRenderer 入り）を包み、
 * 絵ごとに GUI のアイテム画像キャッシュが分かれるよう、モデルの同一性に絵の Handle を足す。
 * 何か失敗したら土台モデル（「？」の PNG）で描く。
 */
public final class DrawnItemModel implements ItemModel {
	private final ItemModel special;
	private final ItemModel fallback;

	public DrawnItemModel(ItemModel special, ItemModel fallback) { this.special = special; this.fallback = fallback; }

	@Override
	public void update(ItemStackRenderState state, ItemStack stack, ItemModelResolver resolver, ItemDisplayContext ctx, ClientLevel level, ItemOwner owner, int seed) {
		try {
			special.update(state, stack, resolver, ctx, level, owner, seed);
			state.appendModelIdentityElement(DrawingSpecialRenderer.INSTANCE.extractArgument(stack));
		} catch (RuntimeException e) {
			fallback.update(state, stack, resolver, ctx, level, owner, seed);
		}
	}
}
