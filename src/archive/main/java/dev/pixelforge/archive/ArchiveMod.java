package dev.pixelforge.archive;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.CommandDispatcher;
import dev.pixelforge.common.OekakiPayloads.ArchiveAction;
import dev.pixelforge.common.OekakiPayloads.ArchivePage;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/** 保管庫の入口。ArchiveAction の受信、/oekaki item list [名前]、保存のタイミング。 */
public final class ArchiveMod implements ModInitializer {
	private static final int COOLDOWN_TICKS = 4;   // 連打対策
	private static final Map<UUID, Integer> LAST = new HashMap<>();

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> { LAST.clear(); ItemArchive.load(server); });
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> ItemArchive.saveAll());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> { ItemArchive.saveAll(); ItemArchive.unload(); LAST.clear(); });
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> LAST.remove(handler.getPlayer().getUUID()));
		ServerPlayNetworking.registerGlobalReceiver(ArchiveAction.TYPE, (payload, context) -> {
			try {
				context.server().execute(() -> onAction(context.player(), payload));
			} catch (Throwable t) {
				// 受信処理で落とさない
			}
		});
		CommandRegistrationCallback.EVENT.register((d, ctx, sel) -> registerCommands(d));
	}

	// ------------------------------------------------------------ 受信

	static void onAction(ServerPlayer p, ArchiveAction a) {
		try {
			int now = p.level().getServer().getTickCount();
			Integer last = LAST.get(p.getUUID());
			if (last != null && now - last < COOLDOWN_TICKS && now >= last) return;
			LAST.put(p.getUUID(), now);
			UUID owner = a.owner();
			switch (a.action()) {
				case ArchiveAction.OPEN -> sendPage(p, owner, a.page());
				case ArchiveAction.TAKE -> {
					switch (ItemArchive.take(p, owner, a.id())) {
						case OK -> {
							p.level().playSound(null, p.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.2F);
							p.sendSystemMessage(Component.literal("保管庫から取り出した"), true);
						}
						case NO_DIAMONDS -> p.sendSystemMessage(Component.literal("ダイヤが足りない"), true);
						case NOT_FOUND -> p.sendSystemMessage(Component.literal("その作品は見つからない"), true);
						case DENIED -> { }
					}
					sendPage(p, owner, a.page());   // 所持ダイヤ数も更新して送り直す
				}
				case ArchiveAction.DELETE -> {
					switch (ItemArchive.delete(p, owner, a.id())) {
						case OK -> p.sendSystemMessage(Component.literal("保管庫から削除した"), true);
						case DENIED -> p.sendSystemMessage(Component.literal("削除できるのは持ち主かOPだけ"), true);
						case NOT_FOUND -> p.sendSystemMessage(Component.literal("その作品は見つからない"), true);
						case NO_DIAMONDS -> { }
					}
					sendPage(p, owner, a.page());
				}
				case ArchiveAction.REJUDGE -> {
					ItemStack src = p.getUUID().equals(owner) ? ItemArchive.provisionalCopy(owner, a.id()) : null;   // 本人・仮鑑定だけ
					if (src == null) {
						p.sendSystemMessage(Component.literal("鑑定し直せるのは自分の仮鑑定の作品だけ"), true);
						sendPage(p, owner, a.page());
					} else {
						int id = a.id(), pg = a.page();
						dev.pixelforge.judge.JudgeService.rejudge(p, src, result -> {
							try {
								if (ItemArchive.replace(p.level().getServer(), owner, id, result)) sendPage(p, owner, pg);
							} catch (Throwable ignored) { }
						});
					}
				}
				case ArchiveAction.CONVERT -> {
					ItemStack src = p.getUUID().equals(owner) ? ItemArchive.convertibleCopy(owner, a.id()) : null;   // 本人・未変換・防具以外だけ
					if (src == null) {
						p.sendSystemMessage(Component.literal("変換できるのは自分の未変換の作品だけ（防具は不可）"), true);
						sendPage(p, owner, a.page());
					} else {
						int id = a.id(), pg = a.page();
						dev.pixelforge.judge.JudgeService.convert(p, src, result -> {
							try {
								if (ItemArchive.replace(p.level().getServer(), owner, id, result)) sendPage(p, owner, pg);
							} catch (Throwable ignored) { }
						});
					}
				}
				default -> { }
			}
		} catch (Throwable t) {
			// 不正なパケットでサーバーを落とさない
		}
	}

	static boolean sendPage(ServerPlayer p, UUID owner, int page) {
		ArchivePage pg = ItemArchive.page(p, owner, page);
		if (pg == null) return false;
		ServerPlayNetworking.send(p, pg);
		return true;
	}

	// ------------------------------------------------------------ コマンド

	private static void registerCommands(CommandDispatcher<CommandSourceStack> d) {
		// /oekaki は他担当も登録している。root に requires は付けない（誰でも使える）
		d.register(Commands.literal("oekaki").then(Commands.literal("item").then(Commands.literal("list")
			.executes(c -> list(c.getSource(), null))
			.then(Commands.argument("name", StringArgumentType.word())
				.suggests((c, b) -> {
					Set<String> names = new LinkedHashSet<>();
					for (String n : c.getSource().getServer().getPlayerList().getPlayerNamesArray()) names.add(n);
					names.addAll(ItemArchive.names());
					return SharedSuggestionProvider.suggest(names, b);
				})
				.executes(c -> list(c.getSource(), StringArgumentType.getString(c, "name")))))));
	}

	private static int list(CommandSourceStack src, String name) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		ServerPlayer p = src.getPlayerOrException();
		UUID owner;
		if (name == null) owner = p.getUUID();
		else {
			ServerPlayer online = src.getServer().getPlayerList().getPlayerByName(name);
			owner = online != null ? online.getUUID() : ItemArchive.findOwner(name);
		}
		if (owner == null) {
			src.sendFailure(Component.literal("『" + name + "』の作品は保管庫にない"));
			return 0;
		}
		if (!ItemArchive.has(owner)) {
			src.sendFailure(Component.literal(name == null ? "まだ保管された作品がない" : "『" + name + "』の作品はまだない"));
			return 0;
		}
		sendPage(p, owner, 0);
		return 1;
	}
}
