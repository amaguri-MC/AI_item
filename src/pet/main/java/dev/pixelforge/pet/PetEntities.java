package dev.pixelforge.pet;

import dev.pixelforge.common.Oekaki;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/** pet の実体 oekaki:drawn_pet（保存しない・召喚コマンド不可・毎 tick 位置を送る）。 */
public final class PetEntities {
	public static final EntityType<DrawnPetEntity> DRAWN_PET;

	static {
		ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Oekaki.id("drawn_pet"));
		DRAWN_PET = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
			EntityType.Builder.<DrawnPetEntity>of(DrawnPetEntity::new, MobCategory.MISC)
				.sized(0.6F, 0.6F).clientTrackingRange(8).updateInterval(1)
				.noSave().noSummon().fireImmune().noLootTable()
				.build(key));
	}

	/** クラスを読み込んで登録を走らせる。 */
	public static void init() {}

	private PetEntities() {}
}
