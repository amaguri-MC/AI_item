package dev.pixelforge.pet;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.Effect;
import dev.pixelforge.core.EffectType;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.UUID;

/**
 * 描いたペット（契約 v8）。生き物ではない Entity。当たり判定なし・押されない・保存しない。
 * 同期データ: 持ち主 UUID（文字列）と表示用の ItemStack（DRAWING_RGB / DRAWING / PET_FLY / SPEC を持つ PET アイテムのコピー）。
 * 位置はサーバーが毎 tick 決めて送り、クライアントは InterpolationHandler で補間する。
 * 原点 = 板（0.6 ブロック四方）の下端中央。
 */
public class DrawnPetEntity extends Entity {
	private static final EntityDataAccessor<ItemStack> DATA_ITEM = SynchedEntityData.defineId(DrawnPetEntity.class, EntityDataSerializers.ITEM_STACK);
	private static final EntityDataAccessor<String> DATA_OWNER = SynchedEntityData.defineId(DrawnPetEntity.class, EntityDataSerializers.STRING);

	/** 板の大きさ（ブロック）。 */
	public static final float SIZE = 0.6F;
	/** これ以上離れたら瞬間移動。 */
	private static final double TELEPORT_DIST = 12.0;
	/** つつく間隔（3 秒）・届く距離・「持ち主が殴った相手」とみなす時間（5 秒）。 */
	private static final int PECK_INTERVAL = 60, RECENT_HIT_TICKS = 100;
	private static final double PECK_RANGE = 6.0;
	/** つつく動き（tick ごとの寄り具合 0..1）。PECK_HIT 番目で当たる。 */
	private static final double[] LUNGE = {0.35, 0.7, 0.9, 0.9, 0.6, 0.3, 0.1};
	private static final int PECK_HIT = 2;
	/** 相手の無敵時間がこれより長い間はつつかない（無敵時間には触らない）。 */
	private static final int MAX_TARGET_INVULNERABLE = 10;
	/** バフ: 毎秒付け直し・効果時間 3 秒。暗視だけは 10 秒未満で画面が点滅するので 11 秒。 */
	private static final int BUFF_TICKS = 60, NIGHT_VISION_TICKS = 220, REGEN_INTERVAL = 200;

	private final InterpolationHandler interpolation = new InterpolationHandler(this, 3);

	// サーバーだけで使う動きの状態
	private Vec3 base;            // 跳ね・ふわふわを除いた位置
	private double hopPhase;
	private int lungeTick = -1;
	private LivingEntity lungeTarget;
	private int regenTimer;

	/** クライアント: 最後に向いていた左右（1=そのまま、-1=反転）。描画器が更新する。 */
	public float clientFacing = 1F;

	public DrawnPetEntity(EntityType<?> type, Level level) {
		super(type, level);
		this.noPhysics = true;
		this.setNoGravity(true);
	}

