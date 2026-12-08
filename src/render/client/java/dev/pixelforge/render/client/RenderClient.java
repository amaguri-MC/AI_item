package dev.pixelforge.render.client;

import dev.pixelforge.common.OekakiIds;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.SpecialModelWrapper;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * render 担当の入口。
 * assets/oekaki/items/drawn_item.json は普通の minecraft:model（oekaki:item/drawn_item ＝「？」の紙、親 handheld）。
 * 焼いた後に Fabric の modifyItemModelAfterBake で、同じ土台モデルを使う SpecialModelWrapper（中身は DrawingSpecialRenderer）へ差し替える。
 * こうすると独自コーデックの登録（ItemModels / SpecialModelRenderers の ID_MAPPER は private）が要らず、
 * 差し替えに失敗しても「？」の紙がそのまま出る。
 */
public final class RenderClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("oekaki/render");
	/** drawn_item.json が参照する土台モデル（持ち方・パーティクル・GUI ライト）。 */
	public static final Identifier BASE_MODEL = Identifier.fromNamespaceAndPath("oekaki", "item/drawn_item");

	@Override
	public void onInitializeClient() {
		ModelLoadingPlugin.register(ctx -> ctx.modifyItemModelAfterBake().register((model, c) -> {
			if (!OekakiIds.DRAWN_ITEM.equals(c.itemId())) return model;
			try {
				ItemModel special = new SpecialModelWrapper.Unbaked(BASE_MODEL, Optional.empty(), DrawingSpecialRenderer.Unbaked.INSTANCE)
					.bake(c.bakingContext(), c.transformation());
				ItemModel hand = new SpecialModelWrapper.Unbaked(BASE_MODEL, Optional.empty(), DrawingSpecialRenderer.Unbaked.HAND)
					.bake(c.bakingContext(), c.transformation());
				return new DrawnItemModel(special, hand, model);
			} catch (RuntimeException e) {
				LOGGER.error("[oekaki] 描いたアイテムのモデルを作れませんでした。代わりの絵で表示します", e);
				return model;
			}
		}));
		ClientTickEvents.END_CLIENT_TICK.register(mc -> DrawingTextures.tick());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(DrawingTextures::releaseAll)); // 切断イベントは通信スレッドで来るので描画スレッドへ回す
	}
}
