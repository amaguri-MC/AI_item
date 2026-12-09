package dev.pixelforge.judge;

import dev.pixelforge.common.OekakiIds;
import dev.pixelforge.common.OekakiPayloads.JudgeStatus;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.common.OekakiPayloads;
import dev.pixelforge.common.OekakiPayloads.SetHeldPose;
import dev.pixelforge.common.OekakiPayloads.SubmitArmor;
import dev.pixelforge.common.OekakiPayloads.SubmitPet;
import dev.pixelforge.common.OekakiPayloads.SubmitDrawing;
import dev.pixelforge.common.OekakiPayloads.SubmitDrawingRgb;
import dev.pixelforge.colors.ColorUnlocks;
import dev.pixelforge.core.ArmorSkin;
import dev.pixelforge.core.ArmorSlot;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.HeldPose;
import dev.pixelforge.core.Palette;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.item.DrawnItemFactory;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** SubmitDrawing の検証→用紙消費→非同期鑑定→アイテムを渡す。状態はすべてサーバースレッドで触る。 */
public final class JudgeService {
	static final Logger LOG = LoggerFactory.getLogger("oekaki-judge");
	static final long COOLDOWN_MS = 5000;

	/** 鑑定中の仕事。プレイヤーごとに1件まで。 */
	private static final class Job {}

	private static final Map<UUID, Job> BUSY = new HashMap<>();
	private static final Map<UUID, Long> LAST_ACCEPTED = new HashMap<>();

	/** /oekaki debug on の OP（メモリのみ）。効果は保管庫で点数が見られることだけ（鑑定時のチャットには何も出さない）。 */
	static final Set<UUID> DEBUG = new HashSet<>();
	/** 次の完成品に付ける持ち方（既定なら入れない）。 */
	private static final Map<UUID, HeldPose> NEXT_POSE = new HashMap<>();
	private static final Map<UUID, Integer> LAST_POSE_TICK = new HashMap<>();
	private static final int POSE_COOLDOWN_TICKS = 4;

	static JudgeConfig config;
	static ClaudeClient client;

	static void init(JudgeConfig cfg) {
		config = cfg;
		client = new ClaudeClient(cfg);
	}

	static void onDisconnect(ServerPlayer p) {
		BUSY.remove(p.getUUID()); // 鑑定中なら結果は捨てられる
		NEXT_POSE.remove(p.getUUID());
		DEBUG.remove(p.getUUID());
		LAST_POSE_TICK.remove(p.getUUID());
	}

	static void onStopped() {
		BUSY.clear();
		LAST_ACCEPTED.clear();
		NEXT_POSE.clear();
		DEBUG.clear();
		LAST_POSE_TICK.clear();
	}

	/** 持ち方の設定。applyToHeld=false なら次の完成品用に覚え、true ならメインハンドの描いたアイテム（防具以外）に付け直す。 */
	static void onSetHeldPose(ServerPlayer p, SetHeldPose payload) {
		UUID id = p.getUUID();
		HeldPose pose = payload.pose();
		if (!payload.applyToHeld()) {
			if (pose.isDefault()) NEXT_POSE.remove(id); else NEXT_POSE.put(id, pose);
			return;
		}
		int tick = p.level().getServer().getTickCount();
		Integer last = LAST_POSE_TICK.get(id);
		if (last != null && tick - last < POSE_COOLDOWN_TICKS && tick >= last) { fail(p, "続けて変えられないよ。少し待ってね"); return; }
		LAST_POSE_TICK.put(id, tick);
		ItemStack s = p.getMainHandItem();
		if (s.isEmpty() || s.get(OekakiComponents.DRAWING) == null) { fail(p, "描いたアイテムを手に持ってね"); return; }
		if (s.get(OekakiComponents.ARMOR_SKIN) != null) { fail(p, "防具の持ち方は変えられないよ"); return; }
		if (pose.isDefault()) s.remove(OekakiComponents.HELD_POSE); else s.set(OekakiComponents.HELD_POSE, pose);
		p.getInventory().setChanged();
		send(p, JudgeStatus.DONE, "持ち方を反映した");
	}