	// ---------------------------------------------------------------- 同期データ
	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(DATA_ITEM, ItemStack.EMPTY);
		builder.define(DATA_OWNER, "");
	}

	public ItemStack getItem() { return this.getEntityData().get(DATA_ITEM); }

	public void setItem(ItemStack stack) { this.getEntityData().set(DATA_ITEM, stack.copyWithCount(1)); }

	public UUID getOwnerId() {
		String s = this.getEntityData().get(DATA_OWNER);
		if (s == null || s.isEmpty()) return null;
		try { return UUID.fromString(s); } catch (IllegalArgumentException e) { return null; }
	}

	public void setOwnerId(UUID id) { this.getEntityData().set(DATA_OWNER, id == null ? "" : id.toString()); }

	public boolean isFlying() {
		Boolean f = this.getItem().get(OekakiComponents.PET_FLY);
		return f != null && f;
	}

	public ItemSpec getSpec() {
		ItemSpec s = this.getItem().get(OekakiComponents.SPEC);
		return s != null && s.kind() == ItemKind.PET ? s : null;
	}

	// ---------------------------------------------------------------- 基本設定（触れない・壊れない・保存しない）
	@Override protected void readAdditionalSaveData(ValueInput input) {}
	@Override protected void addAdditionalSaveData(ValueOutput output) {}
	@Override public boolean shouldBeSaved() { return false; }
	@Override public boolean isPickable() { return false; }
	@Override public boolean isPushable() { return false; }
	@Override public boolean canBeCollidedWith(Entity other) { return false; }
	@Override public boolean canBeHitByProjectile() { return false; }
	@Override public boolean isAttackable() { return false; }
	@Override public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }
	@Override public void push(Entity entity) {}
	@Override public void push(double x, double y, double z) {}
	@Override public boolean isIgnoringBlockTriggers() { return true; }
	@Override public boolean dampensVibrations() { return true; }
	@Override public boolean displayFireAnimation() { return false; }
	@Override public InterpolationHandler getInterpolation() { return this.interpolation; }

	@Override
	public Component getName() {
		ItemStack st = this.getItem();
		return st.isEmpty() ? super.getName() : st.getHoverName();
	}

	// ---------------------------------------------------------------- 毎 tick
	@Override
	public void tick() {
		super.tick();
		if (this.level().isClientSide()) {
			if (this.isInterpolating()) this.interpolation.interpolate();
			return;
		}
		if (!(this.level() instanceof ServerLevel sl)) return;
		UUID id = this.getOwnerId();
		Player p = id == null ? null : sl.getPlayerByUUID(id);
		if (!(p instanceof ServerPlayer owner) || !owner.isAlive() || owner.level() != sl || this.getSpec() == null) {
			this.discard(); // 持ち主がいない（/summon やリロードの残り）は消す。PetMod が必要なら出し直す
			return;
		}
		this.follow(sl, owner);
		ItemSpec spec = this.getSpec();
		if (spec.effects().isEmpty()) this.tickAttack(sl, owner);
		else this.tickBuff(owner, spec);
	}

	/** 出した直後の位置（持ち主の横）。 */
	public void placeNear(ServerPlayer owner) {
		Vec3 t = this.targetFor(owner);
		this.base = t;
		this.snapTo(t.x, t.y, t.z, owner.getYRot(), 0F);
	}

	// ---------------------------------------------------------------- 追従
	private void follow(ServerLevel sl, ServerPlayer owner) {
		Vec3 target = this.targetFor(owner);
		if (this.base == null || this.base.distanceToSqr(owner.position()) > TELEPORT_DIST * TELEPORT_DIST
			|| this.position().distanceToSqr(owner.position()) > TELEPORT_DIST * TELEPORT_DIST) {
			this.base = target; // 離れすぎ → 瞬間移動
			this.lungeTick = -1;
			this.setPos(target.x, target.y, target.z);
			this.setYRot(owner.getYRot());
			return;
		}
		Vec3 prev = this.base;
		boolean fly = this.isFlying();
		double k = 0.3, ky = fly ? 0.25 : 0.5;
		this.base = new Vec3(prev.x + (target.x - prev.x) * k, prev.y + (target.y - prev.y) * ky, prev.z + (target.z - prev.z) * k);
		double hs = Math.hypot(this.base.x - prev.x, this.base.z - prev.z);

		double x = this.base.x, y = this.base.y, z = this.base.z;
		if (fly) {
			y += Math.sin(this.tickCount * 0.08) * 0.1; // ゆっくり上下にふわふわ
		} else if (hs > 0.02 || this.hopPhase > 0) {
			// 動いている間は小さく跳ねる。止まったら今の跳ねが着地するまで続けて 0 に戻す
			this.hopPhase += 0.55;
			if (this.hopPhase >= Math.PI) this.hopPhase = hs > 0.02 ? this.hopPhase - Math.PI : 0;
			y += Math.sin(this.hopPhase) * 0.18;
		}

		// つつく: 相手の近くへ一瞬寄って戻る
		if (this.lungeTick >= 0) {
			LivingEntity t = this.lungeTarget;
			if (t == null || !t.isAlive() || t.level() != sl) {
				this.lungeTick = -1;
			} else {
				Vec3 c = t.position().add(0, t.getBbHeight() * 0.5 - SIZE * 0.5, 0);
				double f = LUNGE[this.lungeTick];
				x += (c.x - x) * f; y += (c.y - y) * f; z += (c.z - z) * f;
				if (this.lungeTick == PECK_HIT) this.peck(sl, owner, t);
				if (++this.lungeTick >= LUNGE.length) { this.lungeTick = -1; this.lungeTarget = null; }
			}
		}
		this.setPos(x, y, z);
		this.setYRot(owner.getYRot());
	}

	/** 持ち主の向き（頭の向き）に合わせた目標位置。浮く=右肩の少し上・外側 0.7、歩く=足元の右〜少し後ろで地面に沿う。 */
	private Vec3 targetFor(ServerPlayer owner) {
		double yaw = Math.toRadians(owner.getYRot());
		double rx = -Math.cos(yaw), rz = -Math.sin(yaw);   // 右手
		double bx = Math.sin(yaw), bz = -Math.cos(yaw);    // 後ろ
		Vec3 o = owner.position();
		if (this.isFlying()) {
			double cy = o.y + owner.getBbHeight() * 0.88;   // 板の中心 ≒ 頭の横、肩より少し上
			return new Vec3(o.x + rx * 0.7, cy - SIZE * 0.5, o.z + rz * 0.7);
		}
		double x = o.x + rx * 0.8 + bx * 0.5, z = o.z + rz * 0.8 + bz * 0.5;
		return new Vec3(x, this.groundY(x, o.y, z), z);
	}

	/** (x, z) の列で持ち主の足元付近から下へ固いブロックを探し、その上面の高さ。無ければ持ち主の足の高さ。 */
	private double groundY(double x, double footY, double z) {
		Level lv = this.level();
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
		int top = (int) Math.floor(footY + 1.0);
		for (int y = top; y >= top - 6; y--) {
			BlockPos pos = new BlockPos(bx, y, bz);
			BlockState st = lv.getBlockState(pos);
			VoxelShape sh = st.getCollisionShape(lv, pos);
			if (!sh.isEmpty()) {
				double surface = y + sh.max(Direction.Axis.Y);
				if (surface <= footY + 1.05) return surface;
				return footY; // 持ち主より高い壁の中 → 持ち主の高さに合わせる
			}
		}
		return footY;
	}

	// ---------------------------------------------------------------- 攻撃補助
	/** つつく間隔は PetMod が持ち主ごとに持つ（出し直し・入れ替えでも縮まない）。 */
	private void tickAttack(ServerLevel sl, ServerPlayer owner) {
		if (this.lungeTick >= 0) return;
		int now = sl.getServer().getTickCount();
		if (now < PetMod.nextPeckTick(owner.getUUID())) return;
		LivingEntity t = this.findTarget(sl, owner);
		if (t == null || t.invulnerableTime > MAX_TARGET_INVULNERABLE) return; // 無敵中は待つ（次の tick にまた探す）
		this.lungeTarget = t;
		this.lungeTick = 0;
		PetMod.setNextPeckTick(owner.getUUID(), now + PECK_INTERVAL);
	}

	/** 持ち主が 5 秒以内に殴った相手 → 持ち主を狙う敵（近い順）。6 ブロック以内。 */
	private LivingEntity findTarget(ServerLevel sl, ServerPlayer owner) {
		double r2 = PECK_RANGE * PECK_RANGE;
		LivingEntity hit = owner.getLastHurtMob();
		if (hit != null && owner.tickCount - owner.getLastHurtMobTimestamp() <= RECENT_HIT_TICKS
			&& hit.level() == sl && this.distanceToSqr(hit) <= r2 && canAttack(owner, hit)) return hit;
		LivingEntity best = null;
		double bd = r2;
		for (Mob m : sl.getEntitiesOfClass(Mob.class, this.getBoundingBox().inflate(PECK_RANGE), m -> m.getTarget() == owner)) {
			double d = this.distanceToSqr(m);
			if (d <= bd && canAttack(owner, m)) { bd = d; best = m; }
		}
		return best;
	}

	/** プレイヤー・飼い慣らした動物（持ち主のものも他人のものも）・村人・防具立ては攻撃しない。 */
	static boolean canAttack(ServerPlayer owner, LivingEntity e) {
		if (e == null || e == owner || !e.isAlive() || e.isRemoved()) return false;
		if (e instanceof Player) return false; // PvP の設定に関わらずプレイヤーはつつかない
		if (e instanceof OwnableEntity o && o.getOwnerReference() != null) return false;
		if (e instanceof AbstractVillager || e instanceof ArmorStand) return false;
		return !e.isInvulnerable();
	}

	private void peck(ServerLevel sl, ServerPlayer owner, LivingEntity t) {
		ItemSpec spec = this.getSpec();
		if (spec == null || !canAttack(owner, t) || this.distanceToSqr(t) > (PECK_RANGE + 2) * (PECK_RANGE + 2)) return;
		if (t.invulnerableTime > MAX_TARGET_INVULNERABLE) {
			// 寄っている間に相手が無敵になった → 当てずに、すぐ次の機会を待つ（無敵時間には触らない）
			PetMod.setNextPeckTick(owner.getUUID(), sl.getServer().getTickCount() + 1);
			return;
		}
		float dmg = damageFor(spec);
		DamageSource src = sl.damageSources().playerAttack(owner); // 出どころは持ち主（持ち主の攻撃処理・エンチャントは通さない）
		Vec3 vel = t.getDeltaMovement();
		boolean marked = t.hurtMarked;
		try {
			t.hurtServer(sl, src, dmg);
		} finally {
			// ノックバックは入れない: 当てる前の速度に戻す（hurtServer が途中で false を返しても同じ）
			t.setDeltaMovement(vel);
			t.hurtMarked = marked;
		}
		Vec3 c = t.position().add(0, t.getBbHeight() * 0.6, 0);
		sl.sendParticles(ParticleTypes.CRIT, c.x, c.y, c.z, 6, 0.2, 0.2, 0.2, 0.15);
	}

	/** ランク別の 1 回のダメージ（体力値）: D1 C1.5 B2 A2.5 S3。 */
	public static float damageFor(ItemSpec spec) {
		return switch (spec.rank()) {
			case D -> 1.0F;
			case C -> 1.5F;
			case B -> 2.0F;
			case A -> 2.5F;
			case S -> 3.0F;
		};
	}

	// ---------------------------------------------------------------- バフ
	private void tickBuff(ServerPlayer owner, ItemSpec spec) {
		boolean second = this.tickCount % 20 == 0;
		for (Effect e : spec.effects()) {
			switch (e.type()) {
				case REGEN -> {
					if (++this.regenTimer >= REGEN_INTERVAL) {
						this.regenTimer = 0;
						if (owner.getHealth() < owner.getMaxHealth()) owner.heal(1.0F);
					}
				}
				case NIGHT_VISION -> { if (second) give(owner, MobEffects.NIGHT_VISION, NIGHT_VISION_TICKS); }
				case SPEED -> { if (second) give(owner, MobEffects.SPEED, BUFF_TICKS); }
				case JUMP -> { if (second) give(owner, MobEffects.JUMP_BOOST, BUFF_TICKS); }
				case WATER_BREATHING -> { if (second) give(owner, MobEffects.WATER_BREATHING, BUFF_TICKS); }
				case LUCK -> { if (second) give(owner, MobEffects.LUCK, BUFF_TICKS); }
				default -> {} // 許可リスト外は無視
			}
		}
	}

	/** spec のバフの効果（REGEN は時間の効果ではないので無し）と、このペットが付ける効果時間。 */
	private static Holder<MobEffect> effectOf(EffectType type) {
		return switch (type) {
			case NIGHT_VISION -> MobEffects.NIGHT_VISION;
			case SPEED -> MobEffects.SPEED;
			case JUMP -> MobEffects.JUMP_BOOST;
			case WATER_BREATHING -> MobEffects.WATER_BREATHING;
			case LUCK -> MobEffects.LUCK;
			default -> null;
		};
	}

	/**
	 * ペットを外した・入れ替えた・消えた時に、そのペットが付けたバフを持ち主から外す。
	 * ペットが付けた形（レベル I・ambient・粒なし・アイコンなし）で、残り時間がペットの付けた値以下のものだけ外す
	 * （ポーション・ビーコンなど他の手段で付いた同じ効果は消さない）。
	 */
	public static void stripBuffs(ServerPlayer owner, ItemSpec spec) {
		if (owner == null || spec == null) return;
		for (Effect e : spec.effects()) {
			Holder<MobEffect> h = effectOf(e.type());
			if (h == null) continue;
			int ours = e.type() == EffectType.NIGHT_VISION ? NIGHT_VISION_TICKS : BUFF_TICKS;
			MobEffectInstance cur = owner.getEffect(h);
			if (cur != null && cur.getAmplifier() == 0 && cur.getDuration() <= ours
				&& cur.isAmbient() && !cur.isVisible() && !cur.showIcon()) owner.removeEffect(h);
		}
	}

	/** レベル I・アイコンなし・粒なし。 */
	private static void give(ServerPlayer owner, Holder<MobEffect> effect, int ticks) {
		owner.addEffect(new MobEffectInstance(effect, ticks, 0, true, false, false));
	}
}
