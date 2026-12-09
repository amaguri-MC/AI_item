package dev.pixelforge.canvas.client;

import dev.pixelforge.common.Oekaki;
import dev.pixelforge.common.OekakiPayloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** canvas のクライアント側入口: OpenCanvas で画面を開き、JudgeStatus を HUD に出す。 */
public class CanvasClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(OekakiPayloads.OpenCanvas.TYPE, (payload, context) ->
			context.client().execute(() -> onOpen(payload)));
		ClientPlayNetworking.registerGlobalReceiver(OekakiPayloads.JudgeStatus.TYPE, (payload, context) ->
			context.client().execute(() -> onStatus(payload)));
		ClientPlayNetworking.registerGlobalReceiver(OekakiPayloads.OpenPoseEditor.TYPE, (payload, context) ->
			context.client().execute(CanvasClient::openPoseEditor));   // 契約 v14: /oekaki pose
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			StatusHud.clear();
			CanvasDraft.resetAll();
		});
		HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, Oekaki.id("judge_status"), new StatusHud());
	}

	/**
	 * gametest 用の入口（クライアントスレッドから呼ぶ）。描きかけを設定してキャンバスを開く。
	 * mode: 0=アイテム 1=防具3D 2=防具展開図。slot: ArmorSlot の番号。armorTex: 128x64 ARGB（null 可）。
	 */
	public static void openForTest(boolean creative, int mode, int slot, int[] armorTex, double yaw, double pitch) {
		openForTest(creative, mode, slot, armorTex, yaw, pitch, false);
	}

	/** apart: 腕・脚を離して表示。 */
	public static void openForTest(boolean creative, int mode, int slot, int[] armorTex, double yaw, double pitch, boolean apart) {
		CanvasDraft d = CanvasDraft.CURRENT;
		d.apart = apart;
		d.armorMode = mode != 0;
		d.view3d = mode != 2;
		d.slotIndex = Math.max(0, Math.min(3, slot));
		d.yaw = yaw;
		d.pitch = Math.max(-80, Math.min(80, pitch));
		if (armorTex != null) {
			int[] px = d.armor[d.slotIndex].px;
			System.arraycopy(armorTex, 0, px, 0, Math.min(px.length, armorTex.length));
		}
		int mask = creative ? 0xFFFF : 0x8001;   // サバイバルは白と黒だけ
		Minecraft.getInstance().gui.setScreen(new CanvasScreen(mask, creative));
	}

	/**
	 * gametest 用（クライアントスレッドから呼ぶ）: アイテムモードで開く。itemArgb32 は 32x32 ARGB（null 可）、
	 * heldPanel=true で「持ち方」パネルを開いた状態、bg は背景色の番号（0=市松 1=白 2=黒 3=灰 4=緑 5=青）。
	 */
	public static void openItemForTest(boolean creative, int[] itemArgb32, boolean heldPanel, int bg) {
		CanvasDraft d = CanvasDraft.CURRENT;
		d.armorMode = false;
		d.heldOpen = heldPanel;
		d.bg = Math.max(0, Math.min(5, bg));
		if (itemArgb32 != null) System.arraycopy(itemArgb32, 0, d.item.px, 0, Math.min(d.item.px.length, itemArgb32.length));
		Minecraft.getInstance().gui.setScreen(new CanvasScreen(creative ? 0xFFFF : 0x8001, creative));
	}

	/** gametest 用（クライアントスレッドから呼ぶ）: ペットモードで開く。argb32 は 32x32 ARGB（null 可）。 */
	public static void openPetForTest(boolean creative, int[] argb32) {
		CanvasDraft d = CanvasDraft.CURRENT;
		d.armorMode = false;
		d.petMode = true;
		if (argb32 != null) System.arraycopy(argb32, 0, d.pet.px, 0, Math.min(d.pet.px.length, argb32.length));
		Minecraft.getInstance().gui.setScreen(new CanvasScreen(creative ? 0xFFFF : 0x8001, creative));
	}

	private static void onOpen(OekakiPayloads.OpenCanvas p) {
		Minecraft mc = Minecraft.getInstance();
		Screen s = mc.gui.screen();
		if (s instanceof CanvasScreen cs) cs.update(p.allowedMask(), p.creative());   // 開いている画面は作り直さない
		else mc.gui.setScreen(new CanvasScreen(p.allowedMask(), p.creative()));
	}

	private static void onStatus(OekakiPayloads.JudgeStatus p) {
		StatusHud.set(p.state(), p.text());
		if (p.state() == OekakiPayloads.JudgeStatus.FAILED) CanvasDraft.restorePending();   // 失敗したら描きかけに戻す
		else if (p.state() == OekakiPayloads.JudgeStatus.DONE) CanvasDraft.dropPending();
	}

	/** 「持ち方だけ直す」画面を今のメインハンドで開く（描きかけ CanvasDraft には触らない）。 */
	private static void openPoseEditor() { Minecraft.getInstance().gui.setScreen(PoseEditorScreen.fromMainHand()); }

	/** gametest 用（クライアントスレッドから呼ぶ）: 今のメインハンドで「持ち方だけ直す」画面を開く。 */
	public static void openPoseEditorForTest() { openPoseEditor(); }

	/** gametest 用: 「持ち方だけ直す」画面のボタンを押す（CanvasScreen の持ち方パネルと同じ番号、-1 = 決定）。 */
	public static void poseEditorActionForTest(int a) {
		if (Minecraft.getInstance().gui.screen() instanceof PoseEditorScreen ps) ps.actionForTest(a);
	}

	/** gametest 用: 持ち方パネルのボタンを押す（CanvasScreen.heldAction と同じ番号）。 */
	public static void heldActionForTest(int a) { CanvasScreen.heldActionForTest(a); }
	/** gametest 用: 持ち方プレビューのダミーの向き（度。0 = 真正面、既定 30）。 */
	public static void heldYawForTest(double yaw) { HeldDummyView.setYawForTest(yaw); }
}