	/** /oekaki score（OP のみ）: メインハンドの作品の点数と内訳。返事は本人だけ。 */
	static void showScore(ServerPlayer p) {
		ItemStack s = p.getMainHandItem();
		var spec = s.isEmpty() ? null : s.get(OekakiComponents.SPEC);
		if (spec == null) {
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.pose.nohand"));
			return;
		}
		boolean prov = Boolean.TRUE.equals(s.get(OekakiComponents.PROVISIONAL));
		p.sendSystemMessage(Component.literal(ScoreText.format(spec.quality(), s.get(OekakiComponents.SCORE_DETAIL), prov)));
	}

	/** /oekaki pose: メインハンドが描いたアイテム（防具・ペット以外、旧作品も可）なら持ち方の画面を開かせる。 */
	static void openPoseEditor(ServerPlayer p) {
		ItemStack s = p.getMainHandItem();
		boolean ok = !s.isEmpty() && s.get(OekakiComponents.DRAWING) != null
			&& s.get(OekakiComponents.ARMOR_SKIN) == null && s.get(OekakiComponents.PET_FLY) == null;
		if (!ok) {
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.pose.nohand"));
			return;
		}
		ServerPlayNetworking.send(p, new OekakiPayloads.OpenPoseEditor());
	}

	static void onSubmit(ServerPlayer p, SubmitDrawing payload) {
		byte[] px = payload.pixels();
		if (!checkBusy(p)) return;
		if (px == null || px.length != Drawing.SIZE * Drawing.SIZE) { fail(p, "絵のデータが正しくないよ"); return; }
		boolean creative = ColorUnlocks.isCreativeLike(p);
		int mask = ColorUnlocks.allowedMask(p);
		for (byte b : px) {
			if (b == -1) continue;
			if (b < 0 || b > 15) { fail(p, "絵のデータが正しくないよ"); return; }
			if (((mask >> b) & 1) == 0) { fail(p, "まだ使えない色が入っているよ"); return; }
		}
		byte[] copy = px.clone();
		start(p, creative, payload.hint(),
			() -> client.judgeAsync(copy, payload.hint() == null ? "" : payload.hint(), config.tuneOf(p.getUUID())),
			(res, author) -> DrawnItemFactory.create(res.spec(), Drawing.of(copy), author));
	}

	/** 色無制限モード（クリエイティブ相当のみ）。 */
	static void onSubmitRgb(ServerPlayer p, SubmitDrawingRgb payload) {
		if (!ColorUnlocks.isCreativeLike(p)) { fail(p, "色無制限モードはクリエイティブだけだよ"); return; }
		if (!checkBusy(p)) return;
		int[] src = payload.argb();
		if (src == null || src.length != Drawing.SIZE * Drawing.SIZE) { fail(p, "絵のデータが正しくないよ"); return; }
		int[] argb = new int[src.length];
		for (int i = 0; i < src.length; i++) // アルファは 0 か 255 に丸める（透明は 0）
			argb[i] = (src[i] >>> 24) >= 128 ? (src[i] | 0xFF000000) : 0;
		start(p, true, payload.hint(),
			() -> client.judgeAsyncRgb(argb, payload.hint() == null ? "" : payload.hint(), config.tuneOf(p.getUUID())),
			(res, author) -> DrawnItemFactory.createRgb(res.spec(), argb, author));
	}

	/** 防具モード。slot・インデックス・色の表を検証し、サバイバルは用紙＋解放済み染料の RGB と完全一致を要求する。 */
	static void onSubmitArmor(ServerPlayer p, SubmitArmor payload) {
		if (!checkBusy(p)) return;
		int[] pal = payload.palette();
		byte[] idx = payload.indices();
		ArmorSlot[] slots = ArmorSlot.values();
		if (payload.slot() < 0 || payload.slot() >= slots.length || pal == null || idx == null
			|| idx.length != ArmorSkin.W * ArmorSkin.H || pal.length > ArmorSkin.MAX_COLORS) {
			fail(p, "絵のデータが正しくないよ");
			return;
		}
		boolean creative = ColorUnlocks.isCreativeLike(p);
		int mask = ColorUnlocks.allowedMask(p);
		boolean[] used = new boolean[pal.length];
		for (byte b : idx) {
			int k = b & 255;
			if (k == 0) continue;
			if (k > pal.length) { fail(p, "絵のデータが正しくないよ"); return; }
			used[k - 1] = true;
		}
		if (!creative) {
			for (int k = 0; k < pal.length; k++) {
				if (!used[k]) continue;
				int rgb = pal[k] & 0xFFFFFF, dye = -1;
				for (int c = 0; c < 16; c++) if (Palette.RGB[c] == rgb) dye = c;
				if (dye < 0 || ((mask >> dye) & 1) == 0) { fail(p, "まだ使えない色が入っているよ"); return; }
			}
		}
		ArmorSkin skin = ArmorSkin.decode(slots[payload.slot()], pal.clone(), idx.clone());
		start(p, creative, payload.hint(),
			() -> client.judgeArmorAsync(skin, payload.hint() == null ? "" : payload.hint(), config.tuneOf(p.getUUID())),
			(res, author) -> DrawnItemFactory.createArmor(res.spec(), skin, author), true);
	}

