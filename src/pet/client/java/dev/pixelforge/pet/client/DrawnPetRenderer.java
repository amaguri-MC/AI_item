package dev.pixelforge.pet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.pet.DrawnPetEntity;
import dev.pixelforge.render.client.DrawingTextures;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * ペットの見た目: 0.6 ブロック四方の 2D の板（常にカメラを向くビルボード）に DRAWING_RGB（無ければ DRAWING）を貼る。
 * 画面上の移動方向で左右反転（右へ動く=そのまま、左へ動く=反転。止まっている間は最後の向き）。
 * 歩く: 動いている間は進む向きへ少し傾けて揺れる（跳ねはサーバーの位置）。浮く: ゆらゆら傾く。影なし。
 */
public class DrawnPetRenderer extends EntityRenderer<DrawnPetEntity, DrawnPetRenderer.PetRenderState> {
	public static class PetRenderState extends EntityRenderState {
		public Identifier texture;
		public boolean fly;
		/** 1 tick あたりの水平移動（ワールド座標）。 */
		public double dx, dz;
		/** 向きの記憶（エンティティ側のフィールドを書き換える）。 */
		public DrawnPetEntity entity;
	}

	private static final float HALF = DrawnPetEntity.SIZE / 2F;

	public DrawnPetRenderer(EntityRendererProvider.Context context) {
		super(context);
		this.shadowRadius = 0F;
		this.shadowStrength = 0F;
	}

	@Override
	public PetRenderState createRenderState() { return new PetRenderState(); }

	@Override
	public void extractRenderState(DrawnPetEntity entity, PetRenderState state, float partialTick) {
		super.extractRenderState(entity, state, partialTick);
		state.texture = textureOf(entity.getItem());
		state.fly = entity.isFlying();
		state.dx = entity.getX() - entity.xo;
		state.dz = entity.getZ() - entity.zo;
		state.entity = entity;
		state.shadowRadius = 0F;
		state.nameTag = null; // 名前は出さない
	}

	static Identifier textureOf(ItemStack st) {
		int[] argb = st.get(OekakiComponents.DRAWING_RGB);
		if (argb != null) return DrawingTextures.get(argb); // 空・壊れた絵は「？」の絵になる
		return DrawingTextures.get(st.get(OekakiComponents.DRAWING));
	}

	@Override
	public void submit(PetRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
		Identifier tex = state.texture != null ? state.texture : DrawingTextures.FALLBACK_TEXTURE;

		// 画面の右向き（カメラの yRot から）への移動成分で左右を決める
		double yaw = Math.toRadians(camera.yRot);
		double screenRight = state.dx * -Math.cos(yaw) + state.dz * -Math.sin(yaw);
		float facing = state.entity != null ? state.entity.clientFacing : 1F;
		if (screenRight > 0.01) facing = 1F;
		else if (screenRight < -0.01) facing = -1F;
		if (state.entity != null) state.entity.clientFacing = facing;
		double speed = Math.hypot(state.dx, state.dz);
		float t = state.ageInTicks;

		pose.pushPose();
		pose.translate(0F, HALF, 0F);                       // 原点は板の下端 → 中心へ
		pose.mulPose(camera.orientation);                   // ビルボード（+X=画面右、+Y=上、+Z=カメラ側）
		float tilt;
		if (state.fly) {
			tilt = (float) Math.sin(t * 0.1F) * 7F;           // ゆらゆら
		} else if (speed > 0.02) {
			tilt = -facing * 8F + (float) Math.sin(t * 0.9F) * 6F; // 進む向きへ少し傾けて揺れる
		} else {
			tilt = 0F;
		}
		if (tilt != 0F) pose.mulPose(Axis.ZP.rotationDegrees(tilt));
		if (facing < 0F) pose.scale(-1F, 1F, 1F);
		final int light = state.lightCoords;
		collector.submitCustomGeometry(pose, RenderTypes.entityCutout(tex), (p, vc) -> quad(p, vc, light));
		pose.popPose();
		super.submit(state, pose, collector, camera);
	}

	private static void quad(PoseStack.Pose p, VertexConsumer vc, int light) {
		vertex(p, vc, -HALF, -HALF, 0F, 1F, light);
		vertex(p, vc, HALF, -HALF, 1F, 1F, light);
		vertex(p, vc, HALF, HALF, 1F, 0F, light);
		vertex(p, vc, -HALF, HALF, 0F, 0F, light);
	}

	private static void vertex(PoseStack.Pose p, VertexConsumer vc, float x, float y, float u, float v, int light) {
		vc.addVertex(p, x, y, 0F)
			.setColor(0xFFFFFFFF)
			.setUv(u, v)
			.setOverlay(OverlayTexture.NO_OVERLAY)
			.setLight(light)
			.setNormal(p, 0F, 1F, 0F);
	}
}
