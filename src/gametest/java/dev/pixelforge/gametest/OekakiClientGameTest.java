package dev.pixelforge.gametest;

import dev.pixelforge.common.OekakiAttachments;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.common.OekakiPayloads;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.core.Palette;
import dev.pixelforge.item.DrawnItemFactory;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** 実機の通し確認。ログは OEKAKI_TEST、スクショは run/screenshots。CI にはキーが無いのでローカル判定になる。 */
public class OekakiClientGameTest implements FabricClientGameTest {
	private static void log(String fmt, Object... a) { System.out.println("OEKAKI_TEST " + String.format(fmt, a)); }

	/** 赤い刃・茶色の柄の斜めの剣。 */
	static Drawing sword() {
		Drawing d = new Drawing();
		for (int i = 6; i < 26; i++) { d.set(i, 31 - i, Palette.RED); d.set(i + 1, 31 - i, Palette.RED); }
		for (int i = 2; i < 7; i++) d.set(i, 31 - i, Palette.BROWN);
		for (int i = 3; i < 9; i++) d.set(i, 27 - (i - 3) + 3, Palette.BLACK);
		return d;
	}

	/** 赤い丸（りんご）。 */
	static Drawing apple() {
		Drawing d = new Drawing();
		for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
			int dx = x - 16, dy = y - 17;
			if (dx * dx + dy * dy <= 100) d.set(x, y, Palette.RED);
		}
		d.set(16, 5, Palette.BROWN); d.set(16, 6, Palette.BROWN); d.set(17, 4, Palette.GREEN);
		return d;
	}

	static int countDrawn(ServerPlayer p) {
		int n = 0;
		for (int i = 0; i < p.getInventory().getContainerSize(); i++)
			if (p.getInventory().getItem(i).has(OekakiComponents.SPEC)) n++;
		return n;
	}

	static int countRgb(ServerPlayer p) {
		int n = 0;
		for (int i = 0; i < p.getInventory().getContainerSize(); i++)
			if (p.getInventory().getItem(i).has(OekakiComponents.DRAWING_RGB)) n++;
		return n;
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder()
				.setUseConsistentSettings(false)
				.adjustSettings(c -> { c.setSeed("20261206"); c.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL); c.setAllowCommands(true); })
				.create()) {
			var server = sp.getServer();
			sp.getConnection().waitForChunksRender();
			server.runCommand("gamerule send_command_feedback false");
			server.runCommand("time set 1000");
			server.runCommand("difficulty peaceful");
			context.takeScreenshot("00_spawn");

			// 1) 初期の色は白・黒だけ → 赤い染料を持つと解放
			int before = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getAttachedOrElse(OekakiAttachments.UNLOCKED_COLORS, 0) | OekakiAttachments.DEFAULT_COLORS);
			log("colors before=%s", Integer.toBinaryString(before));
			server.runCommand("execute as @p run give @s minecraft:red_dye");
			server.runCommand("execute as @p run give @s minecraft:brown_dye");
			server.runCommand("execute as @p run give @s minecraft:green_dye");
			context.waitTicks(50);
			int after = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getAttachedOrElse(OekakiAttachments.UNLOCKED_COLORS, 0));
			log("colors after=%s red=%s", Integer.toBinaryString(after), (after & (1 << Palette.RED)) != 0 ? "OK" : "NG");
			context.takeScreenshot("01_unlock_message");

			// 2) キャンバスを開く（サバイバル表示）
			server.runOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				ServerPlayNetworking.send(p, new OekakiPayloads.OpenCanvas(after | OekakiAttachments.DEFAULT_COLORS, false));
			});
			context.waitTicks(20);
			context.takeScreenshot("02_canvas_survival");
			context.runOnClient(mc -> mc.gui.setScreen(null));

			// 3) 用紙なしで送る → 拒否
			byte[] sw = sword().toBytes();
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawing(sw, "炎の剣")));
			context.waitTicks(20);
			Integer n0 = server.computeOnServer(s -> Integer.valueOf(countDrawn(s.getPlayerList().getPlayers().get(0))));
			log("no paper -> drawn=%d (expect 0)", n0);
			context.takeScreenshot("03_no_paper");

			// 4) 用紙を持って送る → ローカル判定で剣ができ、用紙が減る
			server.runCommand("execute as @p run give @s oekaki:magic_paper 2");
			context.waitTicks(130); // 連投制限 5 秒
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawing(sw, "炎の剣")));
			context.waitTicks(10);
			context.takeScreenshot("04_judging");
			context.waitTicks(200);
			String got = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				StringBuilder b = new StringBuilder();
				for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (st.has(OekakiComponents.SPEC)) b.append(st.get(OekakiComponents.SPEC).kind()).append(' ').append(st.getHoverName().getString()).append("; ");
				}
				return b.toString();
			});
			log("after submit: %s", got);
			context.takeScreenshot("05_done");

			// 4b) キー無し → 仮鑑定の印。/oekaki rejudge しても（キー無しなので）失敗して何も変わらない
			String prov = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				for (int i = 0; i < 36; i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (st.has(OekakiComponents.SPEC)) { p.getInventory().setSelectedSlot(i); return "provisional=" + st.get(OekakiComponents.PROVISIONAL) + " name=" + st.getHoverName().getString(); }
				}
				return "none";
			});
			log("provisional after local judge: %s", prov);
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki rejudge");
			context.waitTicks(120);
			String prov2 = server.computeOnServer(s -> {
				ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem();
				return "provisional=" + st.get(OekakiComponents.PROVISIONAL) + " name=" + st.getHoverName().getString();
			});
			log("after rejudge without key: %s", prov2);
			context.takeScreenshot("05a_rejudge_failed_chat");
			// 4c) アイテム → ペットに変換（1回だけ）。2回目は断られる
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki convert");
			context.waitTicks(150);
			String conv1 = server.computeOnServer(s -> {
				ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem();
				return "kind=" + (st.has(OekakiComponents.SPEC) ? st.get(OekakiComponents.SPEC).kind() : null) + " petFly=" + st.get(OekakiComponents.PET_FLY) + " converted=" + st.get(OekakiComponents.CONVERTED) + " name=" + st.getHoverName().getString();
			});
			log("after convert: %s", conv1);
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki convert");
			context.waitTicks(60);
			String conv2 = server.computeOnServer(s -> {
				ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem();
				return "kind=" + (st.has(OekakiComponents.SPEC) ? st.get(OekakiComponents.SPEC).kind() : null) + " name=" + st.getHoverName().getString() + " hasAlt=" + st.has(OekakiComponents.ALT_FORM);
			});
			log("second convert (expect back to the same MELEE as before): %s (before: %s)", conv2, prov);
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki convert");
			context.waitTicks(20);
			String conv3 = server.computeOnServer(s -> {
				ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem();
				return "kind=" + (st.has(OekakiComponents.SPEC) ? st.get(OekakiComponents.SPEC).kind() : null) + " name=" + st.getHoverName().getString();
			});
			log("third convert (expect the same PET as first, no AI): %s (first: %s)", conv3, conv1);

			// 4c2) 1組の規則: 投げ物16個 → ペット → 投げ物16個。15個の束は断られる（増殖しない）
			server.runOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				ItemSpec ts = new ItemSpec(ItemKind.THROWABLE, "テスト石", "テスト用", 3, 1.0, 1, 0, List.of(), 40);
				p.getInventory().setItem(p.getInventory().getSelectedSlot(), DrawnItemFactory.create(ts, sword(), "テスト"));
			});
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki convert");
			context.waitTicks(150);
			String t1 = server.computeOnServer(s -> { ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem(); return st.get(OekakiComponents.SPEC).kind() + " x" + st.getCount(); });
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki convert");
			context.waitTicks(20);
			String t2 = server.computeOnServer(s -> { ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem(); return st.get(OekakiComponents.SPEC).kind() + " x" + st.getCount(); });
			server.runOnServer(s -> s.getPlayerList().getPlayers().get(0).getMainHandItem().shrink(1));
			context.waitTicks(110);
			server.runCommand("execute as @p run oekaki convert");
			context.waitTicks(20);
			String t3 = server.computeOnServer(s -> { ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem(); return st.get(OekakiComponents.SPEC).kind() + " x" + st.getCount(); });
			log("set rule: 16 throw -> %s -> %s ; after shrink to 15 and convert -> %s (expect THROWABLE x15, refused)", t1, t2, t3);

			// 4d) 隠し補正: +40 を付けて同じ剣を鑑定 → ランクが上がる（最初の剣と比べる）。用紙を足してから
			String pname = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getName().getString());
			server.runCommand("oekaki tune " + pname + " 40");
			server.runCommand("execute as @p run give @s oekaki:magic_paper 1");
			context.waitTicks(110);
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawing(sw, "炎の剣")));
			context.waitTicks(200);
			String boosted = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				StringBuilder b = new StringBuilder();
				for (int i = 0; i < 36; i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (st.has(OekakiComponents.SPEC) && st.get(OekakiComponents.SPEC).kind() == ItemKind.MELEE)
						b.append(st.get(OekakiComponents.SPEC).rank()).append(" dmg=").append(st.get(OekakiComponents.SPEC).damage()).append(" eff=").append(st.get(OekakiComponents.SPEC).effects().size()).append("; ");
				}
				return b.toString();
			});
			log("boost +40 (sword ranks in inventory, boosted one last): %s", boosted);
			server.runCommand("oekaki tune " + pname + " 0");

			// 5) 使っていない色（青）を混ぜた絵は拒否
			Drawing bad = sword(); bad.set(0, 0, Palette.BLUE);
			byte[] bb = bad.toBytes();
			context.waitTicks(110);
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawing(bb, "")));
			context.waitTicks(40);
			Integer n1 = server.computeOnServer(s -> Integer.valueOf(countDrawn(s.getPlayerList().getPlayers().get(0))));
			log("locked color -> drawn=%d (expect 1)", n1);

			// 5b) 保管庫: 一覧を開いて撮る → サバイバルでダイヤ無しは取り出せない → ダイヤを持つと取り出せる
			server.runCommand("execute as @p run oekaki item list");
			context.waitTicks(20);
			context.takeScreenshot("05b_archive_list");
			context.runOnClient(mc -> mc.gui.setScreen(null));
			java.util.UUID me = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getUUID());
			Integer a0 = server.computeOnServer(s -> Integer.valueOf(countDrawn(s.getPlayerList().getPlayers().get(0))));
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.ArchiveAction(me, OekakiPayloads.ArchiveAction.TAKE, 0, 1)));
			context.waitTicks(10);
			Integer a1 = server.computeOnServer(s -> Integer.valueOf(countDrawn(s.getPlayerList().getPlayers().get(0))));
			log("archive take without diamonds -> %s", a1.equals(a0) ? "refused OK" : "NG given");
			server.runCommand("execute as @p run give @s minecraft:diamond 16");
			context.waitTicks(10);
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.ArchiveAction(me, OekakiPayloads.ArchiveAction.TAKE, 0, 1)));
			context.waitTicks(10);
			String a2 = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				int dia = 0;
				for (int i = 0; i < 36; i++) { ItemStack st = p.getInventory().getItem(i); if (st.is(net.minecraft.world.item.Items.DIAMOND)) dia += st.getCount(); }
				return "drawn=" + countDrawn(p) + " diamondsLeft=" + dia;
			});
			log("archive take with diamonds -> before drawn=%d, after %s", a0, a2);

			// 6) 7種類を直接作ってホットバーに並べ、見た目を撮る
			server.runCommand("clear @p");
			server.runCommand("execute as @p at @s run fill ~-4 ~-1 ~-4 ~4 ~-1 ~4 minecraft:smooth_stone");
			server.runCommand("execute as @p at @s run fill ~-4 ~ ~-4 ~4 ~4 ~4 minecraft:air");
			server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");
			server.runOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				ItemKind[] kinds = ItemKind.values();
				for (int i = 0; i < kinds.length; i++) {
					ItemSpec spec = new ItemSpec(kinds[i], "テスト" + i, "テスト用", 5, 1.6, 200, 20,
						List.of(new dev.pixelforge.core.Effect(dev.pixelforge.core.EffectType.values()[i * 2 % dev.pixelforge.core.EffectType.values().length], 2)));
					Drawing dr = kinds[i] == ItemKind.FOOD ? apple() : sword();
					p.getInventory().setItem(i, DrawnItemFactory.create(spec, dr, "テスト"));
				}
				p.getInventory().setSelectedSlot(0);
			});
			context.waitTicks(20);
			context.takeScreenshot("06_hotbar_firstperson");
			// 持ち方の調整（回転45・反転・1.5倍・右上へ）を手のアイテムに反映 → 一人称で撮る
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SetHeldPose(45, true, 1.5f, 3f, 3f, 0f, true)));
			context.waitTicks(20);
			String pose = server.computeOnServer(s -> {
				ItemStack st = s.getPlayerList().getPlayers().get(0).getMainHandItem();
				return String.valueOf(st.get(OekakiComponents.HELD_POSE));
			});
			log("held pose: %s", pose);
			context.takeScreenshot("06b_pose_firstperson");
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SetHeldPose(0, false, 1f, 0f, 0f, 0f, true)));
			context.waitTicks(10);
			// 持ち方だけ直す画面: /oekaki pose → 傾き右3回・ひねり右3回 → 撮る → 決定 → 手のアイテムに入る
			server.runCommand("execute as @p run oekaki pose");
			context.waitTicks(10);
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldYawForTest(0));
			context.waitTicks(3);
			context.takeScreenshot("06c_pose_editor_default");
			for (int k = 0; k < 3; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.poseEditorActionForTest(14));
			context.waitTicks(3);
			context.takeScreenshot("06d_pose_editor_tilt_right3");
			for (int k = 0; k < 3; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.poseEditorActionForTest(16));
			context.waitTicks(3);
			context.takeScreenshot("06e_pose_editor_twist_right3");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.poseEditorActionForTest(-1));
			context.waitTicks(10);
			String pose2 = server.computeOnServer(s -> String.valueOf(s.getPlayerList().getPlayers().get(0).getMainHandItem().get(OekakiComponents.HELD_POSE)));
			log("pose editor applied: %s", pose2);
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(10);
			context.takeScreenshot("06f_pose_editor_result_3rd");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SetHeldPose(0, false, 1f, 0f, 0f, 0f, true)));
			context.waitTicks(10);
			server.runCommand("execute as @p run item replace entity @s weapon.offhand with minecraft:diamond_sword");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(10);
			context.takeScreenshot("07_thirdperson_front");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			context.waitTicks(10);
			context.takeScreenshot("07b_thirdperson_back");
			server.runOnServer(s -> s.getPlayerList().getPlayers().get(0).getInventory().setSelectedSlot(4));
			context.waitTicks(10);
			context.takeScreenshot("07c_thirdperson_back_food");
			server.runOnServer(s -> s.getPlayerList().getPlayers().get(0).getInventory().setSelectedSlot(0));
			server.runCommand("execute as @p run item replace entity @s weapon.offhand with minecraft:air");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 55");
			server.runOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				p.drop(p.getInventory().getItem(5).copy(), false);
			});
			context.waitTicks(30);
			context.takeScreenshot("08_dropped");

			// 6c) 盾割り: ハンマーに付けると WEAPON の盾無効化が入る。剣（付けない）は 0
			String sb = server.computeOnServer(s -> {
				ItemSpec hs = new ItemSpec(ItemKind.TOOL, "テストハンマー", "テスト用", 6, 1.0, 300, 0, List.of(), 60);
				ItemStack hammer = DrawnItemFactory.create(hs, sword(), "テスト");
				DrawnItemFactory.setShieldBreak(hammer, true);
				ItemSpec ss = new ItemSpec(ItemKind.MELEE, "テスト剣", "テスト用", 6, 1.6, 300, 0, List.of(), 60);
				ItemStack swordStack = DrawnItemFactory.create(ss, sword(), "テスト");
				DrawnItemFactory.setShieldBreak(swordStack, false);
				var hw = hammer.get(net.minecraft.core.component.DataComponents.WEAPON);
				var swW = swordStack.get(net.minecraft.core.component.DataComponents.WEAPON);
				return "hammer=" + (hw == null ? "null" : hw.disableBlockingForSeconds()) + " sword=" + (swW == null ? "null" : swW.disableBlockingForSeconds())
					+ " flag=" + hammer.get(OekakiComponents.SHIELD_BREAK);
			});
			log("shield break: %s", sb);

			// 6a) 遠距離武器（炎・雷）を撃って、弾の見た目と軌跡を撮る（保管庫の画面が開き直っていたら閉じる）
			context.runOnClient(mc -> mc.gui.setScreen(null));
			context.waitTicks(5);
			for (dev.pixelforge.core.EffectType et : new dev.pixelforge.core.EffectType[] {dev.pixelforge.core.EffectType.FIRE, dev.pixelforge.core.EffectType.LIGHTNING}) {
				server.runOnServer(s -> {
					ServerPlayer p = s.getPlayerList().getPlayers().get(0);
					ItemSpec spec = new ItemSpec(ItemKind.RANGED, "テスト弓", "テスト用", 5, 1.6, 200, 10,
						List.of(new dev.pixelforge.core.Effect(et, 2)), 60);
					p.getInventory().setItem(p.getInventory().getSelectedSlot(), DrawnItemFactory.create(spec, sword(), "テスト"));
				});
				server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 -5");
				context.waitTicks(15);
				context.runOnClient(mc -> mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND));
				context.waitTicks(4);
				context.takeScreenshot("06a_shot_" + et.name().toLowerCase());
				context.waitTicks(30);
			}

			// 6b) サバイバルで色無制限の絵を送る → 拒否
			int[] grad = new int[1024];
			for (int y = 4; y < 28; y++) for (int x = 4; x < 28; x++) grad[y * 32 + x] = 0xFF000000 | ((x * 8) << 16) | ((y * 8) << 8) | 0x80;
			Integer s0 = server.computeOnServer(s -> Integer.valueOf(countRgb(s.getPlayerList().getPlayers().get(0))));
			context.waitTicks(110);
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawingRgb(grad, "")));
			context.waitTicks(40);
			Integer s1 = server.computeOnServer(s -> Integer.valueOf(countRgb(s.getPlayerList().getPlayers().get(0))));
			log("rgb in survival -> %s", s1.equals(s0) ? "rejected OK" : "NG accepted");

			// 7) クリエイティブのキャンバス（全色）
			server.runCommand("gamemode creative @p");
			server.runOnServer(s -> ServerPlayNetworking.send(s.getPlayerList().getPlayers().get(0), new OekakiPayloads.OpenCanvas(0xFFFF, true)));
			context.waitTicks(20);
			context.takeScreenshot("09_canvas_creative");
			context.runOnClient(mc -> mc.gui.setScreen(null));

			// 8) クリエで色無制限の絵を送る → DRAWING_RGB つきのアイテム
			server.runCommand("clear @p");
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawingRgb(grad, "虹の盾")));
			context.waitTicks(200);
			String rgb = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				StringBuilder b = new StringBuilder();
				for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (st.has(OekakiComponents.SPEC)) b.append(st.get(OekakiComponents.SPEC).rank()).append(' ')
						.append(st.getHoverName().getString()).append(" rgb=").append(st.has(OekakiComponents.DRAWING_RGB)).append("; ");
				}
				return b.toString();
			});
			log("rgb in creative: %s", rgb);
			server.runOnServer(s -> s.getPlayerList().getPlayers().get(0).getInventory().setSelectedSlot(0));
			context.waitTicks(20);
			context.takeScreenshot("10_rgb_item");

			// 9) 防具モード: 頭と胴を描いて着る
			server.runCommand("clear @p");
			for (dev.pixelforge.core.ArmorSlot slot : new dev.pixelforge.core.ArmorSlot[] {dev.pixelforge.core.ArmorSlot.HEAD, dev.pixelforge.core.ArmorSlot.CHEST}) {
				int[] tex = new int[dev.pixelforge.core.ArmorSkin.W * dev.pixelforge.core.ArmorSkin.H];
				for (int y = 0; y < dev.pixelforge.core.ArmorSkin.H; y++) for (int x = 0; x < dev.pixelforge.core.ArmorSkin.W; x++) {
					boolean stripe = ((x / 4) + (y / 4)) % 2 == 0;
					tex[y * dev.pixelforge.core.ArmorSkin.W + x] = stripe ? 0xFFE0A030 : 0xFF3050C0;
				}
				dev.pixelforge.core.ArmorSkin skin = dev.pixelforge.core.ArmorSkin.of(slot, tex);
				context.waitTicks(110);
				context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitArmor(slot.ordinal(), skin.palette(), skin.indices(), "")));
				context.waitTicks(200);
			}
			String armor = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				StringBuilder b = new StringBuilder();
				for (int i = 0; i < 36; i++) { // 持ち物だけ（36 以降は防具スロット）
					ItemStack st = p.getInventory().getItem(i);
					if (!st.has(OekakiComponents.ARMOR_SKIN)) continue;
					b.append(st.get(OekakiComponents.ARMOR_SKIN).slot()).append(' ').append(st.get(OekakiComponents.SPEC).rank()).append(' ').append(st.getHoverName().getString()).append("; ");
					net.minecraft.world.entity.EquipmentSlot es = st.get(OekakiComponents.ARMOR_SKIN).slot() == dev.pixelforge.core.ArmorSlot.HEAD
						? net.minecraft.world.entity.EquipmentSlot.HEAD : net.minecraft.world.entity.EquipmentSlot.CHEST;
					p.setItemSlot(es, st.copy());
					p.getInventory().setItem(i, ItemStack.EMPTY);
				}
				return b.toString();
			});
			log("armor: %s", armor);
			context.waitTicks(5);
			Integer av = server.computeOnServer(s -> Integer.valueOf(s.getPlayerList().getPlayers().get(0).getArmorValue()));
			log("armorValue=%d", av);
			server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(20);
			context.takeScreenshot("11_armor_front");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			context.waitTicks(10);
			context.takeScreenshot("12_armor_back");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

			// 9c) ペット: 鳥っぽい絵（下に塗りなし）と犬っぽい絵（脚あり）を描いて持つ → 実体が出る
			for (int kind = 0; kind < 2; kind++) {
				int[] pet = new int[1024];
				for (int y = 8; y < 20; y++) for (int x = 8; x < 24; x++) pet[y * 32 + x] = kind == 0 ? 0xFF4A90D9 : 0xFFB5651D;
				pet[12 * 32 + 20] = 0xFF111111;
				if (kind == 1) for (int y = 20; y < 28; y++) { pet[y * 32 + 10] = 0xFF8B4513; pet[y * 32 + 21] = 0xFF8B4513; }
				else for (int x = 2; x < 8; x++) { pet[(10 + x / 2) * 32 + x] = 0xFF7FB3E6; pet[(10 + x / 2) * 32 + 31 - x] = 0xFF7FB3E6; }
				context.waitTicks(110);
				context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SubmitPet(pet, "")));
				context.waitTicks(200);
			}
			String pets = server.computeOnServer(s -> {
				ServerPlayer p = s.getPlayerList().getPlayers().get(0);
				StringBuilder b = new StringBuilder();
				for (int i = 0; i < 36; i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (st.has(OekakiComponents.PET_FLY)) b.append(st.getHoverName().getString()).append(" fly=").append(st.get(OekakiComponents.PET_FLY)).append("; ");
				}
				int n = 0;
				for (net.minecraft.world.entity.Entity e : p.level().getEntities((net.minecraft.world.entity.Entity) null, p.getBoundingBox().inflate(16), e -> true))
					if ("oekaki:drawn_pet".equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString())) n++;
				return b + "petEntities=" + n;
			});
			log("pets: %s", pets);
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(30);
			context.takeScreenshot("11c_pet_front");
			context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

			// 9b) 白いアイテムを黒背景で、持ち方パネルを開いて撮る
			int[] white = new int[32 * 32];
			for (int i = 6; i < 26; i++) { white[(31 - i) * 32 + i] = 0xFFF0F0F0; white[(31 - i) * 32 + i + 1] = 0xFFC8C8D0; }
			for (int i = 2; i < 7; i++) white[(31 - i) * 32 + i] = 0xFF8B5A2B;
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openItemForTest(true, white, true, 2));
			context.waitTicks(20);
			context.takeScreenshot("12b_canvas_held_panel_black_bg");
			// 位置ボタン: 右を4回 → 上を4回、それぞれ撮る（プレビューで押した向きに動くか）
			for (int k = 0; k < 4; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(6));
			context.waitTicks(5);
			context.takeScreenshot("12c_held_right4");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			for (int k = 0; k < 4; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(7));
			context.waitTicks(5);
			context.takeScreenshot("12d_held_up4");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(1));
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(1));
			context.waitTicks(5);
			context.takeScreenshot("12e_held_rotright30");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldYawForTest(0));
			context.waitTicks(3);
			context.takeScreenshot("12f_front_default");
			for (int k = 0; k < 4; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(6));
			context.waitTicks(3);
			context.takeScreenshot("12g_front_right4");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			for (int k = 0; k < 4; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(7));
			context.waitTicks(3);
			context.takeScreenshot("12h_front_up4");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			// 真横（yaw 90）から 既定・奥4回・手前4回
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldYawForTest(90));
			context.waitTicks(3);
			context.takeScreenshot("12i_side_default");
			for (int k = 0; k < 4; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(10));
			context.waitTicks(3);
			context.takeScreenshot("12j_side_back4");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			for (int k = 0; k < 4; k++) context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(11));
			context.waitTicks(3);
			context.takeScreenshot("12k_side_front4");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldActionForTest(9));
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.heldYawForTest(30));
			context.runOnClient(mc -> ClientPlayNetworking.send(new OekakiPayloads.SetHeldPose(0, false, 1f, 0f, 0f, 0f, false)));
			context.runOnClient(mc -> mc.gui.setScreen(null));

			// 10) 防具の3D画面（胴に市松、正面と斜め、マネキンあり）と展開図
			int[] tex3 = new int[dev.pixelforge.core.ArmorSkin.W * dev.pixelforge.core.ArmorSkin.H];
			for (int y = 0; y < dev.pixelforge.core.ArmorSkin.H; y++) for (int x = 0; x < dev.pixelforge.core.ArmorSkin.W; x++)
				tex3[y * dev.pixelforge.core.ArmorSkin.W + x] = ((x / 4) + (y / 4)) % 2 == 0 ? 0xFFE0A030 : 0xFF3050C0;
			int[] tex3c = dev.pixelforge.core.ArmorSkin.of(dev.pixelforge.core.ArmorSlot.CHEST, tex3).argb();
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(true, 1, dev.pixelforge.core.ArmorSlot.CHEST.ordinal(), tex3c, 0, 0));
			context.waitTicks(20);
			context.takeScreenshot("13_armor3d_front");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(true, 1, dev.pixelforge.core.ArmorSlot.CHEST.ordinal(), tex3c, 35, 25));
			context.waitTicks(20);
			context.takeScreenshot("14_armor3d_angle");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(true, 1, dev.pixelforge.core.ArmorSlot.CHEST.ordinal(), tex3c, 35, 25, true));
			context.waitTicks(20);
			context.takeScreenshot("14b_armor3d_apart");
			int[] tex3l = dev.pixelforge.core.ArmorSkin.of(dev.pixelforge.core.ArmorSlot.LEGS, tex3).argb();
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(true, 1, dev.pixelforge.core.ArmorSlot.LEGS.ordinal(), tex3l, 20, -40, true));
			context.waitTicks(20);
			context.takeScreenshot("14c_armor3d_legs_apart_below");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(true, 1, dev.pixelforge.core.ArmorSlot.LEGS.ordinal(), tex3l, 0, 0, false));
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(false, 1, dev.pixelforge.core.ArmorSlot.HEAD.ordinal(), null, -30, 15));
			context.waitTicks(20);
			context.takeScreenshot("15_armor3d_head_survival_empty");
			context.runOnClient(mc -> dev.pixelforge.canvas.client.CanvasClient.openForTest(true, 2, dev.pixelforge.core.ArmorSlot.LEGS.ordinal(), null, 0, 0));
			context.waitTicks(20);
			context.takeScreenshot("16_armor_unfold_legs");
			context.runOnClient(mc -> mc.gui.setScreen(null));
			log("done");
		}
	}
}