	/** ペット。サバイバルは用紙＋全画素が解放済み染料の RGB と完全一致、クリエイティブは自由な色。持ち方は付けない。 */
	static void onSubmitPet(ServerPlayer p, SubmitPet payload) {
		if (!checkBusy(p)) return;
		int[] src = payload.argb();
		if (src == null || src.length != Drawing.SIZE * Drawing.SIZE) { fail(p, "絵のデータが正しくないよ"); return; }
		boolean creative = ColorUnlocks.isCreativeLike(p);
		int mask = ColorUnlocks.allowedMask(p);
		int[] argb = new int[src.length];
		for (int i = 0; i < src.length; i++) {
			if ((src[i] >>> 24) < 128) continue; // 透明（アルファは 0 か 255 に丸める）
			argb[i] = src[i] | 0xFF000000;
			if (creative) continue;
			int rgb = src[i] & 0xFFFFFF, dye = -1;
			for (int c = 0; c < 16; c++) if (Palette.RGB[c] == rgb) dye = c;
			if (dye < 0 || ((mask >> dye) & 1) == 0) { fail(p, "まだ使えない色が入っているよ"); return; }
		}
		start(p, creative, payload.hint(),
			() -> client.judgePetAsync(argb, payload.hint() == null ? "" : payload.hint(), config.tuneOf(p.getUUID())),
			(res, author) -> DrawnItemFactory.createPet(res.spec(), argb, res.fly(), author), true);
	}

	/** 同時実行・連投の検査。通れば true。 */
	private static boolean checkBusy(ServerPlayer p) {
		UUID id = p.getUUID();
		if (BUSY.containsKey(id)) { fail(p, "いま鑑定中だ。終わるまで待ってね"); return false; }
		long now = System.currentTimeMillis();
		Long last = LAST_ACCEPTED.get(id);
		if (last != null && now - last < COOLDOWN_MS) {
			long wait = (COOLDOWN_MS - (now - last) + 999) / 1000;
			fail(p, "続けては出せないよ。あと" + wait + "秒待ってね");
			return false;
		}
		return true;
	}

	private interface Judge { CompletableFuture<ClaudeClient.JudgeResult> run(); }
	private interface Maker { ItemStack make(ClaudeClient.JudgeResult res, String author); }

	private static void start(ServerPlayer p, boolean creative, String hint, Judge judge, Maker maker) {
		start(p, creative, hint, judge, maker, false);
	}

	private static void start(ServerPlayer p, boolean creative, String hint, Judge judge, Maker maker, boolean armor) {
		MinecraftServer server = p.level().getServer();
		UUID id = p.getUUID();
		// 用紙（鑑定前に消費）
		if (!creative && !consumePaper(p)) { fail(p, "お絵かき用紙が足りないよ"); return; }

		Job job = new Job();
		BUSY.put(id, job);
		LAST_ACCEPTED.put(id, System.currentTimeMillis());
		send(p, JudgeStatus.JUDGING, "鑑定中…");

		String author = p.getName().getString();
		judge.run().whenComplete((res, err) -> server.execute(() -> {
			try {
				finish(server, id, job, creative, armor, maker, author, res, err);
			} catch (RuntimeException e) {
				LOG.warn("judge finish failed: {}", e.toString());
			}
		}));
	}

