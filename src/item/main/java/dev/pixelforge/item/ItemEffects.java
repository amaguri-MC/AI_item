package dev.pixelforge.item;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.Effect;
import dev.pixelforge.core.EffectType;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * 効果 18 種の実装（CONTRACT「効果の意味」）。一覧は tools/item/effects.md。
 * 自分への効果 = SPEED JUMP NIGHT_VISION WATER_BREATHING LUCK REGEN RESISTANCE MINING HEAL（と CHARM/FOOD の GLOW LEVITATE）
 * 相手への効果 = FIRE FREEZE POISON LIGHTNING KNOCKBACK EXPLOSION LIFESTEAL（と GLOW LEVITATE）
 */
public final class ItemEffects {
	/** 効果が付く場面。 */
	enum Mode { HELD, HELD_TOOL, HELD_CHARM, THROWN, FOOD }

	public static final int HELD_TICKS = 40;          // 持っている間: 短く付け直す
	public static final int NIGHT_VISION_TICKS = 240; // 暗視は 200tick 未満だと点滅するので長め（外したら自分で消す）
	public static final int FOOD_TICKS = 30 * 20;     // 食べたとき 30 秒
	public static final int THROWN_TICKS = 10 * 20;   // 投げて当たった相手に 10 秒
	public static final int LIGHTNING_COOLDOWN = 5 * 20;
	public static final int HEAL_COOLDOWN = 5 * 20;
	public static final double CHARM_RADIUS = 4.0;

	private static final Map<UUID, Integer> LIGHTNING_AT = new HashMap<>();
	private static final Map<UUID, Integer> HEAL_AT = new HashMap<>();
	private static final Set<UUID> NIGHT_VISION_GRANTED = new HashSet<>();
	private static boolean inShieldHook = false;
	private static final net.minecraft.world.entity.EquipmentSlot[] ARMOR_SLOTS = {
		net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
		net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET };

	private ItemEffects() {}

	// ---- 読み出し
	public static ItemSpec specOf(ItemStack stack) {
		if (stack == null || stack.isEmpty() || stack.getItem() != ItemMod.DRAWN_ITEM) return null;
		return stack.get(OekakiComponents.SPEC);
	}

	public static int power(ItemSpec spec, EffectType type) {
		int p = 0;
		for (Effect e : spec.effects()) if (e.type() == type) p = Math.max(p, e.power());
		return p;
	}

	private static boolean holdsKind(ItemKind k) {
		return k == ItemKind.MELEE || k == ItemKind.TOOL || k == ItemKind.RANGED || k == ItemKind.SHIELD || k == ItemKind.CHARM;
	}

	private static MobEffectInstance inst(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> e, int ticks, int amp, boolean held) {
		// 持っている間の分は目立たせない（粒子なし・アイコンあり）
		return held ? new MobEffectInstance(e, ticks, amp, true, false, true) : new MobEffectInstance(e, ticks, amp);
	}

	/** 「自分への効果」を 1 つ MobEffect にする。該当しなければ null。REGEN の HELD は手動回復なので null。 */
	static MobEffectInstance selfEffect(Effect e, Mode mode, int ticks) {
		int amp = e.power() - 1;
		boolean held = mode == Mode.HELD || mode == Mode.HELD_TOOL || mode == Mode.HELD_CHARM;
		return switch (e.type()) {
			case SPEED -> inst(MobEffects.SPEED, ticks, amp, held);
			case JUMP -> inst(MobEffects.JUMP_BOOST, ticks, amp, held);
			case NIGHT_VISION -> inst(MobEffects.NIGHT_VISION, Math.max(ticks, NIGHT_VISION_TICKS), 0, held);
			case WATER_BREATHING -> inst(MobEffects.WATER_BREATHING, ticks, 0, held);
			case LUCK -> inst(MobEffects.LUCK, ticks, amp, held);
			case RESISTANCE -> inst(MobEffects.RESISTANCE, ticks, amp, held);
			case REGEN -> held ? null : inst(MobEffects.REGENERATION, ticks, amp, false);
			case MINING -> mode == Mode.HELD_TOOL ? null : inst(MobEffects.HASTE, ticks, amp, held);
			case GLOW -> (mode == Mode.HELD_CHARM || mode == Mode.FOOD) ? inst(MobEffects.GLOWING, ticks, 0, held) : null;
			case LEVITATE -> (mode == Mode.HELD_CHARM || mode == Mode.FOOD) ? inst(MobEffects.SLOW_FALLING, ticks, 0, held) : null;
			case FIRE -> mode == Mode.FOOD ? inst(MobEffects.FIRE_RESISTANCE, ticks, 0, false) : null;
			default -> null;
		};
	}

