package dev.pixelforge.common;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 通信の型。受け手の処理は各担当が登録する（下の担当表を参照）。 */
public final class OekakiPayloads {
	/** S2C（colors 担当が送る / canvas 担当が受ける）: キャンバスを開く。allowedMask = 使える色の bit。creative=true なら用紙消費なしの表示。 */
	public record OpenCanvas(int allowedMask, boolean creative) implements CustomPacketPayload {
		public static final Type<OpenCanvas> TYPE = new Type<>(Oekaki.id("open_canvas"));
		public static final StreamCodec<RegistryFriendlyByteBuf, OpenCanvas> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeVarInt(p.allowedMask); buf.writeBoolean(p.creative); },
			buf -> new OpenCanvas(buf.readVarInt(), buf.readBoolean()));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** C2S（canvas 担当が送る / judge 担当が受ける）: 完成した絵。pixels は 1024 バイト、hint は任意の名前・説明（32字まで、空可）。 */
	public record SubmitDrawing(byte[] pixels, String hint) implements CustomPacketPayload {
		public static final Type<SubmitDrawing> TYPE = new Type<>(Oekaki.id("submit_drawing"));
		public static final StreamCodec<RegistryFriendlyByteBuf, SubmitDrawing> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeByteArray(p.pixels); buf.writeUtf(p.hint, 64); },
			buf -> new SubmitDrawing(buf.readByteArray(2048), buf.readUtf(64)));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** C2S（canvas 担当が送る / judge 担当が受ける）: 色無制限モードの絵。argb は 1024 個（アルファ 0 = 透明）。クリエイティブ相当のときだけ受け付ける。 */
	public record SubmitDrawingRgb(int[] argb, String hint) implements CustomPacketPayload {
		public static final Type<SubmitDrawingRgb> TYPE = new Type<>(Oekaki.id("submit_drawing_rgb"));
		public static final StreamCodec<RegistryFriendlyByteBuf, SubmitDrawingRgb> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeVarIntArray(p.argb); buf.writeUtf(p.hint, 64); },
			buf -> new SubmitDrawingRgb(buf.readVarIntArray(2048), buf.readUtf(64)));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** C2S（canvas 担当が送る / judge 担当が受ける）: 防具モードの絵。slot = ArmorSlot の番号、palette/indices は ArmorSkin の形式。
	 *  サバイバルでは全画素が「解放済みの染料色の RGB と完全一致」でなければ拒否。 */
	public record SubmitArmor(int slot, int[] palette, byte[] indices, String hint) implements CustomPacketPayload {
		public static final Type<SubmitArmor> TYPE = new Type<>(Oekaki.id("submit_armor"));
		public static final StreamCodec<RegistryFriendlyByteBuf, SubmitArmor> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeVarInt(p.slot); buf.writeVarIntArray(p.palette); buf.writeByteArray(p.indices); buf.writeUtf(p.hint, 64); },
			buf -> new SubmitArmor(buf.readVarInt(), buf.readVarIntArray(256), buf.readByteArray(dev.pixelforge.core.ArmorSkin.W * dev.pixelforge.core.ArmorSkin.H), buf.readUtf(64)));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** S2C（judge 担当が送る / canvas 担当が受けて画面右上などに出す）: 鑑定の状況。state: 0=鑑定中 1=完成 2=失敗。text は日本語。 */
	public record JudgeStatus(int state, String text) implements CustomPacketPayload {
		public static final int JUDGING = 0, DONE = 1, FAILED = 2;
		public static final Type<JudgeStatus> TYPE = new Type<>(Oekaki.id("judge_status"));
		public static final StreamCodec<RegistryFriendlyByteBuf, JudgeStatus> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeVarInt(p.state); buf.writeUtf(p.text, 256); },
			buf -> new JudgeStatus(buf.readVarInt(), buf.readUtf(256)));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(OpenCanvas.TYPE, OpenCanvas.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(SubmitDrawing.TYPE, SubmitDrawing.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(JudgeStatus.TYPE, JudgeStatus.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(SubmitDrawingRgb.TYPE, SubmitDrawingRgb.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(SubmitArmor.TYPE, SubmitArmor.CODEC);
	}

	private OekakiPayloads() {}
}
