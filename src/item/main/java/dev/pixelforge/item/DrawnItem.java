package dev.pixelforge.item;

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
import net.minecraft.world.item.Items;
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
		// 投げ物は描いた絵のまま飛ぶ。弾は雪玉の見た目（絵つきの武器がそのまま飛ぶと変なので）
		ItemStack visual = ranged ? new ItemStack(Items.SNOWBALL) : stack.copyWithCount(1);
		float speed = ranged ? 2.5f : 1.5f;
		float inaccuracy = ranged ? 0.5f : 1.0f;
		Projectile.spawnProjectileFromRotation((ServerLevel level, LivingEntity owner, ItemStack s) ->
			new DrawnProjectile(level, owner, s).withSpec(spec), sl, visual, player, 0.0f, speed, inaccuracy);
		sl.playSound(null, player.getX(), player.getY(), player.getZ(),
			ranged ? SoundEvents.ARROW_SHOOT : SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.8f, ranged ? 1.3f : 0.8f);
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