	private static void finish(MinecraftServer server, UUID id, Job job, boolean creative, boolean armor, Maker maker, String author,
							   ClaudeClient.JudgeResult res, Throwable err) {
		if (BUSY.get(id) != job) return; // 抜けた（または状態が消えた）ので捨てる
		BUSY.remove(id);
		ServerPlayer p = server.getPlayerList().getPlayer(id);
		if (p == null || p.hasDisconnected() || p.isRemoved()) return;
		if (res == null || err != null) { // judgeAsync は例外にならないはずだが念のため
			refund(p, creative);
			fail(p, "鑑定に失敗したよ。用紙は返したから、もう一度どうぞ");
			return;
		}
		ItemStack stack;
		ItemSpec spec = res.spec();
		try {
			stack = maker.make(res, author);
		} catch (RuntimeException e) {
			LOG.warn("DrawnItemFactory.create failed: {}", e.toString());
			refund(p, creative);
			fail(p, "アイテムを作れなかったよ。用紙は返したから、もう一度どうぞ");
			return;
		}
		DrawnItemFactory.setShieldBreak(stack, res.shieldBreak()); // MELEE/TOOL 以外は item 側で何もしない
		stack.set(OekakiComponents.SCORE_DETAIL, ScoreText.encode(res.scores(), config.tuneOf(id))); // OP の確認用の内訳
		if (res.fallback()) DrawnItemFactory.markProvisional(stack); // ローカル判定の物には「仮鑑定」の印（後から AI で鑑定し直せる）
		else stack.set(OekakiComponents.PROVISIONAL, false); // AI の鑑定結果は引き直せない（印は必ず false）
		if (!armor) {
			HeldPose pose = NEXT_POSE.get(id);
			if (pose != null && !pose.isDefault()) stack.set(OekakiComponents.HELD_POSE, pose);
		}
		ItemStack archived = stack.copy(); // 渡すと中身が変わるので先にコピーを取る
		p.getInventory().placeItemBackInInventory(stack); // 満杯なら足元に落ちる
		try {
			dev.pixelforge.archive.ItemArchive.record(p, archived);
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("ItemArchive.record failed: {}", e.toString()); // 保存に失敗しても鑑定は成功のまま
		}
		String rank = spec.rank().name();
		LOG.info("judged: quality={} rank={} fallback={}", spec.quality(), rank, res.fallback());
		String done = rank + "ランク『" + spec.name() + "』ができた！";
		send(p, JudgeStatus.DONE, done);
		p.sendSystemMessage(Component.translatable("oekaki.judge.chat.done", rank, spec.name()));
		if (res.fallback()) notifyProvisional(p, res);
	}

	/** OP で、かつ /oekaki debug on にしている人だけ true（OP でなくなっていたら外して false）。保管庫の点数表示などに使う。 */
	public static boolean isDebug(ServerPlayer p) {
		UUID id = p.getUUID();
		if (!DEBUG.contains(id)) return false;
		if (!Commands.LEVEL_GAMEMASTERS.check(p.permissions())) { DEBUG.remove(id); return false; }
		return true;
	}

	static String failKeyOf(ClaudeClient.Kind k) { return failKey(k); }

	private static String failKey(ClaudeClient.Kind k) {
		if (k == null) return "oekaki.judge.fail.network";
		return switch (k) {
			case NO_KEY -> "oekaki.judge.fail.nokey";
			case AUTH -> "oekaki.judge.fail.auth";
			case PERMISSION -> "oekaki.judge.fail.permission";
			case NOT_FOUND -> "oekaki.judge.fail.notfound";
			case CREDIT -> "oekaki.judge.fail.credit";
			case BUSY -> "oekaki.judge.fail.busy";
			case TIMEOUT -> "oekaki.judge.fail.timeout";
			case NETWORK -> "oekaki.judge.fail.network";
			case FORMAT -> "oekaki.judge.fail.format";
		};
	}

	/** 最後に AI が使えなかった理由（/oekaki status 用）。 */
	static volatile ClaudeClient.Kind lastFailKind;
	static volatile String lastFailMsg;
	static volatile long lastFailAt;

	/** ログに HTTP コードと error.type/message を出し（キーは含まれない）、最後の失敗として覚える。 */
	static void recordFailure(ServerPlayer p, ClaudeClient.Kind k, String msg) {
		lastFailKind = k; lastFailMsg = msg; lastFailAt = System.currentTimeMillis();
		LOG.warn("AI judge failed: kind={} detail={}", k, msg == null ? "-" : msg);
	}

	/** OP にだけ、API の返答の原文（キーは含まない）を出す。 */
	private static void opDetail(ServerPlayer p, String msg) {
		if (msg == null || msg.isEmpty()) return;
		if (!Commands.LEVEL_GAMEMASTERS.check(p.permissions())) return;
		p.sendSystemMessage(Component.translatable("oekaki.judge.chat.opdetail", msg).withStyle(ChatFormatting.GRAY));
	}

