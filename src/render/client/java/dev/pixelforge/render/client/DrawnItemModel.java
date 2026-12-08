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
	private final ItemModel handSpecial;
	private final ItemModel fallback;

	/** special: インベントリ・地面・額縁用。handSpecial: 左右の手用（HELD_POSE を掛ける、契約 v6）。 */
	public DrawnItemModel(ItemModel special, ItemModel handSpecial, ItemModel fallback) {
		this.special = special; this.handSpecial = handSpecial; this.fallback = fallback;
	}

	/** 一人称・三人称の左右の手だけ true。 */
	static boolean isHand(ItemDisplayContext ctx) {
		return ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
			|| ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
	}

	@Override
	public void update(ItemStackRenderState state, ItemStack stack, ItemModelResolver resolver, ItemDisplayContext ctx, ClientLevel level, ItemOwner owner, int seed) {
		try {
			boolean hand = isHand(ctx);
			(hand ? handSpecial : special).update(state, stack, resolver, ctx, level, owner, seed);
			state.appendModelIdentityElement((hand ? DrawingSpecialRenderer.HAND : DrawingSpecialRenderer.INSTANCE).extractArgument(stack));
		} catch (RuntimeException e) {
			fallback.update(state, stack, resolver, ctx, level, owner, seed);
		}
	}
}
