package dev.pixelforge.archive;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.common.OekakiPayloads.ArchiveEntry;
import dev.pixelforge.common.OekakiPayloads.ArchivePage;
import dev.pixelforge.core.Rank;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 描いたアイテムの保管庫（サーバー側）。ワールドフォルダの oekaki_archive/&lt;UUID&gt;.dat に持ち主ごとに保存する。
 * 形式は tools/archive/FORMAT.md。すべてサーバースレッドから呼ぶ前提（同期）。ファイルの入出力の失敗は握る。
 */
public final class ItemArchive {
	private static final Logger LOG = LoggerFactory.getLogger("oekaki-archive");
	public static final int PAGE_SIZE = 24;
	public static final int FORMAT_VERSION = 1;
	static final int MAX_PER_OWNER = 5000;

	/** 1件。stack が null のものは読めなかった項目（raw をそのまま書き戻す）。 */
	private static final class Rec {
		final int id; final long createdAt; final ItemStack stack; final CompoundTag raw;
		Rec(int id, long createdAt, ItemStack stack, CompoundTag raw) { this.id = id; this.createdAt = createdAt; this.stack = stack; this.raw = raw; }
	}

	private static final class Book {
		final UUID owner; String name; int next = 1;
		final List<Rec> recs = new ArrayList<>();
		Book(UUID owner, String name) { this.owner = owner; this.name = name; }
	}

	private static final Map<UUID, Book> BOOKS = new HashMap<>();
	private static Path dir;
	private static RegistryAccess registries;

	// ------------------------------------------------------------ 起動・停止

