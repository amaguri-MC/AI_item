package dev.pixelforge.item;

import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 描いたアイテムの弾（RANGED の弾・THROWABLE の投げ物）。
 * 雪玉（EntityType.SNOWBALL）のまま動くサーバー側の派生クラスなので、専用のエンティティ登録・レンダラーは要らない
 * （クライアントには普通の雪玉として見える。見た目は渡した ItemStack）。
 */
public class DrawnProjectile extends Snowball {
	private static final int MAX_LIFE_TICKS = 100;
	private ItemSpec spec;
	private ProjectileArt.Look look;

	public DrawnProjectile(Level level, LivingEntity owner, ItemStack visual) {
		super(level, owner, visual);
	}

	public DrawnProjectile withSpec(ItemSpec s) {
		this.spec = s;
		return this;
	}

	public DrawnProjectile withLook(ProjectileArt.Look l) {
		this.look = l;
		return this;
	}

	@Override
	public void tick() {
		super.tick();
		if (this.level() instanceof ServerLevel sl) {
			if (this.tickCount > MAX_LIFE_TICKS) this.discard();
			else if (this.look != null) trail(sl);
		}
	}

	/** 飛んでいる間の軌跡（1tick に 2〜3 個）。 */
	private void trail(ServerLevel sl) {
		double x = this.getX(), y = this.getY(), z = this.getZ();
		switch (this.look.style()) {
			case FIRE -> { sl.sendParticles(ParticleTypes.FLAME, x, y, z, 2, 0.05, 0.05, 0.05, 0.01); sl.sendParticles(ParticleTypes.SMOKE, x, y, z, 1, 0.04, 0.04, 0.04, 0.0); }
			case FREEZE -> sl.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 3, 0.06, 0.06, 0.06, 0.01);
			case LIGHTNING -> sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, 2, 0.08, 0.08, 0.08, 0.0);
			case EXPLOSION -> sl.sendParticles(ParticleTypes.SMOKE, x, y, z, 3, 0.05, 0.05, 0.05, 0.0);
			default -> sl.sendParticles(new DustParticleOptions(this.look.rgb(), 1.0f), x, y, z, 2, 0.05, 0.05, 0.05, 0.0);
		}
	}

	/** 当たったときの小さな弾け。 */
	private void burst(ServerLevel sl, Vec3 at) {
		switch (this.look.style()) {
			case FIRE -> sl.sendParticles(ParticleTypes.FLAME, at.x, at.y, at.z, 8, 0.15, 0.15, 0.15, 0.06);
			case FREEZE -> sl.sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y, at.z, 10, 0.2, 0.2, 0.2, 0.05);
			case LIGHTNING -> sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 10, 0.2, 0.2, 0.2, 0.3);
			case EXPLOSION -> sl.sendParticles(ParticleTypes.SMOKE, at.x, at.y, at.z, 8, 0.2, 0.2, 0.2, 0.04);
			default -> sl.sendParticles(new DustParticleOptions(this.look.rgb(), 1.2f), at.x, at.y, at.z, 10, 0.2, 0.2, 0.2, 0.05);
		}
	}

	/** 雪玉本来の「当たった相手に 0 ダメージ」は使わない（無敵時間を消費するため）。処理は onHit にまとめる。 */
	@Override
	protected void onHitEntity(EntityHitResult hit) {}

	@Override
	protected void onHit(HitResult hit) {
		if (this.level() instanceof ServerLevel sl && !this.isRemoved() && this.spec != null) {
			LivingEntity owner = this.getOwner() instanceof LivingEntity l ? l : null;
			Vec3 at = hit.getLocation();
			if (hit instanceof EntityHitResult ehr && ehr.getEntity() instanceof LivingEntity target) {
				float dealt = 0;
				if (this.spec.damage() > 0) {
					float before = target.getHealth();
					if (target.hurtServer(sl, sl.damageSources().thrown(this, owner), this.spec.damage())) {
						dealt = Math.max(this.spec.damage(), before - target.getHealth());
					}
				}
				if (this.spec.kind() == ItemKind.THROWABLE) ItemEffects.onThrownHit(sl, owner, target, this.spec, dealt);
				else ItemEffects.onRangedHit(sl, owner, target, this.spec, dealt);
			}
			ItemEffects.explode(sl, owner, this.spec, at);
			if (this.look != null) burst(sl, at);
		}
		super.onHit(hit); // 雪玉の後始末（消える）
	}
}
