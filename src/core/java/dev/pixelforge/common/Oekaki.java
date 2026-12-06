package dev.pixelforge.common;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;

/** 共通の入口。部品（データ・同期・通信の型）だけを登録する。各担当は自分の entrypoint を持つ。 */
public final class Oekaki implements ModInitializer {
	public static final String MOD_ID = "oekaki";

	public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }

	@Override
	public void onInitialize() {
		OekakiComponents.init();
		OekakiAttachments.init();
		OekakiPayloads.register();
	}
}
