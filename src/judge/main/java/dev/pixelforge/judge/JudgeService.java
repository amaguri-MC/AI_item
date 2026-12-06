package dev.pixelforge.judge;

import dev.pixelforge.common.OekakiIds;
import dev.pixelforge.common.OekakiPayloads.JudgeStatus;
import dev.pixelforge.common.OekakiPayloads.SubmitDrawing;
import dev.pixelforge.colors.ColorUnlocks;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.item.DrawnItemFactory;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** SubmitDrawing の検証→用紙消費→非同期鑑定→アイテムを渡す。状態はすべてサーバースレッドで触る。 */
final class JudgeService {
	static final Logger LOG = LoggerFactory.getLogger("oekaki-judge");
	static final long COOLDOWN_MS = 5000;

	/** 鑑定中の仕事。プレイヤーごとに1件まで。 */
	private static final class Job {}

	private static final Map<UUID, Job> BUSY = new HashMap<>();
	private static final Map<UUID, Long> LAST_ACCEPTED = new HashMap<>();

	static JudgeConfig config;
	static ClaudeClient client;

	static void init(JudgeConfig cfg) {
		config = cfg;
		client = new ClaudeClient(cfg);
	}

	static void onDisconnect(ServerPlayer p) {
		BUSY.remove(p.getUUID()); // 鑑定中なら結果は捨てられる
	}

	static void onStopped() {
		BUSY.clear();
		LAST_ACCEPTED.clear();
	}

	static void onSubmit(ServerPlayer p, SubmitDrawing payload) {
		MinecraftServer server = p.level().getServer();
		UUID id = p.getUUID();
		byte[] px = payload.pixels();

		// 同時実行・連投
		if (BUSY.containsKey(id)) { fail(p, "いま鑑定中だ。終わるまで待ってね"); return; }
		long now = System.currentTimeMillis();
		Long last = LAST_ACCEPTED.get(id);
		if (last != null && now - last < COOLDOWN_MS) {
			long wait = (COOLDOWN_MS - (now - last) + 999) / 1000;
			fail(p, "続けては出せないよ。あと" + wait + "秒待ってね");
			return;
		}

		// サイズ・色
		if (px == null || px.length != Drawing.SIZE * Drawing.SIZE) { fail(p, "絵のデータが正しくないよ"); return; }
		boolean creative = ColorUnlocks.isCreativeLike(p);
		int mask = ColorUnlocks.allowedMask(p);
		for (byte b : px) {
			if (b == -1) continue;
			if (b < 0 || b > 15) { fail(p, "絵のデータが正しくないよ"); return; }
			if (((mask >> b) & 1) == 0) { fail(p, "まだ使えない色が入っているよ"); return; }
		}

		// 用紙（鑑定前に消費）
		if (!creative && !consumePaper(p)) { fail(p, "お絵かき用紙が足りないよ"); return; }

		Job job = new Job();
		BUSY.put(id, job);
		LAST_ACCEPTED.put(id, now);
		send(p, JudgeStatus.JUDGING, "鑑定中…");

		String hint = payload.hint() == null ? "" : payload.hint();
		byte[] copy = px.clone();
		String author = p.getName().getString();
		client.judgeAsync(copy, hint).whenComplete((res, err) -> server.execute(() -> {
			try {
				finish(server, id, job, creative, copy, author, res, err);
			} catch (RuntimeException e) {
				LOG.warn("judge finish failed: {}", e.toString());
			}
		}));
	}

	private static void finish(MinecraftServer server, UUID id, Job job, boolean creative, byte[] px, String author,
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
			stack = DrawnItemFactory.create(spec, Drawing.of(px), author);
		} catch (RuntimeException e) {
			LOG.warn("DrawnItemFactory.create failed: {}", e.toString());
			refund(p, creative);
			fail(p, "アイテムを作れなかったよ。用紙は返したから、もう一度どうぞ");
			return;
		}
		p.getInventory().placeItemBackInInventory(stack); // 満杯なら足元に落ちる
		String done = "「" + spec.name() + "」ができた！";
		send(p, JudgeStatus.DONE, done);
		p.sendSystemMessage(Component.translatable("oekaki.judge.chat.done", spec.name()));
		if (res.fallback()) p.sendSystemMessage(Component.translatable("oekaki.judge.chat.fallback"));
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
