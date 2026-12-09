package dev.pixelforge.canvas.client;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.common.OekakiPayloads;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.HeldPose;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

/**
 * 契約 v14: 「持ち方だけ直す」画面（/oekaki pose → OpenPoseEditor）。メインハンドの描いたアイテムの絵と今の HELD_POSE を読み込み、
 * 左にダミーのプレイヤー（HeldView / HeldDummyView を再利用）を大きく、右に持ち方の全ボタン。「決定」で SetHeldPose(…, true) を送って閉じる。
 * お絵かきの描きかけ（CanvasDraft）には触らない。見た目はキャンバスと同じクリーム色の紙と細い罫線。
 */
final class PoseEditorScreen extends Screen {
	private static final int BG = 0xFFFFF8E1, BG_DOT = 0xFFFFECBE, INK = 0xFF3C2846, MUTED = 0xFF8C6EA0, FAINT = 0xFFC8B4C8;
	private static final int PINK = 0xFFFF5A96, PINK_DARK = 0xFFBE3C64, RULE = 0xFFDCC8AA, CHECK_A = 0xFFFFFFFF, CHECK_B = 0xFFEEEEEE;

	private final int[] item;            // 32x32 ARGB
	private HeldPose pose;
	private final HeldView view = new HeldView();

	// レイアウト（フレームごと）
	private int fx, fy, fw, fh;          // ダミーの枠
	private int rx, rw, top;             // ボタンの列
	private int okX, okY, okW, okH, cancelX, cancelW;

	private record Btn(String label, int action, int x, int y, int w) {}

	PoseEditorScreen(int[] itemArgb, HeldPose pose) {
		super(Component.translatable("oekaki.canvas.pose.title"));
		this.item = itemArgb;
		this.pose = pose == null ? HeldPose.DEFAULT : pose;
	}

	/** 今のメインハンドから開く（描いた絵が無ければ空の絵）。 */
	static PoseEditorScreen fromMainHand() {
		Minecraft mc = Minecraft.getInstance();
		ItemStack s = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
		int[] argb = s.get(OekakiComponents.DRAWING_RGB);
		if (argb == null || argb.length < Drawing.SIZE * Drawing.SIZE) {
			byte[] b = s.get(OekakiComponents.DRAWING);
			argb = b != null ? Drawing.of(b).toArgb() : new int[Drawing.SIZE * Drawing.SIZE];
		} else argb = argb.clone();
		return new PoseEditorScreen(argb, s.get(OekakiComponents.HELD_POSE));
	}

	private static String t(String key) { return Component.translatable(key).getString(); }

	@Override
	public boolean isPauseScreen() { return false; }

	@Override
	public void removed() { view.close(); }   // ダミーと一時スタックを捨てる

	// ------------------------------------------------------------------ レイアウト

	private void layout() {
		Font f = font;
		boolean small = height < 250;
		top = 24;
		okH = small ? 16 : 20;
		okW = Math.max(56, f.width(t("oekaki.canvas.pose.ok")) + 24);
		cancelW = f.width(t("oekaki.canvas.pose.cancel"));
		int margin = 8;
		rw = Math.max(110, Math.min(200, width * 2 / 5));
		rx = width - margin - rw;
		okY = height - 8 - okH;                       // 決定ボタンは右列の下端に固定
		okX = rx + rw - okW;
		cancelX = okX - 12 - cancelW;
		fx = margin;
		fy = top;
		fw = Math.max(40, rx - 10 - fx);
		fh = Math.max(40, height - 8 - fy);
	}

	private List<Btn> buttons() {
		Font f = font;
		String[][] rows = {
			{"rotl", "0", "rotr", "1", "flip", "2"},
			{"tilt", "-1", "tiltl", "13", "tiltr", "14"},
			{"twist", "-1", "twistl", "15", "twistr", "16"},
			{"scale", "-1", "−", "3", "＋", "4", "%v", "-1"},
			{"pos", "-1", "left", "5", "right", "6", "up", "7", "down", "8"},
			{"", "-1", "back", "10", "front", "11"},
			{"reset", "9"},
		};
		int lh = height < 250 ? 13 : 16;
		List<Btn> out = new ArrayList<>();
		int y = top + 12;
		for (String[] row : rows) {
			int x = rx;
			for (int i = 0; i < row.length; i += 2) {
				String key = row[i];
				String label = key.isEmpty() ? "" : key.equals("−") || key.equals("＋") ? key
					: key.equals("%v") ? String.format("%.1f", pose.scale()) : t("oekaki.canvas.held." + key);
				int w = f.width(label);
				if (x > rx && x + w > rx + rw) { x = rx; y += lh; }
				if (!label.isEmpty()) out.add(new Btn(label, Integer.parseInt(row[i + 1]), x, y, w));
				x += w + (key.isEmpty() ? f.width("位置") + 8 : 8);   // 見出しの無い行は「位置」の下にそろえる
			}
			y += lh;
		}
		return out;
	}

	// ------------------------------------------------------------------ 描画

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
		layout();
		Font f = font;
		g.fill(0, 0, width, height, BG);
		for (int y = 6; y < height; y += 24) for (int x = (y / 24 % 2) * 12 + 6; x < width; x += 24) g.fill(x, y, x + 2, y + 2, BG_DOT);
		g.pose().pushMatrix();
		g.pose().translate(10, 4);
		g.pose().scale(1.5F, 1.5F);
		g.text(f, t("oekaki.canvas.pose.title"), 0, 0, PINK, false);
		g.pose().popMatrix();
		g.fill(8, 19, width - 8, 20, RULE);

