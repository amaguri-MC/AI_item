package dev.pixelforge.render.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import com.mojang.math.Axis;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.HeldPose;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.function.Consumer;

/**
 * DRAWN_ITEM の見た目。ItemStack の DRAWING_RGB（あれば優先）か DRAWING から動的テクスチャと押し出し形状を作り、
 * SubmitNodeCollector.submitCustomGeometry で描く（インベントリ・手・地面・額縁すべて同じ経路）。
 * 持ち方（display）は SpecialModelWrapper が土台モデル oekaki:item/drawn_item（親 minecraft:item/handheld）から取る。
 * 契約 v6: 手用のインスタンス（HAND）は、アイテムの HELD_POSE を handheld の持ち方の上に掛ける（絵の中心が基準）。
 * 掛けるのは絵の平面（モデル空間）なので、左手は handheld の左右対称な持ち方によって自然に鏡像になる。
 */
public final class DrawingSpecialRenderer implements SpecialModelRenderer<DrawingSpecialRenderer.Arg> {
	/** インベントリ・地面・額縁など（HeldPose を掛けない）。 */
	public static final DrawingSpecialRenderer INSTANCE = new DrawingSpecialRenderer(false);
	/** 一人称・三人称の左右の手（HeldPose を掛ける）。 */
	public static final DrawingSpecialRenderer HAND = new DrawingSpecialRenderer(true);

	/** 描画の引数。pose は HAND でだけ入る（無ければ null）。equals はテクスチャ Identifier と pose で比べる。 */
	public record Arg(DrawingTextures.Handle handle, HeldPose pose) {}

	private final boolean posed;

	private DrawingSpecialRenderer(boolean posed) { this.posed = posed; }

	@Override
	public Arg extractArgument(ItemStack stack) {
		HeldPose pose = null;
		if (posed && stack != null) {
			HeldPose p = stack.get(OekakiComponents.HELD_POSE);
			if (p != null && !p.isDefault()) pose = p;
		}
		return new Arg(handleOf(stack), pose);
	}

	static DrawingTextures.Handle handleOf(ItemStack stack) {
		if (stack == null) return DrawingTextures.handle(null);
		int[] argb = stack.get(OekakiComponents.DRAWING_RGB); // 契約 v2: 色無制限の絵があればそちらを優先
		if (argb != null && !FallbackDrawing.isUnusableArgb(argb)) return DrawingTextures.handleArgb(argb);
		return DrawingTextures.handle(stack.get(OekakiComponents.DRAWING));
	}

	@Override
	public void submit(Arg arg, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outlineColor) {
		DrawingTextures.Handle h = arg == null || arg.handle() == null ? DrawingTextures.fallback() : arg.handle();
		HeldPose hp = arg == null ? null : arg.pose();
		DrawingTextures.touch(h);
		final DrawnGeometry g = h.geometry();
		poseStack.pushPose();
		if (hp != null) applyHeldPose(poseStack, hp);
		collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(h.texture()), (pose, vc) -> emit(g, pose, vc, light, overlay));
		if (foil) collector.submitCustomGeometry(poseStack, RenderTypes.entityGlint(), (pose, vc) -> emit(g, pose, vc, light, overlay));
		poseStack.popPose();
	}

	/**
	 * HeldPose の javadoc の順（点に対して 反転 → 回転 rot → 傾き tilt → ひねり twist → 拡大 → 平行移動）を、絵の中心 (0.5, 0.5, 0.5) を基準に掛ける。
	 * 行列は後から積んだものが先に効くので、書く順は逆になる。回転は絵を表（+Z）から見て時計回りが正 → Z 軸まわりに -rot。
	 * dx, dy, dz は 1/16 ブロック単位で、絵の右・上・表側（+Z）が正。
	 */
	/**
	 * 契約 v13 の tilt / twist の軸（絵のモデル空間）。真正面（yaw 0）のカメラで、三人称の右手の持ち方と GUI の entity 描画の変換を掛けて求めた:
	 * - 画面の奥行き軸 → 絵の面の中の (0.6, 0.8, 0)。tilt 正（正面から見て時計回り、先端が右へ倒れる）= 軸 (-0.6, -0.8, 0) まわりに +tilt。
	 * - 参考: 画面の横軸 → 絵の面の法線 (0, 0, 1)。rot（-Z まわり）は正面からは前後に倒れる回転で、rot 負 = 上側が手前（体の正面）へ倒れる。
	 * - 画面の縦軸 → 絵の面の中の (-0.7986, 0.6018, 0)。twist 正（見る人の方の側が右へ回る）= 軸 (0.7986, -0.6018, 0) まわりに +twist。
	 */
	static final float TWIST_AX = 0.7986f, TWIST_AY = -0.6018f, TILT_AX = -0.6f, TILT_AY = -0.8f;

	static void applyHeldPose(PoseStack ps, HeldPose p) {
		ps.translate(0.5f, 0.5f, 0.5f);
		ps.translate(p.dx() / 16f, p.dy() / 16f, p.dz() / 16f);   // dz: 絵の面に垂直（表 +Z 側が正）
		ps.scale(p.scale(), p.scale(), p.scale());
		if (p.twist() != 0) ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(p.twist()), TWIST_AX, TWIST_AY, 0f));
		if (p.tilt() != 0) ps.mulPose(new Quaternionf().rotationAxis((float) Math.toRadians(p.tilt()), TILT_AX, TILT_AY, 0f));
		if (p.rot() != 0) ps.mulPose(Axis.ZP.rotationDegrees(-p.rot()));
		if (p.flip()) ps.scale(-1f, 1f, 1f);
		ps.translate(-0.5f, -0.5f, -0.5f);
	}

	private static void emit(DrawnGeometry g, PoseStack.Pose pose, VertexConsumer vc, int light, int overlay) {
		for (int q = 0; q < g.quadCount(); q++) {
			float[] n = g.normal(q);
			for (int i = 0; i < 4; i++) {
				vc.addVertex(pose, g.get(q, i, 0), g.get(q, i, 1), g.get(q, i, 2))
					.setColor(0xFFFFFFFF)
					.setUv(g.get(q, i, 3), g.get(q, i, 4))
					.setOverlay(overlay)
					.setLight(light)
					.setNormal(pose, n[0], n[1], n[2]);
			}
		}
	}

	@Override
	public void getExtents(Consumer<Vector3fc> out) {
		float zb = DrawnGeometry.Z_BACK, zf = DrawnGeometry.Z_FRONT;
		for (int i = 0; i < 8; i++)
			out.accept(new Vector3f((i & 1) == 0 ? 0f : 1f, (i & 2) == 0 ? 0f : 1f, (i & 4) == 0 ? zb : zf));
	}

	/** 焼く前の形。コーデック登録はしない（ModelLoadingPlugin で直接 SpecialModelWrapper に渡すため、type() は使われない）。 */
	public static final class Unbaked implements SpecialModelRenderer.Unbaked<Arg> {
		public static final Unbaked INSTANCE = new Unbaked(false);
		public static final Unbaked HAND = new Unbaked(true);
		public static final MapCodec<Unbaked> MAP_CODEC = MapCodec.unit(INSTANCE);

		private final boolean posed;

		private Unbaked(boolean posed) { this.posed = posed; }

		@Override
		public SpecialModelRenderer<Arg> bake(SpecialModelRenderer.BakingContext context) { return posed ? DrawingSpecialRenderer.HAND : DrawingSpecialRenderer.INSTANCE; }

		@Override
		public MapCodec<? extends SpecialModelRenderer.Unbaked<Arg>> type() { return MAP_CODEC; }
	}
}