	/** クリックで /oekaki rejudge を実行する [AIで鑑定し直す]。 */
	private static Component rejudgeButton() {
		Style st = Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
			.withClickEvent(new ClickEvent.RunCommand("/oekaki rejudge"))
			.withHoverEvent(new HoverEvent.ShowText(Component.translatable("oekaki.judge.chat.rejudge.hover")));
		return Component.translatable("oekaki.judge.chat.rejudge").withStyle(st);
	}

	/** 仮鑑定になった理由と、鑑定し直しのボタンをチャットに出す。 */
	private static void notifyProvisional(ServerPlayer p, ClaudeClient.JudgeResult res) {
		ClaudeClient.Kind k = res.failKind();
		recordFailure(p, k, res.failMsg());
		p.sendSystemMessage(Component.translatable("oekaki.judge.chat.provisional", Component.translatable(failKey(k))));
		opDetail(p, res.failMsg());
		if (k != ClaudeClient.Kind.NO_KEY) p.sendSystemMessage(rejudgeButton()); // キー無しのときは押しても直らないので出さない
	}

	// ---------- 鑑定し直し ----------

	/** /oekaki rejudge: メインハンドの仮鑑定アイテムを AI で鑑定し直し、同じスロットと保管庫の作品を置き換える。 */
	static void rejudgeHeld(ServerPlayer p) { heldOp(p, false); }

	/** /oekaki convert: メインハンドの描いたアイテムを、ペット⇔アイテムに変換する（1回だけ・無料）。 */
	static void convertHeld(ServerPlayer p) { heldOp(p, true); }

	/** 鑑定中に手の物が変わったので取りやめる（onSuccess から投げる）。 */
	static final class Aborted extends RuntimeException {
		Aborted() { super("held item changed", null, false, false); }
	}

	private static void heldOp(ServerPlayer p, boolean convert) {
		Inventory inv = p.getInventory();
		int slot = inv.getSelectedSlot();
		ItemStack src = inv.getItem(slot);
		byte[] before = src.isEmpty() ? null : src.get(OekakiComponents.DRAWING);
		int archiveId = -1;
		try {
			if (before != null) archiveId = dev.pixelforge.archive.ItemArchive.findIdByDrawing(p.level().getServer(), p.getUUID(), src.copy());
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("ItemArchive.findIdByDrawing failed: {}", e.toString());
		}
		final int aid = archiveId;
		MinecraftServer server = p.level().getServer();
		final ItemStack startCopy = src.copy(); // 開始時の手の物を丸ごと覚える（個数・部品とも）
		Consumer<ItemStack> apply = made -> {
			ItemStack now = inv.getItem(slot);
			// 同じスロットの今の物が、開始時と個数・部品とも完全一致の時だけ置き換える（束を分けて増やす穴を塞ぐ）
			if (startCopy.isEmpty() || !ItemStack.matches(now, startCopy)) throw new Aborted();
			inv.setItem(slot, made);
			if (aid >= 0) {
				try {
					dev.pixelforge.archive.ItemArchive.replace(server, p.getUUID(), aid, made.copy());
				} catch (RuntimeException | LinkageError e) {
					LOG.warn("ItemArchive.replace failed: {}", e.toString());
				}
			}
		};
		if (convert) convert(p, src, apply); else rejudge(p, src, apply);
	}