		// ダミーの枠
		g.fill(fx - 1, fy - 1, fx + fw + 1, fy + fh + 1, RULE);
		g.fill(fx, fy, fx + fw, fy + fh, CHECK_A);
		for (int by = 0; by * 8 < fh; by++)
			for (int bx = (by & 1); bx * 8 < fw; bx += 2)
				g.fill(fx + bx * 8, fy + by * 8, fx + Math.min(fw, bx * 8 + 8), fy + Math.min(fh, by * 8 + 8), CHECK_B);
		view.draw(g, fx, fy, fw, fh, item, pose);
		g.text(f, t("oekaki.canvas.pose.hint"), fx + 3, fy + fh - 11, FAINT, false);

		// ボタン（文字＋細い下線）
		g.text(f, t("oekaki.canvas.held.title"), rx, top, MUTED, false);
		int lastY = 0;
		for (Btn b : buttons()) {
			boolean click = b.action() >= 0;
			boolean hov = click && hit(b, mx, my);
			g.text(f, b.label(), b.x(), b.y(), !click ? MUTED : hov ? PINK : INK, false);
			if (click) g.fill(b.x(), b.y() + 9, b.x() + b.w(), b.y() + 10, hov ? PINK : RULE);
			lastY = Math.max(lastY, b.y());
		}

		// 決定（ピンクのボタン）・やめる（文字）
		boolean hovOk = mx >= okX && mx < okX + okW && my >= okY && my < okY + okH;
		g.fill(okX, okY + 3, okX + okW, okY + okH, PINK_DARK);
		int lift = hovOk ? 1 : 0;
		g.fill(okX, okY - lift, okX + okW, okY + okH - 3 - lift, PINK);
		String ok = t("oekaki.canvas.pose.ok");
		g.text(f, ok, okX + (okW - f.width(ok)) / 2, okY + (okH - 3 - f.lineHeight) / 2 - lift + 1, 0xFFFFFFFF, false);
		boolean hovCancel = mx >= cancelX - 2 && mx < cancelX + cancelW + 2 && my >= okY && my < okY + okH;
		String cancel = t("oekaki.canvas.pose.cancel");
		int cy = okY + (okH - f.lineHeight) / 2;
		g.text(f, cancel, cancelX, cy, hovCancel ? PINK : INK, false);
		g.fill(cancelX, cy + 9, cancelX + cancelW, cy + 10, hovCancel ? PINK : RULE);
	}

	private static boolean hit(Btn b, double mx, double my) {
		return mx >= b.x() - 1 && mx < b.x() + b.w() + 1 && my >= b.y() - 1 && my < b.y() + 10;
	}

	// ------------------------------------------------------------------ 入力

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
		layout();
		double mx = e.x(), my = e.y();
		if (e.button() == 0) {
			if (mx >= okX && mx < okX + okW && my >= okY && my < okY + okH) { click(); confirm(); return true; }
			if (mx >= cancelX - 2 && mx < cancelX + cancelW + 2 && my >= okY && my < okY + okH) { click(); onClose(); return true; }
			for (Btn b : buttons()) if (b.action() >= 0 && hit(b, mx, my)) { click(); pose = step(pose, b.action()); return true; }
		}
		if (view.mouseClicked(mx, my, e.button())) return true;
		return super.mouseClicked(e, dbl);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		if (view.mouseDragged(dx)) return true;
		return super.mouseDragged(e, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		if (view.mouseReleased()) return true;
		return super.mouseReleased(e);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		if (view.mouseScrolled(mx, my, sy)) return true;
		return super.mouseScrolled(mx, my, sx, sy);
	}

	private void click() {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
	}

	/** 決定: いま手に持っている描いたアイテムに反映（サーバーが判定し、結果は JudgeStatus で出る）して閉じる。 */
	private void confirm() {
		ClientPlayNetworking.send(new OekakiPayloads.SetHeldPose(pose, true));
		onClose();
	}

	/** gametest 用: ボタンを押したのと同じ（番号は CanvasScreen の持ち方パネルと同じ）。-1 = 決定。 */
	void actionForTest(int a) {
		if (a == -1) confirm();
		else pose = step(pose, a);
	}

	/** 持ち方のボタン（CanvasScreen.heldAction と同じ番号・同じ動き）。 */
	static HeldPose step(HeldPose p, int a) {
		return switch (a) {
			// 0 = 前に倒す（rot 負 = 上側が体の正面へ）、1 = 後ろに倒す
			case 0 -> new HeldPose(wrap(p.rot() - 15), p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 1 -> new HeldPose(wrap(p.rot() + 15), p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 2 -> new HeldPose(p.rot(), !p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 3 -> new HeldPose(p.rot(), p.flip(), Math.round((p.scale() - 0.1f) * 10) / 10f, p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 4 -> new HeldPose(p.rot(), p.flip(), Math.round((p.scale() + 0.1f) * 10) / 10f, p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 5 -> HeldDummyView.moveOnScreen(p, -1, 0);
			case 6 -> HeldDummyView.moveOnScreen(p, 1, 0);
			case 7 -> HeldDummyView.moveOnScreen(p, 0, -1);
			case 8 -> HeldDummyView.moveOnScreen(p, 0, 1);
			case 9 -> HeldPose.DEFAULT;
			case 10 -> HeldDummyView.moveOnScreen(p, 0, 0, 1);
			case 11 -> HeldDummyView.moveOnScreen(p, 0, 0, -1);
			case 13 -> HeldDummyView.turn(p, -15, 0);   // 傾き 左
			case 14 -> HeldDummyView.turn(p, 15, 0);    // 傾き 右（正面から見て時計回り）
			case 15 -> HeldDummyView.turn(p, 0, -15);
			case 16 -> HeldDummyView.turn(p, 0, 15);
			default -> p;
		};
	}

	private static int wrap(int a) { while (a > 180) a -= 360; while (a < -180) a += 360; return a; }
}
