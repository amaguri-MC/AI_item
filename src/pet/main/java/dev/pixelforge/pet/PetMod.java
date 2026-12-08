package dev.pixelforge.pet;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * ペット（契約 v8）。毎 tick プレイヤーごとに持ち物の最初の PET アイテム（ホットバー優先→メイン）を探し、
 * 実体を出す・入れ替える・消す。死亡・ログアウト・次元移動で消え、戻れば出し直す。実体は保存しない。
 */
public final class PetMod implements ModInitializer {
	/** 持ち主 UUID → 出ているペット。 */
	private static final Map<UUID, DrawnPetEntity> PETS = new HashMap<>();

	@Override
	public void onInitialize() {
		PetEntities.init();
		ServerTickEvents.END_SERVER_TICK.register(PetMod::tick);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> remove(handler.player.getUUID()));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (DrawnPetEntity e : PETS.values()) if (!e.isRemoved()) e.discard();
			PETS.clear();
		});
	}

	/** 持ち物の最初の PET アイテム（ホットバー 0-8 → メイン 9-35）。無ければ空。 */
	public static ItemStack findPet(ServerPlayer p) {
		Inventory inv = p.getInventory();
		for (int i = 0; i < 36; i++) {
			ItemStack st = inv.getItem(i);
			if (isPet(st)) return st;
		}
		return ItemStack.EMPTY;
	}

	public static boolean isPet(ItemStack st) {
		if (st == null || st.isEmpty()) return false;
		ItemSpec spec = st.get(OekakiComponents.SPEC);
		return spec != null && spec.kind() == ItemKind.PET;
	}

	private static void tick(MinecraftServer server) {
		Set<UUID> online = new HashSet<>();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			UUID id = p.getUUID();
			online.add(id);
			ItemStack want = p.isAlive() && !p.isSpectator() ? findPet(p) : ItemStack.EMPTY;
			DrawnPetEntity pet = PETS.get(id);
			if (pet != null && (pet.isRemoved() || pet.level() != p.level())) {
				if (!pet.isRemoved()) pet.discard(); // 次元移動など → 新しい次元で出し直す
				PETS.remove(id);
				pet = null;
			}
			if (want.isEmpty()) {
				if (pet != null) remove(id);
				continue;
			}
			if (pet == null) {
				spawn(p, want);
			} else if (!ItemStack.isSameItemSameComponents(pet.getItem(), want)) {
				pet.setItem(want); // 別のペットが先頭になった → 中身を入れ替える
			}
		}
		Iterator<Map.Entry<UUID, DrawnPetEntity>> it = PETS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, DrawnPetEntity> e = it.next();
			if (!online.contains(e.getKey())) {
				if (!e.getValue().isRemoved()) e.getValue().discard();
				it.remove();
			}
		}
	}

	private static void spawn(ServerPlayer p, ItemStack stack) {
		ServerLevel sl = p.level();
		DrawnPetEntity pet = new DrawnPetEntity(PetEntities.DRAWN_PET, sl);
		pet.setOwnerId(p.getUUID());
		pet.setItem(stack);
		pet.placeNear(p);
		if (sl.addFreshEntity(pet)) PETS.put(p.getUUID(), pet);
	}

	private static void remove(UUID id) {
		DrawnPetEntity pet = PETS.remove(id);
		if (pet != null && !pet.isRemoved()) pet.discard();
	}
}
