package dev.pixelforge.render.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.pixelforge.common.Oekaki;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 絵（1024 バイト）→ 32x32 の動的テクスチャ。
 * - 内容のハッシュ（64bit）でキャッシュ。同じ絵なら同じ Identifier（oekaki:dynamic/drawing_&lt;hex&gt;）。
 * - しばらく使われなかったものは TextureManager.release で解放（{@link #tick} を毎ティック呼ぶ）。切断時は全部解放。
 * - レンダースレッド以外から呼ばれたとき・作成に失敗したときは、リソースの「？」テクスチャを返す（落ちない）。
 */
public final class DrawingTextures {
	private DrawingTextures() {}

	/** 動的テクスチャが作れないときの代わり（assets/oekaki/textures/item/drawn_item.png。FallbackDrawing と同じ絵）。 */
	public static final Identifier FALLBACK_TEXTURE = Oekaki.id("textures/item/drawn_item.png");

	/** 使われなくなってから解放するまで（ミリ秒）。 */
	private static final long IDLE_RELEASE_MS = 60_000L;
	/** これを超えたら、直近 1 秒に使っていないものから古い順に解放（キャンバスのプレビューで大量に作られる対策）。 */
	private static final int SOFT_LIMIT = 256;
	private static final long MIN_KEEP_MS = 1_000L;

	/** 描画に使う一式。equals はテクスチャ Identifier だけで比べる（GUI のアイテム画像キャッシュの同一性に使われる）。 */
	public record Handle(Identifier texture, DrawnGeometry geometry) {
		@Override public boolean equals(Object o) { return o instanceof Handle h && h.texture.equals(texture); }
		@Override public int hashCode() { return texture.hashCode(); }
	}

	private static final class Entry {
		final byte[] pixels;
		final Handle handle;
		long lastUsed;
		Entry(byte[] pixels, Handle handle) { this.pixels = pixels; this.handle = handle; }
	}

	private static final Map<Identifier, Entry> BY_ID = new HashMap<>();
	/** 同じ配列インスタンス（アイテムのコンポーネント値）なら毎フレームのハッシュ計算を省く。キーは配列の同一性で比べられる。 */
	private static final Map<byte[], Identifier> BY_ARRAY = new WeakHashMap<>();
	private static Handle fallbackStatic;
	private static int tickCounter;

	/** 契約 API: 1024 バイトの絵 → 32x32 の動的テクスチャ。壊れた絵は「？」の絵になる。 */
	public static Identifier get(byte[] pixels) { return handle(pixels).texture(); }

	/** テクスチャと押し出し形状。null・壊れた・空の絵は「？」の絵。 */
	public static Handle handle(byte[] pixels) {
		try {
			if (FallbackDrawing.isUnusable(pixels)) return fallback();
			Handle h = obtain(pixels);
			return h != null ? h : fallback();
		} catch (RuntimeException e) { // 何があっても落とさない
			return fallbackStatic();
		}
	}

	/** 「？」の絵（動的テクスチャ。作れなければリソースの PNG）。 */
	public static Handle fallback() {
		Handle h = obtain(FallbackDrawing.pixels());
		return h != null ? h : fallbackStatic();
	}

	/** 描画直前に呼ぶ: 使用中の印をつける。 */
	public static void touch(Handle h) {
		Entry e = BY_ID.get(h.texture());
		if (e != null) e.lastUsed = now();
	}

	private static Handle obtain(byte[] pixels) {
		if (!RenderSystem.isOnRenderThread()) return null;
		long t = now();
		Identifier known = BY_ARRAY.get(pixels);
		if (known != null) {
			Entry e = BY_ID.get(known);
			if (e != null) { e.lastUsed = t; return e.handle; }
		}
		byte[] norm = Drawing.of(pixels).toBytes();
		long hash = hash64(norm);
		for (int probe = 0; probe < 8; probe++) {
			Identifier id = Oekaki.id("dynamic/drawing_" + String.format("%016x", hash + probe));
			Entry e = BY_ID.get(id);
			if (e == null) {
				e = create(id, norm);
				if (e == null) return null;
				BY_ID.put(id, e);
			} else if (!Arrays.equals(e.pixels, norm)) {
				continue; // ハッシュ衝突（まず起きない）→ 次の番号
			}
			e.lastUsed = t;
			BY_ARRAY.put(pixels, id);
			return e.handle;
		}
		return null;
	}

	private static Entry create(Identifier id, byte[] norm) {
		NativeImage img = null;
		try {
			img = new NativeImage(Drawing.SIZE, Drawing.SIZE, true);
			for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) {
				int c = norm[y * Drawing.SIZE + x];
				img.setPixel(x, y, c < 0 ? 0 : (0xFF000000 | Palette.RGB[c]));
			}
			final String label = "oekaki drawing " + id.getPath();
			DynamicTexture tex = new DynamicTexture(() -> label, img);
			img = null; // 以後は DynamicTexture が持つ（close も向こう）
			tex.upload();
			textures().register(id, tex);
			return new Entry(norm, new Handle(id, DrawnGeometry.build(norm)));
		} catch (RuntimeException e) {
			if (img != null) img.close();
			return null;
		}
	}

	/** 毎ティック（RenderClient が登録）。10 秒ごとに古いものを解放。 */
	public static void tick() {
		if (++tickCounter < 200 && BY_ID.size() <= SOFT_LIMIT) return;
		tickCounter = 0;
		long t = now();
		Iterator<Map.Entry<Identifier, Entry>> it = BY_ID.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Identifier, Entry> me = it.next();
			if (t - me.getValue().lastUsed > IDLE_RELEASE_MS) { release(me.getKey()); it.remove(); }
		}
		if (BY_ID.size() > SOFT_LIMIT) {
			List<Map.Entry<Identifier, Entry>> list = new ArrayList<>(BY_ID.entrySet());
			list.sort((a, b) -> Long.compare(a.getValue().lastUsed, b.getValue().lastUsed));
			for (Map.Entry<Identifier, Entry> me : list) {
				if (BY_ID.size() <= SOFT_LIMIT) break;
				if (t - me.getValue().lastUsed < MIN_KEEP_MS) break;
				release(me.getKey());
				BY_ID.remove(me.getKey());
			}
		}
		BY_ARRAY.values().removeIf(id -> !BY_ID.containsKey(id));
	}

	/** 全部解放（サーバーから切断したとき）。 */
	public static void releaseAll() {
		for (Identifier id : BY_ID.keySet()) release(id);
		BY_ID.clear();
		BY_ARRAY.clear();
	}

	/** 今キャッシュしている数（デバッグ用）。 */
	public static int size() { return BY_ID.size(); }

	private static void release(Identifier id) {
		try { textures().release(id); } catch (RuntimeException ignored) {}
	}

	private static Handle fallbackStatic() {
		if (fallbackStatic == null) fallbackStatic = new Handle(FALLBACK_TEXTURE, DrawnGeometry.build(FallbackDrawing.pixels()));
		return fallbackStatic;
	}

	private static TextureManager textures() { return Minecraft.getInstance().getTextureManager(); }

	private static long now() { return System.nanoTime() / 1_000_000L; }

	/** FNV-1a 64bit。 */
	static long hash64(byte[] b) {
		long h = 0xcbf29ce484222325L;
		for (byte x : b) { h ^= (x & 0xFF); h *= 0x100000001b3L; }
		return h;
	}
}
