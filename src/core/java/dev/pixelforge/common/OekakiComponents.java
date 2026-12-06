package dev.pixelforge.common;

import com.mojang.serialization.Codec;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.core.ItemSpecJson;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;

/** 描いたアイテムが持つデータ。 */
public final class OekakiComponents {
	/** 絵（32x32、Drawing.toBytes() の 1024 バイト）。保存は16進文字列。 */
	public static final DataComponentType<byte[]> DRAWING = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("drawing"), DataComponentType.<byte[]>builder()
			.persistent(Codec.STRING.xmap(OekakiComponents::fromHex, OekakiComponents::toHex))
			.networkSynchronized(ByteBufCodecs.BYTE_ARRAY)
			.build());
	/** 効果の仕様（ItemSpecJson の JSON で保存・同期）。 */
	public static final DataComponentType<ItemSpec> SPEC = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("spec"), DataComponentType.<ItemSpec>builder()
			.persistent(Codec.STRING.xmap(ItemSpecJson::parse, ItemSpecJson::write))
			.networkSynchronized(ByteBufCodecs.STRING_UTF8.map(ItemSpecJson::parse, ItemSpecJson::write))
			.build());

	public static Drawing drawing(byte[] b) { return Drawing.of(b); }

	public static String toHex(byte[] b) {
		StringBuilder s = new StringBuilder(b.length * 2);
		for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
		return s.toString();
	}

	public static byte[] fromHex(String s) {
		byte[] b = new byte[s.length() / 2];
		for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
		return b;
	}

	static void init() {}
	private OekakiComponents() {}
}
