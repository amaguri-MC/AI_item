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

	/** C2S（canvas 担当が送る / judge 担当が受ける）: 手に持った時の調整。
	 *  applyToHeld=false: 次に完成するアイテムに付ける（完成ボタンの直前に送る）。
	 *  applyToHeld=true: いまメインハンドに持っている描いたアイテム（防具以外）に付け直す。 */
	public record SetHeldPose(int rot, boolean flip, float scale, float dx, float dy, float dz, int tilt, int twist, boolean applyToHeld) implements CustomPacketPayload {
		public SetHeldPose(int rot, boolean flip, float scale, float dx, float dy, float dz, boolean applyToHeld) { this(rot, flip, scale, dx, dy, dz, 0, 0, applyToHeld); }
		public SetHeldPose(dev.pixelforge.core.HeldPose p, boolean applyToHeld) { this(p.rot(), p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist(), applyToHeld); }
		public static final Type<SetHeldPose> TYPE = new Type<>(Oekaki.id("set_held_pose"));
		public static final StreamCodec<RegistryFriendlyByteBuf, SetHeldPose> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeVarInt(p.rot); buf.writeBoolean(p.flip); buf.writeFloat(p.scale); buf.writeFloat(p.dx); buf.writeFloat(p.dy); buf.writeFloat(p.dz); buf.writeVarInt(p.tilt); buf.writeVarInt(p.twist); buf.writeBoolean(p.applyToHeld); },
			buf -> new SetHeldPose(buf.readVarInt(), buf.readBoolean(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
		public dev.pixelforge.core.HeldPose pose() { return new dev.pixelforge.core.HeldPose(rot, flip, scale, dx, dy, dz, tilt, twist); }
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** 一覧の1件。stack は描いたアイテムそのもの（GUI ではそのまま renderItem で絵が出る）。cost = サバイバルで取り出す時のダイヤ数（クリエ相当なら 0）。 */
	/** rank = サーバーが決めたランクの文字（"S" 等。クライアントで計算し直さない）。 */
	public record ArchiveEntry(int id, long createdAt, net.minecraft.world.item.ItemStack stack, int cost, String rank) {
		public static final StreamCodec<RegistryFriendlyByteBuf, ArchiveEntry> CODEC = StreamCodec.of(
			(buf, e) -> { buf.writeVarInt(e.id); buf.writeLong(e.createdAt); net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, e.stack); buf.writeVarInt(e.cost); buf.writeUtf(e.rank, 4); },
			buf -> new ArchiveEntry(buf.readVarInt(), buf.readLong(), net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readVarInt(), buf.readUtf(4)));
	}

	/** S2C（archive 担当）: 一覧の1ページ。owner = 誰の一覧か（UUID と表示名）、page/pages は 0 始まり、canDelete = 見ている人が消せるか（本人か OP）。 */
	/** total = その持ち主の総件数。showScores = 見ている人が OP で /oekaki debug on の時だけ true（点数をホバーに出してよい）。 */
	public record ArchivePage(java.util.UUID owner, String ownerName, int page, int pages, java.util.List<ArchiveEntry> entries, boolean canDelete, int diamonds, int total, boolean showScores) implements CustomPacketPayload {
		public static final Type<ArchivePage> TYPE = new Type<>(Oekaki.id("archive_page"));
		public static final StreamCodec<RegistryFriendlyByteBuf, ArchivePage> CODEC = StreamCodec.of(
			(buf, p) -> {
				buf.writeUUID(p.owner); buf.writeUtf(p.ownerName, 64); buf.writeVarInt(p.page); buf.writeVarInt(p.pages);
				buf.writeVarInt(p.entries.size()); for (ArchiveEntry e : p.entries) ArchiveEntry.CODEC.encode(buf, e);
				buf.writeBoolean(p.canDelete); buf.writeVarInt(p.diamonds); buf.writeVarInt(p.total); buf.writeBoolean(p.showScores);
			},
			buf -> {
				java.util.UUID o = buf.readUUID(); String n = buf.readUtf(64); int pg = buf.readVarInt(), pgs = buf.readVarInt();
				int c = Math.min(buf.readVarInt(), 64); java.util.List<ArchiveEntry> l = new java.util.ArrayList<>(c);
				for (int i = 0; i < c; i++) l.add(ArchiveEntry.CODEC.decode(buf));
				return new ArchivePage(o, n, pg, pgs, l, buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
			});
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** C2S（archive 担当）: 一覧の操作。action: 0=ページを開く(page) 1=取り出す(id) 2=消す(id) 3=AI で鑑定し直す(id)。 */
	public record ArchiveAction(java.util.UUID owner, int action, int page, int id) implements CustomPacketPayload {
		public static final int OPEN = 0, TAKE = 1, DELETE = 2, REJUDGE = 3, CONVERT = 4; // REJUDGE: 持ち主本人だけ、仮鑑定の作品を AI で鑑定し直す
		public static final Type<ArchiveAction> TYPE = new Type<>(Oekaki.id("archive_action"));
		public static final StreamCodec<RegistryFriendlyByteBuf, ArchiveAction> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeUUID(p.owner); buf.writeVarInt(p.action); buf.writeVarInt(p.page); buf.writeVarInt(p.id); },
			buf -> new ArchiveAction(buf.readUUID(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** C2S（canvas 担当が送る / judge 担当が受ける）: ペットの絵（ARGB 32x32＝1024、アルファ 0 = 透明）。
	 *  サバイバル: 用紙1枚・全画素が解放済み染料の RGB と完全一致。クリエ: 自由な色。 */
	public record SubmitPet(int[] argb, String hint) implements CustomPacketPayload {
		public static final Type<SubmitPet> TYPE = new Type<>(Oekaki.id("submit_pet"));
		public static final StreamCodec<RegistryFriendlyByteBuf, SubmitPet> CODEC = StreamCodec.of(
			(buf, p) -> { buf.writeVarIntArray(p.argb); buf.writeUtf(p.hint, 64); },
			buf -> new SubmitPet(buf.readVarIntArray(2048), buf.readUtf(64)));
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** S2C（judge 担当が送る / canvas 担当が受ける）: 「持ち方だけ直す」画面を開く。クライアントは自分のメインハンドの描いたアイテム（絵と HELD_POSE）を読み込む。 */
	public record OpenPoseEditor() implements CustomPacketPayload {
		public static final Type<OpenPoseEditor> TYPE = new Type<>(Oekaki.id("open_pose_editor"));
		public static final StreamCodec<RegistryFriendlyByteBuf, OpenPoseEditor> CODEC = StreamCodec.of((buf, p) -> {}, buf -> new OpenPoseEditor());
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
		PayloadTypeRegistry.serverboundPlay().register(SetHeldPose.TYPE, SetHeldPose.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ArchivePage.TYPE, ArchivePage.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ArchiveAction.TYPE, ArchiveAction.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(SubmitPet.TYPE, SubmitPet.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OpenPoseEditor.TYPE, OpenPoseEditor.CODEC);
	}

	private OekakiPayloads() {}
}
