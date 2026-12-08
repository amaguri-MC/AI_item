package dev.pixelforge.item;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 描いたアイテム本体。種類ごとの動きは SPEC（ItemSpec）を見て分ける。
 * 部品で済む種類（近接・道具・食べ物・盾）は DrawnItemFactory が付ける部品が働き、ここでは追加の効果だけを足す。
 */
public class DrawnItem extends Item {
	public DrawnItem(Properties props) {
		super(props);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		ItemSpec spec = ItemEffects.specOf(stack);
		if (spec == null) return super.use(level, player, hand);
		switch (spec.kind()) {
			case RANGED, THROWABLE -> {
				if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
				if (level instanceof ServerLevel sl) shoot(sl, player, hand, stack, spec);
				return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
			}
			case CHARM -> {
				if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
				if (level instanceof ServerLevel sl) {
					ItemEffects.onCharmUse(sl, player, spec);
					sl.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f);
					player.getCooldowns().addCooldown(stack, Math.max(spec.cooldownTicks(), 100));
					stack.hurtAndBreak(1, player, hand);
				}
				return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
			}
			default -> {
				// FOOD（食べ始める）・SHIELD（構える）は部品に任せる。MELEE/TOOL は何もしない
				return super.use(level, player, hand);
			}
		}
	}

	private void shoot(ServerLevel sl, Player player, InteractionHand hand, ItemStack stack, ItemSpec spec) {
		boolean ranged = spec.kind() == ItemKind.RANGED;
		byte[] src = stack.get(OekakiComponents.DRAWING);
		ProjectileArt.Look look = ProjectileArt.look(spec, DrawnItemFactory.nameColor(Drawing.of(src)));
		// 投げ物は描いた絵のまま飛ぶ。弾は属性ごとの弾の絵（描いたアイテムに DRAWING_RGB を持たせて render の既存経路で描く）
		ItemStack visual;
		if (ranged) {
			int[] sprite = ProjectileArt.sprite(look);
			visual = new ItemStack(ItemMod.DRAWN_ITEM, 1);
			visual.set(OekakiComponents.DRAWING_RGB, sprite.clone());
			visual.set(OekakiComponents.DRAWING, Drawing.fromArgb(sprite.clone()).toBytes());
		} else {
			visual = stack.copyWithCount(1);
		}
		float speed = ranged ? 2.5f : 1.5f;
		float inaccuracy = ranged ? 0.5f : 1.0f;
		Projectile.spawnProjectileFromRotation((ServerLevel level, LivingEntity owner, ItemStack s) ->
			new DrawnProjectile(level, owner, s).withSpec(spec).withLook(look), sl, visual, player, 0.0f, speed, inaccuracy);
		double px = player.getX(), py = player.getY(), pz = player.getZ();
		if (!ranged) {
			sl.playSound(null, px, py, pz, SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.8f, 0.8f);
		} else switch (look.style()) {
			case FIRE -> sl.playSound(null, px, py, pz, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.6f, 1.2f);
			case FREEZE -> sl.playSound(null, px, py, pz, SoundEvents.POWDER_SNOW_HIT, SoundSource.PLAYERS, 1.0f, 1.4f);
			case LIGHTNING -> sl.playSound(null, px, py, pz, SoundEvents.TRIDENT_THUNDER, SoundSource.PLAYERS, 0.25f, 1.6f);
			default -> sl.playSound(null, px, py, pz, SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 0.8f, 1.3f);
		}
		int cd = ranged ? Math.max(spec.cooldownTicks(), 10) : Math.max(spec.cooldownTicks(), 4);
		player.getCooldowns().addCooldown(stack, cd);
		if (ranged) stack.hurtAndBreak(1, player, hand);
		else stack.consume(1, player);
	}

	@Override
	public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
		super.postHurtEnemy(stack, target, attacker);
		ItemSpec spec = ItemEffects.specOf(stack);
		if (spec != null && (spec.kind() == ItemKind.MELEE || spec.kind() == ItemKind.TOOL)) ItemEffects.onMeleeHit(attacker, target, spec);
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
		ItemSpec spec = ItemEffects.specOf(stack);
		ItemStack result = super.finishUsingItem(stack, level, user);
		if (spec != null && spec.kind() == ItemKind.FOOD && !level.isClientSide()) ItemEffects.onEaten(user, spec);
		return result;
	}
}
