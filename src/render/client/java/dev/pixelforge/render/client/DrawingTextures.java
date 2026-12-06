package dev.pixelforge.render.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.pixelforge.common.Oekaki;
import dev.pixelforge.core.ArmorSkin;
import dev.pixelforge.core.Drawing;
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
 * - 内容のハッシュ（64bit）でキャッシュ。同じ絵なら同じ Identifier（染料版 oekaki:dynamic/drawing_&lt;hex&gt;、ARGB 版 drawing_rgb_&lt;hex&gt;）。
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
		final int[] argb; // 正規化済み ARGB（衝突確認用）
		final Handle handle;
		long lastUsed;
		Entry(int[] argb, Handle handle) { this.argb = argb; this.handle = handle; }
	}

	private static final Map<Identifier, Entry> BY_ID = new HashMap<>();
	/** 同じ配列インスタンス（byte[] / int[] のコンポーネント値。ArmorSkin は中身の等しさ）なら毎フレームのハッシュ計算を省く。配列は同一性で比べられる。 */
	private static final Map<Object, Identifier> BY_ARRAY = new WeakHashMap<>();
	private static Handle fallbackStatic;
	private static int tickCounter;

	/** 契約 API: 1024 バイトの絵 → 32x32 の動的テクスチャ。壊れた絵は「？」の絵になる。 */
	public static Identifier get(byte[] pixels) { return handle(pixels).texture(); }

	/** 契約 v2: ARGB 1024 個（アルファ 128 以上=不透明、未満=透明）→ 32x32 の動的テクスチャ。キーは drawing_rgb_&lt;hash&gt; で byte 版と別。 */
	public static Identifier get(int[] argb) { return handleArgb(argb).texture(); }

	/**
	 * 契約 v4: 防具の絵 → 128x64 の動的テクスチャ（バニラ防具テクスチャの 2 倍、UV は同じ割合）。キーは armor_&lt;部位&gt;_&lt;hash&gt;。
	 * null・何も塗っていない・レンダースレッド外・作成失敗は null（呼び出し側は何も描かない＝透明）。
	 */
	public static Identifier get(ArmorSkin skin) {
		try {
			if (skin == null || skin.paintedCount() == 0 || !RenderSystem.isOnRenderThread()) return null;
			Identifier known = BY_ARRAY.get(skin); // ArmorSkin の equals/hashCode は中身で比べる
			Handle h = known != null ? touchKnown(known) : null;
			if (h == null) {
				int[] norm = skin.argb(); // of() で部位外は透明・アルファは 0/255 に丸め済み
				String prefix = "dynamic/armor_" + skin.slot().name().toLowerCase(java.util.Locale.ROOT) + "_";
				h = obtain(prefix, norm, skin, ArmorSkin.W, ArmorSkin.H, false);
			}
			return h != null ? h.texture() : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** テクスチャと押し出し形状。null・壊れた・空の絵は「？」の絵。 */
	public static Handle handle(byte[] pixels) {
		try {
			if (FallbackDrawing.isUnusable(pixels)) return fallback();
			if (!RenderSystem.isOnRenderThread()) return fallbackStatic();
			Identifier known = BY_ARRAY.get(pixels);
			Handle h = known != null ? touchKnown(known) : null;
			if (h == null) h = obtain(PREFIX_DYE, Drawing.of(pixels).toArgb(), pixels);
			return h != null ? h : fallback();
		} catch (RuntimeException e) { // 何があっても落とさない
			return fallbackStatic();
		}
	}

	/** ARGB 版。null・長さ違い・全部透明は「？」の絵。 */
	public static Handle handleArgb(int[] argb) {
		try {
			if (FallbackDrawing.isUnusableArgb(argb)) return fallback();
			if (!RenderSystem.isOnRenderThread()) return fallbackStatic();
			Identifier known = BY_ARRAY.get(argb);
			Handle h = known != null ? touchKnown(known) : null;
			if (h == null) h = obtain(PREFIX_RGB, normalizeArgb(argb), argb);
			return h != null ? h : fallback();
		} catch (RuntimeException e) {
			return fallbackStatic();
		}
	}

	/** 「？」の絵（動的テクスチャ。作れなければリソースの PNG）。 */
	public static Handle fallback() {
		if (!RenderSystem.isOnRenderThread()) return fallbackStatic();
		Handle h = obtain(PREFIX_DYE, Drawing.of(FallbackDrawing.pixels()).toArgb(), null);
		return h != null ? h : fallbackStatic();
	}

	/** 描画直前に呼ぶ: 使用中の印をつける。 */
	public static void touch(Handle h) {
		Entry e = BY_ID.get(h.texture());
		if (e != null) e.lastUsed = now();
	}

	private static final String PREFIX_DYE = "dynamic/drawing_", PREFIX_RGB = "dynamic/drawing_rgb_";

	/** アルファを 0 / 255 に丸める（半透明は扱わない）。 */
	static int[] normalizeArgb(int[] argb) {
		int[] out = new int[Drawing.SIZE * Drawing.SIZE];
		for (int i = 0; i < Math.min(out.length, argb.length); i++)
			out[i] = DrawnGeometry.isOpaque(argb[i]) ? (0xFF000000 | (argb[i] & 0xFFFFFF)) : 0;
		return out;
	}

	private static Handle touchKnown(Identifier id) {
		Entry e = BY_ID.get(id);
		if (e == null) return null;
		e.lastUsed = now();
		return e.handle;
	}

	/** norm: 正規化済み ARGB 1024 個。source: 元の配列（同一性キャッシュ用、null 可）。 */
	private static Handle obtain(String prefix, int[] norm, Object source) { return obtain(prefix, norm, source, Drawing.SIZE, Drawing.SIZE, true); }

	private static Handle obtain(String prefix, int[] norm, Object source, int w, int h, boolean geometry) {
		long t = now();
		long hash = hash64(norm);
		for (int probe = 0; probe < 8; probe++) {
			Identifier id = Oekaki.id(prefix + String.format("%016x", hash + probe));
			Entry e = BY_ID.get(id);
			if (e == null) {
				e = create(id, norm, w, h, geometry);
				if (e == null) return null;
				BY_ID.put(id, e);
			} else if (!Arrays.equals(e.argb, norm)) {
				continue; // ハッシュ衝突（まず起きない）→ 次の番号
			}
			e.lastUsed = t;
			if (source != null) BY_ARRAY.put(source, id);
			return e.handle;
		}
		return null;
	}

	private static Entry create(Identifier id, int[] norm, int w, int h, boolean geometry) {
		NativeImage img = null;
		try {
			img = new NativeImage(w, h, true);
			for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
				img.setPixel(x, y, norm[y * w + x]);
			final String label = "oekaki drawing " + id.getPath();
			DynamicTexture tex = new DynamicTexture(() -> label, img);
			img = null; // 以後は DynamicTexture が持つ（close も向こう）
			tex.upload();
			textures().register(id, tex);
			return new Entry(norm, new Handle(id, geometry ? DrawnGeometry.buildArgb(norm) : null));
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

	/** FNV-1a 64bit（int を 4 バイトずつ）。 */
	static long hash64(int[] a) {
		long h = 0xcbf29ce484222325L;
		for (int x : a) for (int k = 0; k < 4; k++) { h ^= (x >>> (k * 8)) & 0xFF; h *= 0x100000001b3L; }
		return h;
	}
}
