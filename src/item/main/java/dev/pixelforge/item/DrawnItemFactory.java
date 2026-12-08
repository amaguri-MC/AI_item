package dev.pixelforge.item;

import dev.pixelforge.common.Oekaki;
import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.core.ArmorSkin;
import dev.pixelforge.core.ArmorSlot;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.Effect;
import dev.pixelforge.core.EffectType;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.core.Palette;
import dev.pixelforge.core.Rank;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.world.level.block.Block;

/** ItemSpec と絵から「描いたアイテム」の完成品を作る（契約: create(ItemSpec, Drawing, String) -> ItemStack）。 */
public final class DrawnItemFactory {
	private static final int LORE_WRAP = 18;

	private DrawnItemFactory() {}

	/** 色無制限モードの絵から作る。見た目用に DRAWING_RGB、互換用に一番近い染料色の DRAWING も入れる。 */
	public static ItemStack createRgb(ItemSpec spec, int[] argb, String author) {
		ItemStack stack = create(spec, Drawing.fromArgb(argb), author);
		stack.set(OekakiComponents.DRAWING_RGB, argb.clone());
		return stack;
	}

	/** 防具モードの絵から作る。アイコン（DRAWING_RGB / DRAWING）は正面の面から、見た目の着用はアセット oekaki:drawn_armor（render 担当）。 */
	public static ItemStack createArmor(ItemSpec spec, ArmorSkin skin, String author) {
		ArmorSlot slot = skin.slot();
		int[] icon = skin.icon();
		Rank rank = spec.rank();
		ItemStack stack = new ItemStack(ItemMod.DRAWN_ITEM, 1);
		stack.set(OekakiComponents.ARMOR_SKIN, skin);
		stack.set(OekakiComponents.DRAWING_RGB, icon.clone());
		stack.set(OekakiComponents.DRAWING, Drawing.fromArgb(icon).toBytes());
		stack.set(OekakiComponents.SPEC, spec);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(spec.name()).withStyle(Style.EMPTY.withColor(rank.color()).withItalic(false).withBold(rank == Rank.S)));
		stack.set(DataComponents.LORE, new ItemLore(lore(spec, author, slot, null)));
		durability(stack, spec);
		net.minecraft.world.entity.EquipmentSlot eq = switch (slot) {
			case HEAD -> net.minecraft.world.entity.EquipmentSlot.HEAD;
			case CHEST -> net.minecraft.world.entity.EquipmentSlot.CHEST;
			case LEGS -> net.minecraft.world.entity.EquipmentSlot.LEGS;
			case FEET -> net.minecraft.world.entity.EquipmentSlot.FEET;
		};
		EquipmentSlotGroup group = switch (slot) {
			case HEAD -> EquipmentSlotGroup.HEAD;
			case CHEST -> EquipmentSlotGroup.CHEST;
			case LEGS -> EquipmentSlotGroup.LEGS;
			case FEET -> EquipmentSlotGroup.FEET;
		};
		ResourceKey<EquipmentAsset> asset = ResourceKey.create(EquipmentAssets.ROOT_ID, Oekaki.id("drawn_armor"));
		stack.set(DataComponents.EQUIPPABLE, Equippable.builder(eq).setAsset(asset).setEquipSound(SoundEvents.ARMOR_EQUIP_GENERIC).build());
		ItemAttributeModifiers.Builder attrs = ItemAttributeModifiers.builder()
			.add(Attributes.ARMOR, new AttributeModifier(Oekaki.id("armor." + slot.name().toLowerCase()), rank.armor(slot), AttributeModifier.Operation.ADD_VALUE), group);
		if (rank.toughness() > 0) {
			attrs.add(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(Oekaki.id("armor_toughness." + slot.name().toLowerCase()), rank.toughness(), AttributeModifier.Operation.ADD_VALUE), group);
		}
		stack.set(DataComponents.ATTRIBUTE_MODIFIERS, attrs.build());
		return stack;
	}

	/** スキル「盾割り」（MELEE/TOOL のみ）。斧と同じ 5 秒の盾無効化。itemDamagePerAttack は今の値を保つ。説明行は効果の下（作者行の前）に 1 つだけ。 */
	public static void setShieldBreak(ItemStack stack, boolean on) {
		ItemSpec spec = stack.get(OekakiComponents.SPEC);
		if (spec == null || (spec.kind() != ItemKind.MELEE && spec.kind() != ItemKind.TOOL)) return;
		Weapon cur = stack.get(DataComponents.WEAPON);
		int perAttack = cur != null ? cur.itemDamagePerAttack() : (spec.kind() == ItemKind.TOOL ? 2 : 1);
		stack.set(OekakiComponents.SHIELD_BREAK, on);
		stack.set(DataComponents.WEAPON, on ? new Weapon(perAttack, Weapon.AXE_DISABLES_BLOCKING_FOR_SECONDS) : new Weapon(perAttack));
		ItemLore lore = stack.get(DataComponents.LORE);
		List<Component> lines = new ArrayList<>();
		if (lore != null) for (Component c : lore.lines()) {
			if (!(c.getContents() instanceof TranslatableContents t && t.getKey().equals("oekaki.item.lore.shield_break"))) lines.add(c);
		}
		if (on) {
			int at = lines.size();
			for (int i = 0; i < lines.size(); i++) {
				if (lines.get(i).getContents() instanceof TranslatableContents t && t.getKey().equals("oekaki.item.lore.author")) { at = i; break; }
			}
			lines.add(at, line(Component.translatable("oekaki.item.lore.shield_break"), 0xC9B38A));
		}
		stack.set(DataComponents.LORE, new ItemLore(lines));
	}

	/** 仮鑑定（ローカル判定）の印。PROVISIONAL を付け、説明行の最後に灰色で一言足す（二重には足さない）。 */
	public static void markProvisional(ItemStack stack) {
		stack.set(OekakiComponents.PROVISIONAL, true);
		ItemLore lore = stack.get(DataComponents.LORE);
		List<Component> lines = new ArrayList<>(lore != null ? lore.lines() : List.of());
		Component note = line(Component.translatable("oekaki.item.lore.provisional"), 0x888888);
		if (!lines.contains(note)) lines.add(note);
		stack.set(DataComponents.LORE, new ItemLore(lines));
	}

	/** ペット（kind=PET）。手に持っても何もしない。出現と動きは pet 担当が PET_FLY / SPEC を見て行う。最大スタック 1。 */
	public static ItemStack createPet(ItemSpec spec, int[] argb, boolean fly, String author) {
		ItemStack stack = new ItemStack(ItemMod.DRAWN_ITEM, 1);
		stack.set(OekakiComponents.DRAWING_RGB, argb.clone());
		stack.set(OekakiComponents.DRAWING, Drawing.fromArgb(argb).toBytes());
		stack.set(OekakiComponents.PET_FLY, fly);
		stack.set(OekakiComponents.SPEC, spec);
		Rank rank = spec.rank();
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(spec.name()).withStyle(Style.EMPTY.withColor(rank.color()).withItalic(false).withBold(rank == Rank.S)));
		stack.set(DataComponents.LORE, new ItemLore(lore(spec, author, null, fly)));
		return stack;
	}

	public static ItemStack create(ItemSpec spec, Drawing drawing, String author) {
		if (spec.kind() == ItemKind.ARMOR) // 保険: 防具は createArmor からだけ。普通の絵ならお守り扱い
			spec = new ItemSpec(ItemKind.CHARM, spec.name(), spec.description(), spec.damage(), spec.attackSpeed(),
				spec.durability(), spec.cooldownTicks(), spec.effects(), spec.quality());
		int count = switch (spec.kind()) { case THROWABLE -> 16; case FOOD -> 4; default -> 1; };
		ItemStack stack = new ItemStack(ItemMod.DRAWN_ITEM, count);
		byte[] pixels = drawing.toBytes();
		stack.set(OekakiComponents.DRAWING, pixels);
		stack.set(OekakiComponents.SPEC, spec);
		stack.set(DataComponents.CUSTOM_NAME, name(spec, drawing));
		stack.set(DataComponents.LORE, new ItemLore(lore(spec, author, null, null)));
		String group = "cd/" + Integer.toHexString(Arrays.hashCode(pixels) * 31 + spec.hashCode());

		switch (spec.kind()) {
			case MELEE -> {
				weaponAttributes(stack, spec);
				stack.set(DataComponents.WEAPON, new Weapon(1));
				durability(stack, spec);
			}
			case TOOL -> {
				weaponAttributes(stack, spec);
				stack.set(DataComponents.WEAPON, new Weapon(2));
				stack.set(DataComponents.TOOL, tool(spec));
				durability(stack, spec);
			}
			case RANGED -> {
				durability(stack, spec);
				stack.set(DataComponents.USE_COOLDOWN, new UseCooldown(Math.max(spec.cooldownTicks(), 10) / 20.0f, Optional.of(Oekaki.id(group))));
			}
			case THROWABLE -> {
				stack.set(DataComponents.MAX_STACK_SIZE, 16);
				stack.set(DataComponents.USE_COOLDOWN, new UseCooldown(Math.max(spec.cooldownTicks(), 4) / 20.0f, Optional.of(Oekaki.id(group))));
			}
			case FOOD -> {
				int nutrition = 4 + spec.damage() / 2;
				stack.set(DataComponents.MAX_STACK_SIZE, 4);
				stack.set(DataComponents.FOOD, new FoodProperties(nutrition, nutrition * 0.6f, true));
				stack.set(DataComponents.CONSUMABLE, Consumables.DEFAULT_FOOD);
			}
			case CHARM -> {
				durability(stack, spec);
				stack.set(DataComponents.USE_COOLDOWN, new UseCooldown(Math.max(spec.cooldownTicks(), 100) / 20.0f, Optional.of(Oekaki.id(group))));
			}
			case SHIELD -> {
				durability(stack, spec);
				stack.set(DataComponents.BLOCKS_ATTACKS, shield());
			}
			case PET, ARMOR -> {} // 防具は createArmor で作る（ここに来た場合は部品なし）
		}
		return stack;
	}

	// ---- 部品
	private static void durability(ItemStack stack, ItemSpec spec) {
		stack.set(DataComponents.MAX_DAMAGE, spec.durability());
		stack.set(DataComponents.DAMAGE, 0);
	}

	/** 攻撃力・攻撃速度。表示は「攻撃力 = damage」「攻撃速度 = attackSpeed」（素手の 1 と 4.0 を引いて足す）。 */
	private static void weaponAttributes(ItemStack stack, ItemSpec spec) {
		double damage = Math.max(spec.damage(), 1) - 1.0;
		double speed = spec.attackSpeed() - 4.0;
		stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
			.add(Attributes.ATTACK_DAMAGE, new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, damage, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
			.add(Attributes.ATTACK_SPEED, new AttributeModifier(Item.BASE_ATTACK_SPEED_ID, speed, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
			.build());
	}

	/** つるはし+斧+シャベル相当。速さ = 4 + 2 × MINING。耐久が大きいほど硬いブロックの採取（ドロップ）ができる。 */
	private static Tool tool(ItemSpec spec) {
		int mining = ItemEffects.power(spec, EffectType.MINING);
		float speed = 4.0f + 2.0f * mining;
		List<Tool.Rule> rules = new ArrayList<>();
		int d = spec.durability();
		var tooHard = d < 100 ? BlockTags.INCORRECT_FOR_WOODEN_TOOL
			: d < 250 ? BlockTags.INCORRECT_FOR_STONE_TOOL
			: d < 600 ? BlockTags.INCORRECT_FOR_IRON_TOOL
			: BlockTags.INCORRECT_FOR_DIAMOND_TOOL;
		HolderSet<Block> hard = BuiltInRegistries.BLOCK.getOrThrow(tooHard);
		rules.add(Tool.Rule.deniesDrops(hard));
		rules.add(Tool.Rule.minesAndDrops(BuiltInRegistries.BLOCK.getOrThrow(BlockTags.MINEABLE_WITH_PICKAXE), speed));
		rules.add(Tool.Rule.minesAndDrops(BuiltInRegistries.BLOCK.getOrThrow(BlockTags.MINEABLE_WITH_AXE), speed));
		rules.add(Tool.Rule.minesAndDrops(BuiltInRegistries.BLOCK.getOrThrow(BlockTags.MINEABLE_WITH_SHOVEL), speed));
		return new Tool(rules, 1.0f, 1, true);
	}

	/** バニラの盾と同じ防御（正面 90 度を全部防ぐ・0.25 秒で構え完了・斧で 5 秒無効化・3 以上のダメージで耐久が減る）。 */
	private static BlocksAttacks shield() {
		Optional<Holder<SoundEvent>> block = Optional.of(SoundEvents.SHIELD_BLOCK);
		Optional<Holder<SoundEvent>> broke = Optional.of(SoundEvents.SHIELD_BREAK);
		return new BlocksAttacks(0.25f, 1.0f,
			List.of(new BlocksAttacks.DamageReduction(90.0f, Optional.empty(), 0.0f, 1.0f)),
			new BlocksAttacks.ItemDamageFunction(3.0f, 1.0f, 1.0f),
			Optional.empty(), block, broke);
	}

	// ---- 名前と説明
	private static Component name(ItemSpec spec, Drawing drawing) {
		return Component.literal(spec.name()).withStyle(Style.EMPTY.withColor(spec.rank().color()).withItalic(false).withBold(spec.rank() == Rank.S));
	}

	/** 絵でいちばん多い色（黒・暗い灰・白は縁取り/背景として除く）。暗ければ明るく寄せる。 */
	static int nameColor(Drawing drawing) {
		int[] n = new int[16];
		for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) {
			int c = drawing.get(x, y);
			if (c >= 0) n[c]++;
		}
		int best = -1;
		for (int c = 0; c < 16; c++) {
			if (c == Palette.BLACK || c == Palette.GRAY || c == Palette.WHITE) continue;
			if (n[c] > 0 && (best < 0 || n[c] > n[best])) best = c;
		}
		if (best < 0) return 0xFFFFFF;
		int rgb = Palette.RGB[best];
		int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
		if (0.299 * r + 0.587 * g + 0.114 * b < 110) { r += (255 - r) * 2 / 5; g += (255 - g) * 2 / 5; b += (255 - b) * 2 / 5; }
		return r << 16 | g << 8 | b;
	}

	private static List<Component> lore(ItemSpec spec, String author, ArmorSlot slot, Boolean petFly) {
		List<Component> out = new ArrayList<>();
		Rank rank = spec.rank();
		out.add(line(Component.translatable("oekaki.item.lore.rank", rank.name()), rank.color()));
		String kindKey = petFly != null ? (petFly ? "oekaki.item.pet.fly" : "oekaki.item.pet.walk") : slot != null ? "oekaki.item.kind.armor." + slot.name().toLowerCase() : "oekaki.item.kind." + spec.kind().name().toLowerCase();
		out.add(line(Component.translatable(kindKey), 0x8FA3B8));
		String d = spec.description();
		for (int i = 0; i < d.length(); ) {
			int end = d.offsetByCodePoints(i, Math.min(LORE_WRAP, d.codePointCount(i, d.length())));
			out.add(line(Component.literal(d.substring(i, end)), 0xBBBBBB));
			i = end;
		}
		if (petFly != null) {
			if (spec.effects().isEmpty()) {
				String[] hearts = {"0.5", "0.75", "1", "1.25", "1.5"}; // 与えるダメージ（体力値 1〜3）をハートで
				out.add(line(Component.translatable("oekaki.item.pet.attack", hearts[rank.ordinal()]), 0xFF7A7A));
			}
			for (Effect e : spec.effects()) {
				out.add(line(Component.translatable("oekaki.item.pet.buff." + e.type().name().toLowerCase()), EffectInfo.of(e.type()).color()));
			}
		} else for (Effect e : spec.effects()) {
			EffectInfo.Info info = EffectInfo.of(e.type());
			MutableComponent l = Component.literal(info.symbol() + " ").append(Component.translatable(info.langKey())).append(" " + EffectInfo.roman(e.power()));
			out.add(line(l, info.color()));
		}
		if (author != null && !author.isBlank()) out.add(line(Component.translatable("oekaki.item.lore.author", author.strip()), 0x777777));
		return out;
	}

	private static Component line(MutableComponent c, int color) {
		return c.withStyle(Style.EMPTY.withColor(color).withItalic(false));
	}
}
