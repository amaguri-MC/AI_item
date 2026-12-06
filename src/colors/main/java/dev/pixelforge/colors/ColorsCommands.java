package dev.pixelforge.colors;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /oekaki colors（誰でも）、/oekaki unlockall（OP・テスト用）。 */
final class ColorsCommands {
	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(Commands.literal("oekaki")
			.then(Commands.literal("colors").executes(c -> {
				ServerPlayer p = c.getSource().getPlayerOrException();
				int mask = ColorUnlocks.allowedMask(p);
				StringBuilder sb = new StringBuilder();
				int n = 0;
				for (int i = 0; i < 16; i++) if ((mask & (1 << i)) != 0) { if (n++ > 0) sb.append("、"); sb.append(ColorUnlocks.JA[i]); }
				String text = "使える色（" + n + "/16）: " + sb;
				c.getSource().sendSuccess(() -> Component.literal(text), false);
				return n;
			}))
			.then(Commands.literal("unlockall")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.executes(c -> {
					ColorUnlocks.unlockAll(c.getSource().getPlayerOrException());
					c.getSource().sendSuccess(() -> Component.literal("全16色を解放した"), true);
					return 1;
				})));
	}

	private ColorsCommands() {}
}
