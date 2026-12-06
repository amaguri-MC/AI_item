package dev.pixelforge.colors;

import dev.pixelforge.common.OekakiPayloads;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** お絵かき用紙。右クリックでキャンバスを開く（用紙の消費は judge 担当）。 */
public class MagicPaperItem extends Item {
	public MagicPaperItem(Properties props) {
		super(props);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide()) return InteractionResult.SUCCESS;
		if (player instanceof ServerPlayer sp) {
			ServerPlayNetworking.send(sp, new OekakiPayloads.OpenCanvas(ColorUnlocks.allowedMask(sp), ColorUnlocks.isCreativeLike(sp)));
		}
		return InteractionResult.SUCCESS_SERVER;
	}
}
