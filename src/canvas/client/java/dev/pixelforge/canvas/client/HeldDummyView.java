package dev.pixelforge.canvas.client;

import com.mojang.authlib.GameProfile;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.common.OekakiIds;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.HeldPose;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * クライアントだけのダミーのプレイヤー（RemotePlayer、ローカルプレイヤーの GameProfile＝自分のスキン、負の仮 ID、ワールドには入れない）に、
 * 一時的な DRAWN_ITEM（DRAWING_RGB・DRAWING＝描きかけ、HELD_POSE＝今の持ち方。SPEC は無し）を右手に持たせ、
 * InventoryScreen と同じ GuiGraphicsExtractor#entity で三人称の姿を描く。ローカルプレイヤー本人の持ち物には触らない。
 * 絵か持ち方が変わったら一時スタックを作り直す（描画は毎フレーム）。
 */
final class HeldDummyView {
	/**
	 * 既定の向き: 斜め前（参考画像どおり、体の正面を画面の左へ 30° 向け、右手のアイテムが画面の左へ伸びて表の面が見える）。
	 * 体の向き = 180 + yaw。yaw を増やすと体の正面は画面の左へ回る（InventoryScreen と同じ式から計算）。
	 */
	static final float DEFAULT_YAW = 30F;
	private static final float CAMERA_PITCH = 8F;   // 少し上から
	private static final int DUMMY_ID = -0x0E4A41;  // 負の仮 ID（未設定だと描画で例外になる）

	private RemotePlayer dummy;
	private ClientLevel dummyLevel;
	private ItemStack stack = ItemStack.EMPTY;
	private int lastHash;
	private HeldPose lastPose;
	private float yaw = DEFAULT_YAW;
	private float zoom = 1F;

	/** 位置ボタン 1 回の移動量（絵の画素）。 */
	static final float MOVE_STEP = 2F;

	/**
	 * 位置ボタン: 「プレイヤーを正面から見た時」の上下左右 (sx, sy)（見る人から見て右 +x・下 +y）へ MOVE_STEP 画素動かした HeldPose を返す。
	 * rot・flip・scale と他の位置の成分はそのまま保つ。
	 * 真正面（yaw 0・カメラ 0°）のカメラで、三人称の右手の持ち方（ItemInHandLayer の Rx(-90)・Ry(180)・(1/16, 0.125, -0.625)、
	 * handheld の thirdperson_righthand [0,-90,55]・[0,4,0.5]/16・0.85、DrawingSpecialRenderer の HeldPose の掛け方）と
	 * GuiGraphicsExtractor#entity の変換を掛けて求めた画面上の向き（x 右・y 下・z 奥行き、比）:
	 *   絵の右 dx+ → (0, -0.68, +0.51)、絵の上 dy+ → (0, +0.51, +0.68)、絵の面に垂直 dz+ → (+0.85, 0, 0)
	 * よって 右 = dz+、左 = dz-、上 = 奥行きを打ち消して画面の上だけ (dx +0.80, dy -0.60)、下 = (dx -0.80, dy +0.60)。
	 * 奥行き sd（+1 = 奥 = プレイヤーの背中側、-1 = 手前 = 見ている人の方）: 絵の面の中で上下と直交する (dx 0.60, dy 0.80) は
	 * プレイヤーのモデル空間で (0, 0, -0.85) = 体の正面（真正面のカメラでは手前）なので、奥 = (dx -0.60, dy -0.80)、手前 = (+0.60, +0.80)。
	 * 確認（計算）: 真横 yaw 90 では (0.60, 0.80) は画面の -x、体の正面の点は x -0.4・背中の点は x +0.4 なので、奥は画面上で背中側へ動く。
	 */
	static HeldPose moveOnScreen(HeldPose p, int sx, int sy) { return moveOnScreen(p, sx, sy, 0); }

	static HeldPose moveOnScreen(HeldPose p, int sx, int sy, int sd) {
		float ddx = 0, ddy = 0, ddz = 0;
		if (sd > 0) { ddx -= 0.60F; ddy -= 0.80F; }
		if (sd < 0) { ddx += 0.60F; ddy += 0.80F; }
		if (sx < 0) ddz -= 1F;
		if (sx > 0) ddz += 1F;
		if (sy < 0) { ddx += 0.80F; ddy -= 0.60F; }
		if (sy > 0) { ddx -= 0.80F; ddy += 0.60F; }
		return new HeldPose(p.rot(), p.flip(), p.scale(), r2(p.dx() + ddx * MOVE_STEP), r2(p.dy() + ddy * MOVE_STEP), r2(p.dz() + ddz * MOVE_STEP), p.tilt(), p.twist());
	}

