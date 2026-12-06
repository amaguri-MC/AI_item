package dev.pixelforge.colors;

import dev.pixelforge.common.OekakiIds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;

/** お絵かき用紙の登録・色の解放・コマンド。 */
public class ColorsMod implements ModInitializer {
	public static Item MAGIC_PAPER;

	@Override
	public void onInitialize() {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, OekakiIds.MAGIC_PAPER);
		MAGIC_PAPER = Registry.register(BuiltInRegistries.ITEM, key,
			new MagicPaperItem(new Item.Properties().setId(key).useItemDescriptionPrefix().stacksTo(64)));

		// 道具タブ（クリエイティブ）に追加
		ResourceKey<CreativeModeTab> tools = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
			Identifier.withDefaultNamespace("tools_and_utilities"));
		CreativeModeTabEvents.modifyOutputEvent(tools).register(out -> out.accept(MAGIC_PAPER));

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % 20 != 0) return;
			for (var p : server.getPlayerList().getPlayers()) ColorUnlocks.tick(p);
		});
		CommandRegistrationCallback.EVENT.register((d, ctx, sel) -> ColorsCommands.register(d));
	}
}