	/**
	 * 公開 API: 仮鑑定（PROVISIONAL）のアイテムを、その絵で AI に鑑定し直す。成功したら作り直した物（個数は source の今の個数、
	 * HELD_POSE は引き継ぎ）を onSuccess にサーバースレッドで渡す。失敗したら理由を出して何も変えない。用紙は使わない。
	 */
	public static void rejudge(ServerPlayer p, ItemStack source, Consumer<ItemStack> onSuccess) {
		if (source == null || source.isEmpty() || source.get(OekakiComponents.DRAWING) == null) {
			fail(p, "鑑定し直せるアイテムを手に持ってね");
			return;
		}
		if (Boolean.FALSE.equals(source.get(OekakiComponents.PROVISIONAL))) { // 部品なし（旧版の作品）か true だけ受け付ける
			fail(p, "AIの鑑定結果は変えられないよ");
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.rejudge.notprov"));
			return;
		}
		if (!checkBusy(p)) return;
		final int tune = config.tuneOf(p.getUUID());
		ItemStack snap = source.copy();
		ArmorSkin skin = snap.get(OekakiComponents.ARMOR_SKIN);
		int[] rgb = snap.get(OekakiComponents.DRAWING_RGB);
		Boolean petFly = snap.get(OekakiComponents.PET_FLY);
		Judge judge;
		Maker maker;
		if (skin != null) {
			judge = () -> client.judgeArmorAsync(skin, "", tune);
			maker = (res, author) -> DrawnItemFactory.createArmor(res.spec(), skin, author);
		} else if (petFly != null && rgb != null) {
			judge = () -> client.judgePetAsync(rgb, "", tune);
			maker = (res, author) -> DrawnItemFactory.createPet(res.spec(), rgb, res.fly(), author);
		} else if (rgb != null) {
			judge = () -> client.judgeAsyncRgb(rgb, "", tune);
			maker = (res, author) -> DrawnItemFactory.createRgb(res.spec(), rgb, author);
		} else {
			byte[] px = snap.get(OekakiComponents.DRAWING);
			judge = () -> client.judgeAsync(px, "", tune);
			maker = (res, author) -> DrawnItemFactory.create(res.spec(), Drawing.of(px), author);
		}
		startRework(p, source, snap, judge, maker, onSuccess, false);
	}

	/**
	 * 公開 API: 描いたアイテムを、ペットでなければペットに、ペットならアイテム（通常の絵）に変換する。何度でも行き来できる。
	 * もう一方の姿（ALT_FORM）が保存済みなら入れ替えるだけ（AI は呼ばない・個数は保存した時のまま）。無ければ AI（失敗ならローカル判定の仮鑑定）で
	 * 新しい姿を作り、今の物を ALT_FORM に入れる。防具は対象外。成功したら onSuccess にサーバースレッドで渡す。
	 */
	public static void convert(ServerPlayer p, ItemStack source, Consumer<ItemStack> onSuccess) {
		if (source == null || source.isEmpty() || source.get(OekakiComponents.DRAWING) == null) {
			fail(p, "変換できるアイテムを手に持ってね");
			return;
		}
		if (source.get(OekakiComponents.ARMOR_SKIN) != null) {
			fail(p, "防具は変換できないよ");
			return;
		}
		ItemKind curKind = kindOf(source);
		String refuse = ConvertRule.refusal(curKind, source.getCount()); // SPEC の無い旧作品は null → 断る
		if (refuse != null) { // 1組ちょうどの時だけ変換できる（束を分けて増やす穴を塞ぐ）
			fail(p, refuse);
			p.sendSystemMessage(Component.literal(refuse));
			return;
		}
		ItemStack alt = source.get(OekakiComponents.ALT_FORM);
		if (alt != null && !alt.isEmpty()) { // 入れ替えるだけ（同時に鑑定中でなければ即座に）
			if (BUSY.containsKey(p.getUUID())) { fail(p, "いま鑑定中だ。終わるまで待ってね"); return; }
			ItemStack made = alt.copy();
			made.remove(OekakiComponents.ALT_FORM);
			normalize(made); // 新しい姿は1組
			made.set(OekakiComponents.ALT_FORM, withoutAlt(source)); // 今の物（1組）を、もう一方の姿に
			try {
				onSuccess.accept(made);
			} catch (RuntimeException e) {
				LOG.warn("convert swap failed: {}", e.toString());
				return;
			}
			String to = made.get(OekakiComponents.PET_FLY) != null ? "ペット" : "アイテム";
			send(p, JudgeStatus.DONE, to + "に入れ替えた");
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.convert.swapped", to));
			return;
		}
		if (!checkBusy(p)) return;
		final int tune = config.tuneOf(p.getUUID());
		ItemStack snap = source.copy();
		int[] rgb = snap.get(OekakiComponents.DRAWING_RGB);
		if (rgb == null) rgb = Drawing.of(snap.get(OekakiComponents.DRAWING)).toArgb();
		final int[] argb = rgb;
		Judge judge;
		Maker maker;
		if (snap.get(OekakiComponents.PET_FLY) != null) { // ペット → アイテム
			judge = () -> client.judgeAsyncRgb(argb, "", tune);
			maker = (res, author) -> DrawnItemFactory.createRgb(res.spec(), argb, author);
		} else { // アイテム → ペット
			judge = () -> client.judgePetAsync(argb, "", tune);
			maker = (res, author) -> DrawnItemFactory.createPet(res.spec(), argb, res.fly(), author);
		}
		startRework(p, source, snap, judge, maker, onSuccess, true);
	}