	/** サーバー開始時。保管庫のファイルを全部読む（壊れたものは .broken に退避して空から）。 */
	public static synchronized void load(MinecraftServer server) {
		BOOKS.clear();
		try {
			dir = server.getWorldPath(LevelResource.ROOT).resolve("oekaki_archive");
			registries = server.registryAccess();
			Files.createDirectories(dir);
		} catch (Exception e) {
			LOG.warn("archive: cannot prepare folder: {}", e.toString());
			dir = null;
			return;
		}
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.dat")) {
			for (Path f : ds) {
				try {
					Book b = readBook(f);
					if (b != null) BOOKS.put(b.owner, b);
				} catch (Throwable t) {
					quarantine(f, t);
				}
			}
		} catch (Throwable t) {
			LOG.warn("archive: cannot list folder: {}", t.toString());
		}
		LOG.info("archive: loaded {} books", BOOKS.size());
	}

	/** サーバー停止時。念のため全部保存。 */
	public static synchronized void saveAll() {
		for (Book b : BOOKS.values()) save(b);
	}

	public static synchronized void unload() {
		BOOKS.clear();
		dir = null;
		registries = null;
	}

	// ------------------------------------------------------------ 記録

	/** 鑑定で完成したアイテムのコピーを保管する。失敗しても例外は投げない。 */
	public static synchronized void record(ServerPlayer owner, ItemStack stack) {
		try {
			if (dir == null || owner == null || stack == null || stack.isEmpty()) return;
			UUID id = owner.getUUID();
			Book b = BOOKS.computeIfAbsent(id, k -> new Book(k, owner.getPlainTextName()));
			b.name = owner.getPlainTextName();
			if (b.recs.size() >= MAX_PER_OWNER) b.recs.remove(0);   // 溢れたら一番古いものを捨てる
			ItemStack copy = stack.copy();
			copy.setCount(unit(copy));
			b.recs.add(new Rec(b.next++, System.currentTimeMillis(), copy, null));
			save(b);
		} catch (Throwable t) {
			LOG.warn("archive: record failed: {}", t.toString());
		}
	}

	// ------------------------------------------------------------ 参照

	public static synchronized boolean has(UUID owner) { return BOOKS.containsKey(owner); }

	/** 名前（大文字小文字は問わない）から持ち主の UUID を探す。保管庫に無ければ null。 */
	public static synchronized UUID findOwner(String name) {
		if (name == null) return null;
		for (Book b : BOOKS.values()) if (b.name.equalsIgnoreCase(name)) return b.owner;
		return null;
	}

	/** 名前の補完用（保管庫にいる人の名前）。 */
	public static synchronized List<String> names() {
		List<String> out = new ArrayList<>();
		for (Book b : BOOKS.values()) out.add(b.name);
		return out;
	}

	public static synchronized String nameOf(UUID owner) {
		Book b = BOOKS.get(owner);
		return b == null ? null : b.name;
	}

	public static synchronized int count(UUID owner) {
		Book b = BOOKS.get(owner);
		return b == null ? 0 : (int) b.recs.stream().filter(r -> r.stack != null).count();
	}

	/** 取り出しのダイヤ数。D1 C2 B4 A8 S16、クリエ相当は 0。 */
	public static int cost(Rank rank) {
		return switch (rank) { case D -> 1; case C -> 2; case B -> 4; case A -> 8; case S -> 16; };
	}

	public static Rank rankOf(ItemStack stack) {
		var spec = stack.get(OekakiComponents.SPEC);
		return spec == null ? Rank.D : spec.rank();
	}

	/** 値段を決めるランク: 今の姿と ALT_FORM の中の姿の高い方（安い姿で取り出して変換で戻す抜け道を塞ぐ）。 */
	public static Rank costRankOf(ItemStack stack) {
		Rank r = rankOf(stack);
		ItemStack alt = stack.get(OekakiComponents.ALT_FORM);
		if (alt != null && !alt.isEmpty()) {
			Rank a = rankOf(alt);
			if (a.ordinal() > r.ordinal()) r = a;
		}
		return r;
	}

	public static int costFor(ServerPlayer viewer, ItemStack stack) {
		return dev.pixelforge.colors.ColorUnlocks.isCreativeLike(viewer) ? 0 : cost(costRankOf(stack));
	}

	/** 持ち物（メインの 36 マス）のダイヤの数。 */
	public static int diamonds(ServerPlayer p) {
		int n = 0;
		for (ItemStack s : p.getInventory().getNonEquipmentItems()) if (!s.isEmpty() && s.getItem() == Items.DIAMOND) n += s.getCount();
		return n;
	}

	/** 見ている人向けの 1 ページ分（新しい順）。ページ番号は範囲に丸める。持ち主が居なければ null。 */
	public static synchronized ArchivePage page(ServerPlayer viewer, UUID owner, int page) {
		Book b = BOOKS.get(owner);
		if (b == null) return null;
		List<Rec> shown = new ArrayList<>();
		for (int i = b.recs.size() - 1; i >= 0; i--) if (b.recs.get(i).stack != null) shown.add(b.recs.get(i));
		int pages = Math.max(1, (shown.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int pg = Math.max(0, Math.min(pages - 1, page));
		List<ArchiveEntry> out = new ArrayList<>();
		for (int i = pg * PAGE_SIZE; i < Math.min(shown.size(), (pg + 1) * PAGE_SIZE); i++) {
			Rec r = shown.get(i);
			out.add(new ArchiveEntry(r.id, r.createdAt, r.stack.copy(), costFor(viewer, r.stack), rankOf(r.stack).name()));
		}
		return new ArchivePage(owner, b.name, pg, pages, out, canDelete(viewer, owner), diamonds(viewer), shown.size(), debugOf(viewer));
	}

	private static boolean debugOf(ServerPlayer p) {
		try { return dev.pixelforge.judge.JudgeService.isDebug(p); } catch (Throwable t) { return false; }
	}

	public static boolean canDelete(ServerPlayer viewer, UUID owner) {
		return viewer.getUUID().equals(owner) || net.minecraft.commands.Commands.LEVEL_GAMEMASTERS.check(viewer.permissions());
	}

	// ------------------------------------------------------------ 取り出し・削除

	public enum Result { OK, NOT_FOUND, NO_DIAMONDS, DENIED }

	/** 取り出す。サーバーが権威: ダイヤ数はここで数え直し、足りなければ何も変えない。 */
	public static synchronized Result take(ServerPlayer viewer, UUID owner, int id) {
		Book b = BOOKS.get(owner);
		Rec r = b == null ? null : find(b, id);
		if (r == null) return Result.NOT_FOUND;
		int need = costFor(viewer, r.stack);
		if (need > 0) {
			if (diamonds(viewer) < need) return Result.NO_DIAMONDS;
			removeDiamonds(viewer, need);
		}
		ItemStack give = r.stack.copy();
		give.setCount(unit(give));
		viewer.getInventory().placeItemBackInInventory(give);   // 入りきらなければ足元に落ちる
		return Result.OK;
	}

	/** 消す。持ち主本人か OP だけ。 */
	public static synchronized Result delete(ServerPlayer viewer, UUID owner, int id) {
		if (!canDelete(viewer, owner)) return Result.DENIED;
		Book b = BOOKS.get(owner);
		Rec r = b == null ? null : find(b, id);
		if (r == null) return Result.NOT_FOUND;
		b.recs.remove(r);
		save(b);
		return Result.OK;
	}

	/** 1組の個数（THROWABLE 16・FOOD 4・他 1）。ALT_FORM の中身は触らない（judge が正規化する）。 */
	public static int unit(ItemStack s) {
		var spec = s.get(OekakiComponents.SPEC);
		if (spec == null) return 1;
		return switch (spec.kind()) { case THROWABLE -> 16; case FOOD -> 4; default -> 1; };
	}

	private static ItemStack normalized(ItemStack s) {
		ItemStack c = s.copy();
		c.setCount(unit(c));
		return c;
	}

	/** 仮鑑定か。 */
	public static boolean isProvisional(ItemStack s) {
		return !Boolean.FALSE.equals(s.get(OekakiComponents.PROVISIONAL));   // 部品なし（旧版の作品）か true
	}

	/** 鑑定し直し用: 持ち主本人の、仮鑑定の作品のコピー。無ければ null。 */
	public static synchronized ItemStack provisionalCopy(UUID owner, int id) {
		Book b = BOOKS.get(owner);
		Rec r = b == null ? null : find(b, id);
		return r == null || !isProvisional(r.stack) ? null : normalized(r.stack);
	}

	/** 変換できるか: 防具ではない（何度でも）。 */
	public static boolean convertible(ItemStack s) {
		var spec = s.get(OekakiComponents.SPEC);
		return spec != null && spec.kind() != dev.pixelforge.core.ItemKind.ARMOR;
	}

	/** 変換用: 持ち主本人の、変換できる作品のコピー。無ければ null。 */
	public static synchronized ItemStack convertibleCopy(UUID owner, int id) {
		Book b = BOOKS.get(owner);
		Rec r = b == null ? null : find(b, id);
		return r == null || !convertible(r.stack) ? null : normalized(r.stack);
	}

	/** 作品を置き換える（鑑定し直しの成功時）。id は変えない。成功したら true。 */
	public static synchronized boolean replace(MinecraftServer server, UUID owner, int id, ItemStack stack) {
		try {
			Book b = BOOKS.get(owner);
			if (b == null || stack == null || stack.isEmpty()) return false;
			for (int i = 0; i < b.recs.size(); i++) {
				Rec r = b.recs.get(i);
				if (r.id != id || r.stack == null) continue;
				ItemStack copy = stack.copy();
				copy.setCount(unit(copy));
				b.recs.set(i, new Rec(r.id, r.createdAt, copy, null));
				save(b);
				return true;
			}
		} catch (Throwable t) {
			LOG.warn("archive: replace failed: {}", t.toString());
		}
		return false;
	}

	/** 絵の部品（DRAWING_RGB / DRAWING / ARMOR_SKIN）が一致する最新の作品の id。無ければ -1。 */
	public static synchronized int findIdByDrawing(MinecraftServer server, UUID owner, ItemStack stack) {
		Book b = BOOKS.get(owner);
		if (b == null || stack == null) return -1;
		for (int i = b.recs.size() - 1; i >= 0; i--) {
			Rec r = b.recs.get(i);
			if (r.stack != null && sameDrawing(r.stack, stack)) return r.id;
		}
		return -1;
	}

	private static boolean sameDrawing(ItemStack a, ItemStack b) {
		if (!java.util.Arrays.equals(a.get(OekakiComponents.DRAWING_RGB), b.get(OekakiComponents.DRAWING_RGB))) return false;
		if (!java.util.Arrays.equals(a.get(OekakiComponents.DRAWING), b.get(OekakiComponents.DRAWING))) return false;
		return java.util.Objects.equals(a.get(OekakiComponents.ARMOR_SKIN), b.get(OekakiComponents.ARMOR_SKIN));
	}

	private static Rec find(Book b, int id) {
		for (Rec r : b.recs) if (r.id == id && r.stack != null) return r;
		return null;
	}

	private static void removeDiamonds(ServerPlayer p, int n) {
		for (ItemStack s : p.getInventory().getNonEquipmentItems()) {
			if (n <= 0) break;
			if (s.isEmpty() || s.getItem() != Items.DIAMOND) continue;
			int t = Math.min(n, s.getCount());
			s.shrink(t);
			n -= t;
		}
	}

	// ------------------------------------------------------------ ファイル

	private static Path fileOf(UUID id) { return dir.resolve(id + ".dat"); }

	private static void save(Book b) {
		if (dir == null || registries == null) return;
		try {
			var ops = registries.createSerializationContext(NbtOps.INSTANCE);
			CompoundTag root = new CompoundTag();
			root.putInt("version", FORMAT_VERSION);
			root.putString("owner", b.owner.toString());
			root.putString("name", b.name);
			root.putInt("next", b.next);
			ListTag items = new ListTag();
			for (Rec r : b.recs) {
				CompoundTag t;
				if (r.stack == null) {
					t = r.raw == null ? null : r.raw.copy();
				} else {
					Optional<Tag> enc = ItemStack.CODEC.encodeStart(ops, r.stack).result();
					if (enc.isEmpty()) continue;
					t = new CompoundTag();
					t.putInt("id", r.id);
					t.putLong("at", r.createdAt);
					t.put("item", enc.get());
				}
				if (t != null) items.add(t);
			}
			root.put("items", items);
			Path f = fileOf(b.owner);
			Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
			NbtIo.writeCompressed(root, tmp);
			try {
				Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException e) {
				Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (Throwable t) {
			LOG.warn("archive: save failed for {}: {}", b.owner, t.toString());
		}
	}

	private static Book readBook(Path f) throws IOException {
		CompoundTag root = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
		UUID owner = UUID.fromString(root.getStringOr("owner", ""));
		Book b = new Book(owner, root.getStringOr("name", owner.toString().substring(0, 8)));
		b.next = Math.max(1, root.getInt("next").orElse(1));
		var ops = registries.createSerializationContext(NbtOps.INSTANCE);
		int maxId = 0;
		for (Tag tag : root.getListOrEmpty("items")) {
			if (!(tag instanceof CompoundTag t)) continue;
			int id = t.getInt("id").orElse(0);
			long at = t.getLongOr("at", 0L);
			maxId = Math.max(maxId, id);
			ItemStack st = null;
			try {
				Tag item = t.get("item");
				if (item != null) st = ItemStack.CODEC.parse(ops, item).result().orElse(null);
			} catch (Throwable ignored) { }
			if (st == null || st.isEmpty()) b.recs.add(new Rec(id, at, null, t));   // 読めない項目は残しておく（Mod を戻せば復活）
			else b.recs.add(new Rec(id, at, st, null));
		}
		b.next = Math.max(b.next, maxId + 1);
		return b;
	}

	/** 壊れたファイルは消さず .broken-時刻 に改名してサーバーを続行する。 */
	private static void quarantine(Path f, Throwable cause) {
		LOG.warn("archive: broken file {} ({}), moved aside", f.getFileName(), cause.toString());
		try {
			Files.move(f, f.resolveSibling(f.getFileName() + ".broken-" + System.currentTimeMillis()), StandardCopyOption.REPLACE_EXISTING);
		} catch (Throwable t) {
			LOG.warn("archive: cannot move broken file: {}", t.toString());
		}
	}

	private ItemArchive() {}
}
