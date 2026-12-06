package dev.pixelforge.colors;

import dev.pixelforge.common.OekakiAttachments;
import dev.pixelforge.core.Palette;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/** 染料の色の解放（サーバー側が権威）。一度解放した色は死んでも消えない。 */
public final class ColorUnlocks {
	public static final String[] JA = {"白", "オレンジ", "マゼンタ", "水色", "黄色", "黄緑", "ピンク", "灰色", "薄灰色", "青緑", "紫", "青", "茶色", "緑", "赤", "黒"};

	public static boolean isCreativeLike(ServerPlayer p) {
		GameType t = p.gameMode();
		return t == GameType.CREATIVE || t == GameType.SPECTATOR;
	}

	public static int unlockedMask(ServerPlayer p) {
		return p.getAttachedOrElse(OekakiAttachments.UNLOCKED_COLORS, 0) | OekakiAttachments.DEFAULT_COLORS;
	}

	public static int allowedMask(ServerPlayer p) {
		return isCreativeLike(p) ? 0xFFFF : unlockedMask(p);
	}

	/** 20tick ごとに呼ぶ。インベントリの染料を見て新しい色を解放する。 */
	public static void tick(ServerPlayer p) {
		int cur = p.getAttachedOrElse(OekakiAttachments.UNLOCKED_COLORS, 0);
		int found = cur;
		var inv = p.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (s.isEmpty()) continue;
			DyeColor c = s.get(DataComponents.DYE);
			if (c != null) found |= 1 << c.getId();
		}
		int added = found & ~(cur | OekakiAttachments.DEFAULT_COLORS);
		if (found != cur) p.setAttached(OekakiAttachments.UNLOCKED_COLORS, found);
		if (added != 0) announce(p, added);
	}

	/** OP のテスト用: 全色を解放。 */
	public static void unlockAll(ServerPlayer p) {
		p.setAttached(OekakiAttachments.UNLOCKED_COLORS, 0xFFFF);
	}

	private static void announce(ServerPlayer p, int added) {
		for (int i = 0; i < 16; i++) {
			if ((added & (1 << i)) == 0) continue;
			p.sendSystemMessage(Component.literal("🎨 新しい色『" + JA[i] + "』が使えるようになった！"), false);
		}
		p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6F, 1.4F);
	}

	private ColorUnlocks() {}
	static { assert Palette.NAMES.length == JA.length; }
}
