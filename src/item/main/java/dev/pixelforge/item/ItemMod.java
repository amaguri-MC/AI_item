package dev.pixelforge.item;

import dev.pixelforge.common.OekakiIds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

/** item 担当の入口: 「描いたアイテム」の登録と、持っている間の効果・盾の防御フック。クリエイティブタブには出さない。 */
public class ItemMod implements ModInitializer {
	/** 描いたアイテム。中身（種類・効果・耐久など）はスタックごとの部品で決まる。 */
	public static final Item DRAWN_ITEM = registerDrawnItem();

	private static Item registerDrawnItem() {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, OekakiIds.DRAWN_ITEM);
		return Registry.register(BuiltInRegistries.ITEM, key, new DrawnItem(new Item.Properties().setId(key).stacksTo(1)));
	}

	@Override
	public void onInitialize() {
		// 20tick ごとに「持っている間の効果」を短い効果時間で付け直す
		ServerTickEvents.END_SERVER_TICK.register(ItemEffects::tick);
		// 盾で防いだとき
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
			if (entity instanceof ServerPlayer player) {
				if (blocked) ItemEffects.onShieldBlocked(player, source, baseDamageTaken);
				ItemEffects.onWearerHurt(player, source);
			}
		});
	}
}
