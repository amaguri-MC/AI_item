package dev.pixelforge.canvas.client;

import dev.pixelforge.core.HeldPose;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 「手に持った時」のプレビュー枠。中身は HeldDummyView（クライアントだけのダミーのプレイヤーが、描きかけの絵のアイテムを右手に持つ三人称の姿を実機の描画で描く）。
 * 枠内ドラッグ = 左右に回す、ホイール = 拡大縮小。背景は呼び出し側（CanvasScreen.drawBg）が塗る。
 */
final class HeldView {
	private final HeldDummyView dummy = new HeldDummyView();
	private int fx, fy, fw, fh;          // 最後に描いた枠
	private boolean dragging;

	/** 枠 (x, y, w, h) に描く。item = 32x32 の ARGB（描きかけ）、pose = 今の持ち方。 */
	void draw(GuiGraphicsExtractor g, int x, int y, int w, int h, int[] item, HeldPose pose) {
		fx = x; fy = y; fw = w; fh = h;
		dummy.draw(g, x, y, x + w, y + h, item, pose);
	}

	/** 枠を出さないフレーム（狭すぎる）: 入力判定も無効にする。 */
	void hide() { fw = fh = 0; dragging = false; }

	boolean inside(double mx, double my) { return fw > 0 && mx >= fx && mx < fx + fw && my >= fy && my < fy + fh; }

	/** 枠内の押下でドラッグ開始（true = 受け取った）。 */
	boolean mouseClicked(double mx, double my, int button) {
		if (!inside(mx, my) || (button != 0 && button != 1)) return false;
		dragging = true;
		return true;
	}

	boolean mouseDragged(double dx) {
		if (!dragging) return false;
		dummy.rotate(-dx * 1.5);   // 右へドラッグ = 体の正面が右へ回る（yaw を増やすと正面は左へ回るので符号を逆に）
		return true;
	}

	boolean mouseReleased() {
		if (!dragging) return false;
		dragging = false;
		return true;
	}

	boolean mouseScrolled(double mx, double my, double sy) {
		if (!inside(mx, my)) return false;
		dummy.zoom(sy);
		return true;
	}

	/** 画面を閉じるとき: ダミーと一時スタックを捨てる。 */
	void close() {
		dragging = false;
		fw = fh = 0;
		dummy.discard();
	}
}