	/** 自分への効果をまとめて付ける（相手に付けるときは THROWN）。 */
	static void applySelfEffects(LivingEntity who, ItemSpec spec, Mode mode, int ticks) {
		for (Effect e : spec.effects()) {
			MobEffectInstance m = selfEffect(e, mode, ticks);
			if (m != null) who.addEffect(m);
		}
	}

	// ---- 持っている間（20tick ごと）
	public static void tick(MinecraftServer server) {
		int t = server.getTickCount();
		if (t % 20 != 0) return;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) tickPlayer(p);
		if (t % 1200 == 0) {
			LIGHTNING_AT.values().removeIf(at -> t - at > 1200);
			HEAL_AT.values().removeIf(at -> t - at > 1200);
		}
	}

	private static void tickPlayer(ServerPlayer p) {
		boolean nightVision = false;
		List<ItemStack> stacks = new java.util.ArrayList<>(List.of(p.getMainHandItem(), p.getOffhandItem()));
		for (net.minecraft.world.entity.EquipmentSlot slot : ARMOR_SLOTS) stacks.add(p.getItemBySlot(slot)); // 防具は着ている間
		for (int si = 0; si < stacks.size(); si++) {
			ItemStack stack = stacks.get(si);
			ItemSpec spec = specOf(stack);
			if (spec == null) continue;
			boolean inHand = si < 2;
			// 手: 従来の持つ道具だけ（防具を手に持っても効かない）／防具スロット: 防具だけ
			if (inHand ? !holdsKind(spec.kind()) || spec.kind() == ItemKind.ARMOR : spec.kind() != ItemKind.ARMOR) continue;
			Mode mode = spec.kind() == ItemKind.TOOL ? Mode.HELD_TOOL : (spec.kind() == ItemKind.CHARM || spec.kind() == ItemKind.ARMOR) ? Mode.HELD_CHARM : Mode.HELD;
			applySelfEffects(p, spec, mode, HELD_TICKS);
			if (power(spec, EffectType.NIGHT_VISION) > 0) nightVision = true;
			int regen = power(spec, EffectType.REGEN); // 20tick ごとの付け直しだと再生の周期に合わないので、直接回復する
			if (regen > 0 && p.getHealth() < p.getMaxHealth()) p.heal(0.4f * (1 << (regen - 1)));
		}
		UUID id = p.getUUID();
		if (nightVision) {
			NIGHT_VISION_GRANTED.add(id);
		} else if (NIGHT_VISION_GRANTED.remove(id)) {
			MobEffectInstance cur = p.getEffect(MobEffects.NIGHT_VISION);
			if (cur != null && cur.isAmbient()) p.removeEffect(MobEffects.NIGHT_VISION);
		}
	}

	// ---- 相手への効果
	/** FIRE FREEZE POISON LIGHTNING KNOCKBACK GLOW LEVITATE。お守りの GLOW/LEVITATE は自分向けなので除く。 */
	static void applyTargetEffects(ServerLevel sl, LivingEntity owner, LivingEntity target, ItemSpec spec, boolean charm) {
		for (Effect e : spec.effects()) {
			int p = e.power();
			switch (e.type()) {
				case FIRE -> target.igniteForSeconds(2.0f * p);
				case FREEZE -> {
					target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, p - 1));
					target.setTicksFrozen(Math.max(target.getTicksFrozen(), target.getTicksRequiredToFreeze()));
				}
				case POISON -> target.addEffect(new MobEffectInstance(MobEffects.POISON, (3 + p) * 20, p - 1));
				case LIGHTNING -> lightning(sl, owner, target, p);
				case KNOCKBACK -> knockback(owner, target, p);
				case GLOW -> { if (!charm) target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0)); }
				case LEVITATE -> { if (!charm) target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 20 * p, 0)); }
				default -> {}
			}
		}
	}

	/** 命中時 10p% で落雷（持ち主ごとにクールダウン 5 秒）。持ち主は巻き込まない。 */
	static void lightning(ServerLevel sl, LivingEntity owner, LivingEntity target, int power) {
		if (sl.getRandom().nextFloat() >= 0.10f * power) return;
		int now = sl.getServer().getTickCount();
		UUID key = owner != null ? owner.getUUID() : target.getUUID();
		Integer last = LIGHTNING_AT.get(key);
		if (last != null && now - last < LIGHTNING_COOLDOWN) return;
		LIGHTNING_AT.put(key, now);
		LightningBolt bolt = net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT.create(sl, EntitySpawnReason.TRIGGERED);
		if (bolt != null) {
			bolt.snapTo(target.position());
			bolt.setVisualOnly(true); // 見た目と音だけ。ダメージは下で持ち主を除いて自前で与える
			sl.addFreshEntity(bolt);
		}
		for (LivingEntity v : sl.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(3.0, 3.0, 3.0))) {
			if (v == owner) continue;
			v.hurtServer(sl, sl.damageSources().lightningBolt(), 4.0f + 2.0f * power);
			v.igniteForSeconds(3.0f);
		}
	}

	/** 追加ノックバック p（持ち主から遠ざける向き）。 */
	static void knockback(LivingEntity owner, LivingEntity target, int power) {
		Vec3 d = owner != null ? target.position().subtract(owner.position()) : target.getLookAngle();
		double hx = d.x, hz = d.z;
		double len = Math.sqrt(hx * hx + hz * hz);
		if (len < 1.0e-4) { hx = 0; hz = 1; len = 1; }
		double k = 0.5 * power;
		target.push(hx / len * k, 0.1 + 0.05 * power, hz / len * k);
		target.hurtMarked = true;
	}

	/** 命中点で小爆発。強さ 0.5+0.5p。地形は壊さず、持ち主にはダメージも与えない。 */
	static void explode(ServerLevel sl, LivingEntity owner, ItemSpec spec, Vec3 at) {
		int p = power(spec, EffectType.EXPLOSION);
		if (p <= 0) return;
		float strength = 0.5f + 0.5f * p;
		double radius = 2.0 + strength;
		float damage = 3.0f * strength;
		for (LivingEntity v : sl.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(at, at).inflate(radius))) {
			if (v == owner) continue;
			double dist = v.position().add(0, v.getBbHeight() * 0.5, 0).distanceTo(at);
			if (dist > radius) continue;
			float scaled = (float) (damage * (1.0 - dist / radius * 0.7));
			v.hurtServer(sl, sl.damageSources().explosion(owner, owner), scaled);
		}
		// 地形は壊さない: Level#explode は使わず、見た目と音だけ出す
		sl.sendParticles(p >= 3 ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, at.x, at.y, at.z, p >= 3 ? 1 : 2 * p, 0.3, 0.3, 0.3, 0.0);
		sl.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.8f, 1.0f);
	}

	/** LIFESTEAL: 与えたダメージの 10p% を持ち主が回復。 */
	static void lifesteal(LivingEntity owner, ItemSpec spec, float dealt) {
		int p = power(spec, EffectType.LIFESTEAL);
		if (p <= 0 || owner == null || dealt <= 0) return;
		owner.heal(dealt * 0.10f * p);
	}

	/** HEAL（使う・食べる以外の場面）: 命中・射撃・防御のたびに p ハート。5 秒に 1 回まで。 */
	static void healOnAction(MinecraftServer server, LivingEntity owner, ItemSpec spec) {
		int p = power(spec, EffectType.HEAL);
		if (p <= 0 || owner == null) return;
		int now = server.getTickCount();
		Integer last = HEAL_AT.get(owner.getUUID());
		if (last != null && now - last < HEAL_COOLDOWN) return;
		HEAL_AT.put(owner.getUUID(), now);
		owner.heal(2.0f * p);
	}

	/** HEAL（使う・食べる）: 2p ハート = 4p HP。 */
	static void healFull(LivingEntity who, ItemSpec spec) {
		int p = power(spec, EffectType.HEAL);
		if (p > 0) who.heal(4.0f * p);
	}

	// ---- 場面ごとの入口
	/** 近接（MELEE/TOOL）で当てたとき。 */
	public static void onMeleeHit(LivingEntity attacker, LivingEntity target, ItemSpec spec) {
		if (!(attacker.level() instanceof ServerLevel sl)) return;
		applyTargetEffects(sl, attacker, target, spec, false);
		explode(sl, attacker, spec, target.position().add(0, target.getBbHeight() * 0.5, 0));
		lifesteal(attacker, spec, Math.max(spec.damage(), 1));
		healOnAction(sl.getServer(), attacker, spec);
	}

	/** 弾（RANGED）が当たったとき。dealt = 実際に与えたダメージ。 */
	public static void onRangedHit(ServerLevel sl, LivingEntity owner, LivingEntity target, ItemSpec spec, float dealt) {
		applyTargetEffects(sl, owner, target, spec, false);
		lifesteal(owner, spec, dealt);
		healOnAction(sl.getServer(), owner, spec);
	}

	/** 投げたもの（THROWABLE）が当たったとき: 相手効果と、自分向けの効果が当てた相手にかかる。 */
	public static void onThrownHit(ServerLevel sl, LivingEntity owner, LivingEntity target, ItemSpec spec, float dealt) {
		applyTargetEffects(sl, owner, target, spec, false);
		applySelfEffects(target, spec, Mode.THROWN, THROWN_TICKS);
		healFull(target, spec);
		lifesteal(owner, spec, dealt);
	}

	/** 食べたとき（FOOD）。 */
	public static void onEaten(LivingEntity eater, ItemSpec spec) {
		applySelfEffects(eater, spec, Mode.FOOD, FOOD_TICKS);
		healFull(eater, spec);
	}

	/** お守り（CHARM）を右クリックしたとき。 */
	public static void onCharmUse(ServerLevel sl, LivingEntity user, ItemSpec spec) {
		healFull(user, spec);
		double r = CHARM_RADIUS;
		List<LivingEntity> foes = sl.getEntitiesOfClass(LivingEntity.class, user.getBoundingBox().inflate(r),
			v -> v != user && v.isAlive() && v instanceof Enemy && v.distanceToSqr(user) <= r * r);
		for (LivingEntity v : foes) {
			float dealt = 0;
			if (spec.damage() > 0) {
				dealt = spec.damage();
				v.hurtServer(sl, sl.damageSources().indirectMagic(user, user), dealt);
			}
			applyTargetEffects(sl, user, v, spec, true);
			explode(sl, user, spec, v.position().add(0, v.getBbHeight() * 0.5, 0));
			lifesteal(user, spec, dealt);
		}
		sl.sendParticles(ParticleTypes.POOF, user.getX(), user.getY() + 1.0, user.getZ(), 12, 0.6, 0.4, 0.6, 0.02);
	}

	/** 盾で防いだとき（Fabric の AFTER_DAMAGE から）。防いだ相手に相手効果、ダメージ値があれば反撃。 */
	public static void onShieldBlocked(ServerPlayer player, DamageSource source, float baseDamage) {
		if (inShieldHook || !(player.level() instanceof ServerLevel sl)) return;
		ItemStack shield = player.getItemBlockingWith();
		if (shield == null) shield = player.getUseItem();
		ItemSpec spec = specOf(shield);
		if (spec == null || spec.kind() != ItemKind.SHIELD) return;
		inShieldHook = true;
		try {
			Entity src = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
			if (src instanceof LivingEntity attacker && attacker != player) {
				float dealt = 0;
				if (spec.damage() > 0 && attacker.distanceToSqr(player) <= 36.0) {
					dealt = spec.damage();
					attacker.hurtServer(sl, sl.damageSources().thorns(player), dealt);
				}
				applyTargetEffects(sl, player, attacker, spec, false);
				explode(sl, player, spec, attacker.position().add(0, attacker.getBbHeight() * 0.5, 0));
				lifesteal(player, spec, dealt);
			}
			healOnAction(sl.getServer(), player, spec);
		} finally {
			inShieldHook = false;
		}
	}

	/** 防具を着ているときに殴られたら、攻撃者へ相手効果（反撃）。持ち主が攻撃者を巻き込む爆発は持ち主を除く。 */
	public static void onWearerHurt(ServerPlayer player, DamageSource source) {
		if (inShieldHook || !(player.level() instanceof ServerLevel sl)) return;
		Entity src = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
		if (!(src instanceof LivingEntity attacker) || attacker == player) return;
		inShieldHook = true;
		try {
			for (net.minecraft.world.entity.EquipmentSlot slot : ARMOR_SLOTS) {
				ItemSpec spec = specOf(player.getItemBySlot(slot));
				if (spec == null || spec.kind() != ItemKind.ARMOR) continue;
				applyTargetEffects(sl, player, attacker, spec, true);
				explode(sl, player, spec, attacker.position().add(0, attacker.getBbHeight() * 0.5, 0));
			}
		} finally {
			inShieldHook = false;
		}
	}
}
