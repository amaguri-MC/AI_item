package dev.pixelforge.judge;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.pixelforge.common.OekakiPayloads.SetHeldPose;
import dev.pixelforge.common.OekakiPayloads.SubmitArmor;
import dev.pixelforge.common.OekakiPayloads.SubmitPet;
import dev.pixelforge.common.OekakiPayloads.SubmitDrawing;
import dev.pixelforge.common.OekakiPayloads.SubmitDrawingRgb;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** 鑑定担当の入口。SubmitDrawing の受信と /oekaki コマンド。 */
public final class JudgeMod implements ModInitializer {
	@Override
	public void onInitialize() {
		JudgeConfig cfg = new JudgeConfig(FabricLoader.getInstance().getConfigDir().resolve("oekaki.json"));
		cfg.load();
		JudgeService.init(cfg);

		ServerPlayNetworking.registerGlobalReceiver(SubmitDrawing.TYPE,
			(payload, context) -> JudgeService.onSubmit(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(SetHeldPose.TYPE,
			(payload, context) -> JudgeService.onSetHeldPose(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(SubmitPet.TYPE,
			(payload, context) -> JudgeService.onSubmitPet(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(SubmitArmor.TYPE,
			(payload, context) -> JudgeService.onSubmitArmor(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(SubmitDrawingRgb.TYPE,
			(payload, context) -> JudgeService.onSubmitRgb(context.player(), payload));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> JudgeService.onDisconnect(handler.getPlayer()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> JudgeService.onStopped());

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> dispatcher.register(
			Commands.literal("oekaki")
				.then(Commands.literal("key").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).then(Commands.argument("key", StringArgumentType.greedyString()).executes(ctx -> {
					String key = JudgeConfig.cleanKey(StringArgumentType.getString(ctx, "key"));
					if (key.isEmpty()) { ctx.getSource().sendFailure(Component.translatable("oekaki.judge.command.key.empty")); return 0; }
					cfg.setApiKey(key);
					// 本人にだけ（途中は出さない）。他の OP には通知しない
					reply(ctx.getSource(), Component.translatable("oekaki.judge.command.key.saved", JudgeConfig.maskKey(key), key.length()));
					if (!key.startsWith("sk-ant-")) reply(ctx.getSource(), Component.translatable("oekaki.judge.command.key.warn"));
					return 1;
				})))
				.then(Commands.literal("testkey").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(ctx -> {
					CommandSourceStack src = ctx.getSource();
					var server = src.getServer();
					reply(src, Component.translatable("oekaki.judge.command.testkey.start"));
					JudgeService.client.probeAsync().whenComplete((r, err) -> server.execute(() -> {
						if (err != null || r == null) { src.sendFailure(Component.translatable("oekaki.judge.fail.network")); return; }
						if (r.ok()) { reply(src, Component.translatable("oekaki.judge.command.testkey.ok", r.model())); return; }
						JudgeService.recordFailure(null, r.kind(), r.detail());
						src.sendFailure(Component.translatable("oekaki.judge.command.testkey.ng", Component.translatable(JudgeService.failKeyOf(r.kind()))));
						if (r.detail() != null && !r.detail().isEmpty()) src.sendFailure(Component.translatable("oekaki.judge.chat.opdetail", r.detail()));
					}));
					return 1;
				}))
				.then(Commands.literal("model").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).then(Commands.argument("name", StringArgumentType.string()).executes(ctx -> {
					cfg.setModel(StringArgumentType.getString(ctx, "name"));
					reply(ctx.getSource(), Component.translatable("oekaki.judge.command.saved"));
					return 1;
				})))
				.then(Commands.literal("status").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(ctx -> {
					String key = cfg.effectiveKey();
					if (key.isEmpty()) reply(ctx.getSource(), Component.translatable("oekaki.judge.command.status.nokey", cfg.model()));
					else reply(ctx.getSource(), Component.translatable("oekaki.judge.command.status.key", JudgeConfig.maskKey(key), key.length(), cfg.model()));
					var k = JudgeService.lastFailKind;
					if (k == null) reply(ctx.getSource(), Component.translatable("oekaki.judge.command.status.nolast"));
					else {
						reply(ctx.getSource(), Component.translatable("oekaki.judge.command.status.last", Component.translatable(JudgeService.failKeyOf(k))));
						String d = JudgeService.lastFailMsg;
						if (d != null && !d.isEmpty()) reply(ctx.getSource(), Component.translatable("oekaki.judge.chat.opdetail", d));
					}
					return 1;
				}))
				.then(Commands.literal("debug").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
					.then(Commands.literal("on").executes(ctx -> {
						JudgeService.DEBUG.add(ctx.getSource().getPlayerOrException().getUUID());
						reply(ctx.getSource(), Component.translatable("oekaki.judge.command.debug.on"));
						return 1;
					}))
					.then(Commands.literal("off").executes(ctx -> {
						JudgeService.DEBUG.remove(ctx.getSource().getPlayerOrException().getUUID());
						reply(ctx.getSource(), Component.translatable("oekaki.judge.command.debug.off"));
						return 1;
					})))
				.then(Commands.literal("rejudge").executes(ctx -> { // 誰でも（自分の仮鑑定アイテムだけ）
					JudgeService.rejudgeHeld(ctx.getSource().getPlayerOrException());
					return 1;
				}))
				.then(Commands.literal("convert").executes(ctx -> { // 誰でも（自分の手の中のアイテムだけ、1回だけ）
					JudgeService.convertHeld(ctx.getSource().getPlayerOrException());
					return 1;
				}))
				.then(Commands.literal("tune").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)) // 隠しコマンド: 返事は本人だけ
					.then(Commands.literal("list").executes(ctx -> {
						var all = cfg.tuneAll();
						if (all.isEmpty()) { reply(ctx.getSource(), Component.translatable("oekaki.judge.command.tune.none")); return 1; }
						var server = ctx.getSource().getServer();
						for (var e : all.entrySet()) {
							String name = server.services().nameToIdCache().get(e.getKey()).map(n -> n.name()).orElse(e.getKey().toString());
							reply(ctx.getSource(), Component.literal(name + " +" + e.getValue()));
						}
						return 1;
					}))
					.then(Commands.argument("player", StringArgumentType.string()).then(Commands.argument("points", IntegerArgumentType.integer(0, 40)).executes(ctx -> {
						var server = ctx.getSource().getServer();
						String name = StringArgumentType.getString(ctx, "player");
						int pts = IntegerArgumentType.getInteger(ctx, "points");
						java.util.UUID id = null;
						var online = server.getPlayerList().getPlayerByName(name);
						if (online != null) id = online.getUUID();
						else id = server.services().nameToIdCache().get(name).map(n -> n.id()).orElse(null);
						if (id == null) { ctx.getSource().sendFailure(Component.translatable("oekaki.judge.command.tune.unknown")); return 0; }
						cfg.setTune(id, pts);
						reply(ctx.getSource(), Component.translatable("oekaki.judge.command.tune.set", name, pts));
						return 1;
					}))))
				.then(Commands.literal("score").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(ctx -> { // OP のみ・本人だけに返す
					JudgeService.showScore(ctx.getSource().getPlayerOrException());
					return 1;
				}))
				.then(Commands.literal("pose").executes(ctx -> { // 誰でも（持ち方だけ直す画面）
					JudgeService.openPoseEditor(ctx.getSource().getPlayerOrException());
					return 1;
				}))
				.then(Commands.literal("reload").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(ctx -> {
					cfg.load();
					reply(ctx.getSource(), Component.translatable("oekaki.judge.command.reloaded"));
					return 1;
				}))));
	}

	private static void reply(CommandSourceStack src, Component c) { src.sendSuccess(() -> c, false); }
}
