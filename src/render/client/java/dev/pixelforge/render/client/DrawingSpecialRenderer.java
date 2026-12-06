package dev.pixelforge.render.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import dev.pixelforge.common.OekakiComponents;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.function.Consumer;

/**
 * DRAWN_ITEM の見た目。ItemStack の DRAWING_RGB（あれば優先）か DRAWING から動的テクスチャと押し出し形状を作り、
 * SubmitNodeCollector.submitCustomGeometry で描く（インベントリ・手・地面・額縁すべて同じ経路）。
 * 持ち方（display）は SpecialModelWrapper が土台モデル oekaki:item/drawn_item（親 minecraft:item/handheld）から取る。
 */
public final class DrawingSpecialRenderer implements SpecialModelRenderer<DrawingTextures.Handle> {
	public static final DrawingSpecialRenderer INSTANCE = new DrawingSpecialRenderer();

	private DrawingSpecialRenderer() {}

	@Override
	public DrawingTextures.Handle extractArgument(ItemStack stack) {
		if (stack == null) return DrawingTextures.handle(null);
		int[] argb = stack.get(OekakiComponents.DRAWING_RGB); // 契約 v2: 色無制限の絵があればそちらを優先
		if (argb != null && !FallbackDrawing.isUnusableArgb(argb)) return DrawingTextures.handleArgb(argb);
		return DrawingTextures.handle(stack.get(OekakiComponents.DRAWING));
	}

	@Override
	public void submit(DrawingTextures.Handle h, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outlineColor) {
		if (h == null) h = DrawingTextures.fallback();
		DrawingTextures.touch(h);
		final DrawnGeometry g = h.geometry();
		collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(h.texture()), (pose, vc) -> emit(g, pose, vc, light, overlay));
		if (foil) collector.submitCustomGeometry(poseStack, RenderTypes.entityGlint(), (pose, vc) -> emit(g, pose, vc, light, overlay));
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
	public static final class Unbaked implements SpecialModelRenderer.Unbaked<DrawingTextures.Handle> {
		public static final Unbaked INSTANCE = new Unbaked();
		public static final MapCodec<Unbaked> MAP_CODEC = MapCodec.unit(INSTANCE);

		private Unbaked() {}

		@Override
		public SpecialModelRenderer<DrawingTextures.Handle> bake(SpecialModelRenderer.BakingContext context) { return DrawingSpecialRenderer.INSTANCE; }

		@Override
		public MapCodec<? extends SpecialModelRenderer.Unbaked<DrawingTextures.Handle>> type() { return MAP_CODEC; }
	}
}
