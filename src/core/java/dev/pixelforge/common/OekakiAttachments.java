package dev.pixelforge.common;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

/** プレイヤーに持たせるデータ。 */
public final class OekakiAttachments {
	/** 解放済みの色（bit i = 染料色番号 i）。サーバーが権威。死んでも消えない。クリエイティブでは見ずに全色扱い。 */
	public static final AttachmentType<Integer> UNLOCKED_COLORS = AttachmentRegistry.create(Oekaki.id("unlocked_colors"),
		b -> b.persistent(Codec.INT).copyOnDeath());

	/** 初期状態で使える色（白・黒）。 */
	public static final int DEFAULT_COLORS = (1 << 0) | (1 << 15);

	static void init() {}
	private OekakiAttachments() {}
}