	/** ALT_FORM を外し、個数を1組に正規化した複製（もう一方の姿に入れる今の物。入れ子にしない）。 */
	private static ItemStack withoutAlt(ItemStack s) {
		ItemStack c = s.copy();
		c.remove(OekakiComponents.ALT_FORM);
		normalize(c);
		return c;
	}

	/** 説明行の作者行（無ければ null）。 */
	private static Component authorLine(ItemStack s) {
		var lore = s.get(net.minecraft.core.component.DataComponents.LORE);
		if (lore == null) return null;
		for (Component c : lore.lines()) {
			if (c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && t.getKey().equals("oekaki.item.lore.author")) return c;
			if (AuthorLine.looksLikeAuthorLine(c.getString())) return c;
		}
		return null;
	}

	/** 元のアイテムの作者名（読めなければ null）。作り直しでは操作した人ではなく、これを引き継ぐ。 */
	private static String authorOf(ItemStack s) {
		Component line = authorLine(s);
		if (line == null) return null;
		if (line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
			&& t.getArgs().length > 0 && t.getArgs()[0] instanceof String name && !name.isBlank()) return name.strip();
		return AuthorLine.parse(line.getString());
	}

	/** 作者名が読めなかった旧作品は、元の作者行をそのまま作り直した物にコピーする。 */
	private static void carryAuthorLine(ItemStack made, ItemStack from) {
		Component orig = authorLine(from);
		if (orig == null || authorLine(made) != null) return;
		var lore = made.get(net.minecraft.core.component.DataComponents.LORE);
		java.util.List<Component> lines = new java.util.ArrayList<>();
		if (lore != null) lines.addAll(lore.lines());
		lines.add(orig);
		made.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lines));
	}

	private static ItemKind kindOf(ItemStack s) {
		ItemSpec sp = s.get(OekakiComponents.SPEC);
		return sp == null ? null : sp.kind();
	}

	/** 個数をその種類の1組にそろえる（THROWABLE 16・FOOD 4・他 1）。 */
	private static void normalize(ItemStack s) {
		ItemKind k = kindOf(s);
		if (k != null) s.setCount(ConvertRule.unit(k));
	}

	private static void startRework(ServerPlayer p, ItemStack source, ItemStack snap, Judge judge, Maker maker,
									Consumer<ItemStack> onSuccess, boolean convert) {
		MinecraftServer server = p.level().getServer();
		UUID id = p.getUUID();
		Job job = new Job();
		BUSY.put(id, job);
		LAST_ACCEPTED.put(id, System.currentTimeMillis());
		send(p, JudgeStatus.JUDGING, "鑑定中…");
		String author = p.getName().getString();
		judge.run().whenComplete((res, err) -> server.execute(() -> {
			try {
				finishRejudge(server, id, job, source, snap, maker, author, res, err, onSuccess, convert);
			} catch (RuntimeException e) {
				LOG.warn("rework finish failed: {}", e.toString());
			}
		}));
	}

	private static void finishRejudge(MinecraftServer server, UUID id, Job job, ItemStack source, ItemStack snap, Maker maker,
									  String author, ClaudeClient.JudgeResult res, Throwable err, Consumer<ItemStack> onSuccess, boolean convert) {
		if (BUSY.get(id) != job) return;
		BUSY.remove(id);
		ServerPlayer p = server.getPlayerList().getPlayer(id);
		if (p == null || p.hasDisconnected() || p.isRemoved()) return;
		if (res == null || err != null || (res.fallback() && !convert)) { // また AI が使えなかった: 何も変えない（変換は仮鑑定で作る）
			ClaudeClient.Kind k = res == null ? null : res.failKind();
			if (res != null) recordFailure(p, k, res.failMsg());
			fail(p, "AIにつながらなかったので、仮鑑定のままだよ");
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.rejudge.stillfailed", Component.translatable(failKey(k))));
			if (res != null) opDetail(p, res.failMsg());
			if (k != ClaudeClient.Kind.NO_KEY) p.sendSystemMessage(rejudgeButton());
			return;
		}
		if (!ItemStack.matches(source, snap)) { // 開始時と完全一致でなければ取りやめ（個数は覚えた複製から決める）
			fail(p, "鑑定中に持ち替えたので取りやめたよ");
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.rejudge.moved"));
			return;
		}
		ItemStack made;
		try {
			made = maker.make(res, authorOf(snap)); // 作者は元の作品から引き継ぐ（操作した人に書き換えない）
			carryAuthorLine(made, snap);
		} catch (RuntimeException e) {
			LOG.warn("rejudge create failed: {}", e.toString());
			fail(p, "アイテムを作れなかったよ。もう一度どうぞ");
			return;
		}
		DrawnItemFactory.setShieldBreak(made, res.shieldBreak()); // 作り直すと外れるので付け直す（アイテムになる時だけ意味がある）
		made.set(OekakiComponents.SCORE_DETAIL, ScoreText.encode(res.scores(), config.tuneOf(id)));
		if (convert) {
			// 今の物を、もう一方の姿（ALT_FORM）として持たせる。持ち方は引き継がない・個数は新しい姿の1組
			ItemKind wk = kindOf(snap);
			if (wk == null || snap.getCount() != ConvertRule.unit(wk)) { // 1組でなければ増やさない（SPEC なしも取りやめ）
				fail(p, "束が変わったので、変換しなかったよ");
				return;
			}
			normalize(made);
			if (res.fallback()) DrawnItemFactory.markProvisional(made); else made.set(OekakiComponents.PROVISIONAL, false);
			made.set(OekakiComponents.ALT_FORM, withoutAlt(snap));
		} else {
			made.set(OekakiComponents.PROVISIONAL, false); // AI の結果は引き直せない
			ItemStack cur = snap; // 個数・持ち方・ALT_FORM は開始時の複製（＝今の物）から決める
			made.setCount(Math.max(1, Math.min(cur.getCount(), made.getMaxStackSize())));
			ItemStack altForm = cur.get(OekakiComponents.ALT_FORM); // もう一方の姿は保つ（鑑定し直すのは今の姿だけ）
			if (altForm != null && !altForm.isEmpty()) made.set(OekakiComponents.ALT_FORM, altForm.copy());
			HeldPose hp = cur.get(OekakiComponents.HELD_POSE);
			if (hp != null && !hp.isDefault() && made.get(OekakiComponents.ARMOR_SKIN) == null && made.get(OekakiComponents.PET_FLY) == null) {
				made.set(OekakiComponents.HELD_POSE, hp);
			}
		}
		ItemSpec spec = res.spec();
		String rank = spec.rank().name();
		LOG.info("rejudged: quality={} rank={}", spec.quality(), rank);
		try {
			onSuccess.accept(made);
		} catch (Aborted e) {
			fail(p, "鑑定中に持ち替えたので取りやめたよ");
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.rejudge.moved"));
			return;
		} catch (RuntimeException e) {
			LOG.warn("rejudge onSuccess failed: {}", e.toString());
			return;
		}
		if (convert) {
			String to = made.get(OekakiComponents.PET_FLY) != null ? "ペット" : "アイテム";
			send(p, JudgeStatus.DONE, to + "になった！ " + rank + "ランク『" + spec.name() + "』");
			p.sendSystemMessage(Component.translatable("oekaki.judge.chat.convert.done", to, rank, spec.name()));
			if (res.fallback()) notifyProvisional(p, res);
			return;
		}
		send(p, JudgeStatus.DONE, rank + "ランク『" + spec.name() + "』に鑑定し直した！");
		p.sendSystemMessage(Component.translatable("oekaki.judge.chat.rejudge.done", rank, spec.name()));
	}

	private static Item paperItem() {
		return BuiltInRegistries.ITEM.getValue(OekakiIds.MAGIC_PAPER);
	}

	private static boolean isPaper(ItemStack s) {
		return !s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).equals(OekakiIds.MAGIC_PAPER);
	}

	private static boolean consumePaper(ServerPlayer p) {
		Inventory inv = p.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (isPaper(s)) {
				s.shrink(1);
				inv.setChanged();
				return true;
			}
		}
		return false;
	}

	private static void refund(ServerPlayer p, boolean creative) {
		if (creative) return;
		p.getInventory().placeItemBackInInventory(new ItemStack(paperItem()));
	}

	private static void fail(ServerPlayer p, String text) { send(p, JudgeStatus.FAILED, text); }

	private static void send(ServerPlayer p, int state, String text) {
		ServerPlayNetworking.send(p, new JudgeStatus(state, text));
	}

	private JudgeService() {}
}
