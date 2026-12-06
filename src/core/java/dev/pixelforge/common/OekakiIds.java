package dev.pixelforge.common;

import net.minecraft.resources.Identifier;

/** 担当をまたぐID。登録はそれぞれの担当が行う。 */
public final class OekakiIds {
	/** 描いたアイテム（item 担当が登録）。中身は OekakiComponents.DRAWING / SPEC で決まる。 */
	public static final Identifier DRAWN_ITEM = Oekaki.id("drawn_item");
	/** お絵かき用紙（colors 担当が登録）。右クリックでキャンバスが開く。サバイバルでは完成時に1枚消費。 */
	public static final Identifier MAGIC_PAPER = Oekaki.id("magic_paper");
	private OekakiIds() {}
}
