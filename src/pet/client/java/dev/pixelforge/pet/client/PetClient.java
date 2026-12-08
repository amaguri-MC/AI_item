package dev.pixelforge.pet.client;

import dev.pixelforge.pet.PetEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

/** ペットのクライアント側: 2D の板の描画器を登録する。 */
public final class PetClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		EntityRendererRegistry.register(PetEntities.DRAWN_PET, DrawnPetRenderer::new);
	}
}