	/** 傾き（正 = 正面から見て時計回り）・ひねりを足す（-180..180 で一周させる）。他の成分は保つ。 */
	static HeldPose turn(HeldPose p, int dTilt, int dTwist) {
		return new HeldPose(p.rot(), p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), wrap(p.tilt() + dTilt), wrap(p.twist() + dTwist));
	}

	private static int wrap(int a) { while (a > 180) a -= 360; while (a < -180) a += 360; return a; }

	private static float r2(float v) { return Math.round(v * 100F) / 100F; }

	/** gametest 用: 次に描く時のダミーの向き（null = 変えない）。 */
	private static Float pendingYaw;

	/** gametest 用: ダミーの向きを yaw（0 = 真正面、既定 30）にする。今開いている画面にも次のフレームから効く。 */
	static void setYawForTest(double yaw) { pendingYaw = (float) yaw; }

	void rotate(double deg) {
		yaw += (float) deg;
		if (yaw > 180) yaw -= 360;
		if (yaw < -180) yaw += 360;
	}

	void zoom(double wheel) { zoom = (float) Math.max(0.6, Math.min(3.0, zoom * Math.pow(1.1, wheel))); }

	void draw(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int[] item, HeldPose pose) {
		try {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null || mc.player == null || x1 - x0 < 8 || y1 - y0 < 8) return;
			RemotePlayer p = ensureDummy(mc);
			if (p == null) return;
			if (pendingYaw != null) { yaw = pendingYaw; pendingYaw = null; }
			ensureStack(item, pose == null ? HeldPose.DEFAULT : pose);
			p.setItemInHand(InteractionHand.MAIN_HAND, stack);
			p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);

			// 体の向き: 180 = 正面がこちら（InventoryScreen と同じ基準）
			float body = 180F + yaw;
			p.setYBodyRot(body);
			p.yBodyRotO = body;
			p.setYRot(body);
			p.setYHeadRot(body);
			p.yHeadRotO = body;
			p.setXRot(0F);

			EntityRenderState st = mc.getEntityRenderDispatcher().extractEntity(p, 1.0F);
			st.lightCoords = 15728880;   // 明るさ最大（GUI 用）
			st.shadowPieces.clear();
			st.outlineColor = 0;
			st.nameTag = null;
			st.scoreText = null;
			if (st instanceof AvatarRenderState av) {   // 帽子・袖などの外側の層も出す
				av.showHat = av.showJacket = av.showLeftSleeve = av.showRightSleeve = av.showLeftPants = av.showRightPants = true;
				av.showCape = false;
			}
			if (st instanceof ArmedEntityRenderState arm) {   // 持っている腕は少し前に出す（アイテムがよく見える）
				arm.rightArmPose = HumanoidModel.ArmPose.ITEM;
				arm.attackTime = 0F;
			}

			int w = x1 - x0, h = y1 - y0;
			float height = p.getBbHeight();
			float scale = Math.min(h * 0.82F / height, w * 0.9F / 1.1F) * zoom;
			Quaternionf rot = new Quaternionf().rotateZ((float) Math.PI);
			Quaternionf cam = new Quaternionf().rotateX((float) Math.toRadians(CAMERA_PITCH));
			rot.mul(cam);
			g.entity(st, scale, new Vector3f(0F, height / 2F + 0.0625F, 0F), rot, cam, x0, y0, x1, y1);
		} catch (RuntimeException e) {
			// プレビューが描けなくても画面は落とさない
		}
	}

	private RemotePlayer ensureDummy(Minecraft mc) {
		if (dummy != null && dummyLevel == mc.level) return dummy;
		discard();
		GameProfile profile = mc.player.getGameProfile();
		RemotePlayer p = new RemotePlayer(mc.level, profile);
		p.setId(DUMMY_ID);
		p.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ());
		dummy = p;
		dummyLevel = mc.level;
		return p;
	}

	private void ensureStack(int[] item, HeldPose pose) {
		int hash = item == null ? 0 : Arrays.hashCode(item);
		if (!stack.isEmpty() && hash == lastHash && pose.equals(lastPose)) return;
		lastHash = hash;
		lastPose = pose;
		Item it = BuiltInRegistries.ITEM.getValue(OekakiIds.DRAWN_ITEM);
		if (it == null || it == Items.AIR) { stack = ItemStack.EMPTY; return; }
		ItemStack s = new ItemStack(it);
		int[] argb = item == null ? new int[Drawing.SIZE * Drawing.SIZE] : Arrays.copyOf(item, Drawing.SIZE * Drawing.SIZE);
		s.set(OekakiComponents.DRAWING_RGB, argb);
		s.set(OekakiComponents.DRAWING, Drawing.fromArgb(argb).toBytes());
		s.set(OekakiComponents.HELD_POSE, pose);
		stack = s;
	}

	/** ダミーと一時スタックを捨てる（向き・拡大は次に開いた時に既定へ）。 */
	void discard() {
		dummy = null;
		dummyLevel = null;
		stack = ItemStack.EMPTY;
		lastPose = null;
		yaw = DEFAULT_YAW;
		zoom = 1F;
	}
}
