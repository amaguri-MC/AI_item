package dev.pixelforge.archive.client;

import dev.pixelforge.common.OekakiPayloads.ArchivePage;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** 保管庫のクライアント側入口。ArchivePage を受けて ArchiveScreen を開く（開いていれば中身だけ更新）。 */
public class ArchiveClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(ArchivePage.TYPE, (payload, context) ->
			context.client().execute(() -> open(payload)));
	}

	/** gametest 用の入口（クライアントスレッドから呼ぶ）。 */
	public static void openForTest(ArchivePage page) {
		open(page);
	}

	private static void open(ArchivePage p) {
		Minecraft mc = Minecraft.getInstance();
		Screen s = mc.gui.screen();
		if (s instanceof ArchiveScreen as) as.update(p);
		else mc.gui.setScreen(new ArchiveScreen(p));
	}
}
