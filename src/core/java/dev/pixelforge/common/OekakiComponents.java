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

	/** 自由な色の絵（クリエイティブの色無制限モードで描いたもの）。ARGB 1024 個、アルファ 0 = 透明。
	 *  これがあれば見た目はこちらを使う。DRAWING には一番近い染料色に変換した絵も必ず入れておく（ローカル判定・互換用）。 */
	public static final DataComponentType<int[]> DRAWING_RGB = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("drawing_rgb"), DataComponentType.<int[]>builder()
			.persistent(Codec.STRING.xmap(OekakiComponents::argbFromHex, OekakiComponents::argbToHex))
			.networkSynchronized(net.minecraft.network.codec.StreamCodec.<net.minecraft.network.RegistryFriendlyByteBuf, int[]>of((buf, a) -> buf.writeVarIntArray(a), buf -> buf.readVarIntArray(2048)))
			.build());

	/** 防具の絵（防具モードで描いたもの。kind=ARMOR のアイテムに付く）。部位は ArmorSkin.slot()。 */
	public static final DataComponentType<dev.pixelforge.core.ArmorSkin> ARMOR_SKIN = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("armor_skin"), DataComponentType.<dev.pixelforge.core.ArmorSkin>builder()
			.persistent(Codec.STRING.xmap(OekakiComponents::skinFromString, OekakiComponents::skinToString))
			.networkSynchronized(net.minecraft.network.codec.StreamCodec.<net.minecraft.network.RegistryFriendlyByteBuf, dev.pixelforge.core.ArmorSkin>of(
				(buf, k) -> { buf.writeVarInt(k.slot().ordinal()); buf.writeVarIntArray(k.palette()); buf.writeByteArray(k.indices()); },
				buf -> dev.pixelforge.core.ArmorSkin.decode(dev.pixelforge.core.ArmorSlot.values()[Math.floorMod(buf.readVarInt(), 4)],
					buf.readVarIntArray(256), buf.readByteArray(dev.pixelforge.core.ArmorSkin.W * dev.pixelforge.core.ArmorSkin.H))))
			.build());

	/** 手に持った時の見た目の調整（HeldPose）。無ければ調整なし。防具には付かない。 */
	public static final DataComponentType<dev.pixelforge.core.HeldPose> HELD_POSE = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("held_pose"), DataComponentType.<dev.pixelforge.core.HeldPose>builder()
			.persistent(Codec.STRING.xmap(dev.pixelforge.core.HeldPose::decode, dev.pixelforge.core.HeldPose::encode))
			.networkSynchronized(ByteBufCodecs.STRING_UTF8.map(dev.pixelforge.core.HeldPose::decode, dev.pixelforge.core.HeldPose::encode))
			.build());

	/** 仮鑑定（AI につながらず形と色のローカル判定で作った）なら true。AI で鑑定し直すと外れる（付けない）。 */
	public static final DataComponentType<Boolean> PROVISIONAL = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("provisional"), DataComponentType.<Boolean>builder()
			.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build());

	/** スキル「盾割り」（斧・ハンマー系の重い武器）。true なら当てた相手の盾をバニラの斧と同じく 5 秒使えなくする。 */
	public static final DataComponentType<Boolean> SHIELD_BREAK = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("shield_break"), DataComponentType.<Boolean>builder()
			.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build());

	/** 採点の内訳（OP の確認用。プレイヤーには見せない）: "form,coloring,detail,tune"（各 0..100、tune は補正点、不明は -1）。AI 鑑定のときだけ付く。 */
	public static final DataComponentType<String> SCORE_DETAIL = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("score_detail"), DataComponentType.<String>builder()
			.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8).build());

	/** アイテム⇔ペット変換で保存しておく「もう一方の姿」（その時の ItemStack をまるごと）。あれば変換は入れ替えるだけ（AI を呼ばない）。 */
	public static final DataComponentType<net.minecraft.world.item.ItemStack> ALT_FORM = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("alt_form"), DataComponentType.<net.minecraft.world.item.ItemStack>builder()
			.persistent(net.minecraft.world.item.ItemStack.CODEC)
			.networkSynchronized(net.minecraft.world.item.ItemStack.STREAM_CODEC)
			.build());

	/** アイテム⇔ペットの変換を一度使ったら true（もう変換できない）。 */
	public static final DataComponentType<Boolean> CONVERTED = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("converted"), DataComponentType.<Boolean>builder()
			.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build());

	/** ペットの動き方（true = 浮く＝頭の横、false = 歩く＝足元）。kind=PET のアイテムに付く。 */
	public static final DataComponentType<Boolean> PET_FLY = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
		Oekaki.id("pet_fly"), DataComponentType.<Boolean>builder()
			.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build());

	/** 保存形式: "SLOT;色の表(8桁16進の連続);番号(2桁16進の連続)"。 */
	public static String skinToString(dev.pixelforge.core.ArmorSkin k) {
		return k.slot().name() + ";" + argbToHex(k.palette()) + ";" + toHex(k.indices());
	}

	public static dev.pixelforge.core.ArmorSkin skinFromString(String s) {
		String[] p = s.split(";", -1);
		dev.pixelforge.core.ArmorSlot slot;
		try { slot = dev.pixelforge.core.ArmorSlot.valueOf(p[0]); } catch (RuntimeException e) { slot = dev.pixelforge.core.ArmorSlot.HEAD; }
		return dev.pixelforge.core.ArmorSkin.decode(slot, p.length > 1 ? argbFromHex(p[1]) : new int[0], p.length > 2 ? fromHex(p[2]) : new byte[0]);
	}

	public static String argbToHex(int[] a) {
		StringBuilder s = new StringBuilder(a.length * 8);
		for (int x : a) s.append(String.format("%08x", x));
		return s.toString();
	}

	public static int[] argbFromHex(String s) {
		int[] a = new int[s.length() / 8];
		for (int i = 0; i < a.length; i++) a[i] = (int) Long.parseLong(s.substring(i * 8, i * 8 + 8), 16);
		return a;
	}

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
