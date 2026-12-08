package dev.pixelforge.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** AI が使えない時の判定器。形で kind、色で属性、手間で強さ、名前は seed で選ぶ。同じ絵＋同じ seed は同じ結果。 */
public final class LocalJudge {
    private LocalJudge() {}

    private static final int N = Drawing.SIZE;

    public static ItemSpec judge(Drawing d, long seed) {
        Shape s = new Shape(d);
        Random rnd = new Random(seed * 0x9E3779B97F4A7C15L + d.hashCode());
        if (s.n == 0) {
            return Balance.clamp(new ItemSpec(ItemKind.CHARM, "白紙のお札", "何も描かれていない、ただの紙切れ。", 0, 1.0, 10, 40, List.of(), 0));
        }
        ItemKind kind = decideKind(s);
        int[] counts = new int[16];
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) { int c = d.get(x, y); if (c >= 0) counts[c]++; }
        int colors = 0;
        for (int c : counts) if (c > 0) colors++;

        // 手間: 画素数と色数。0..2 の小さな上乗せ
        int effort = s.n + 24 * colors;
        int bonus = effort >= 560 ? 2 : effort >= 240 ? 1 : 0;

        // 色 → 属性（多い順、全体の 15% 以上の色だけ、最大3つ、重複なし）
        Integer[] order = new Integer[16];
        for (int i = 0; i < 16; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> counts[b] != counts[a] ? Integer.compare(counts[b], counts[a]) : Integer.compare(a, b));
        List<Effect> effects = new ArrayList<>();
        for (int i = 0; i < 16 && effects.size() < 3; i++) {
            int c = order[i];
            if (counts[c] == 0) break;
            if (i > 0 && counts[c] * 100 < s.n * 15) break;
            EffectType t = effectFor(c, kind);
            boolean dup = false;
            for (Effect e : effects) if (e.type() == t) dup = true;
            if (dup) continue;
            int power = effects.isEmpty() ? 1 + bonus : 1;
            effects.add(new Effect(t, power));
        }

        int damage, dur, cd;
        double speed;
        switch (kind) {
            case MELEE -> { damage = 4 + bonus; speed = 1.6; dur = 200 + 50 * bonus; cd = 0; }
            case TOOL -> { damage = 2 + bonus; speed = 1.2; dur = 350 + 100 * bonus; cd = 0; }
            case RANGED -> { damage = 3 + bonus; speed = 1.0; dur = 150 + 50 * bonus; cd = 20; }
            case THROWABLE -> { damage = 3 + bonus; speed = 1.0; dur = 1; cd = 10; }
            case FOOD -> { damage = 0; speed = 1.0; dur = 1; cd = 0; }
            case CHARM -> { damage = 0; speed = 1.0; dur = 100 + 50 * bonus; cd = 60 - 10 * bonus; }
            default -> { damage = 0; speed = 1.0; dur = 300 + 100 * bonus; cd = 0; } // SHIELD
        }

        EffectType primary = effects.isEmpty() ? null : effects.get(0).type();
        boolean bow = kind == ItemKind.RANGED && s.looksBow();
        String name = makeName(kind, primary, bow, counts[order[0]] > 0 ? order[0] : -1, rnd);
        String desc = makeDesc(kind, effects);
        return Balance.clamp(new ItemSpec(kind, name, desc, damage, speed, dur, cd, effects, estimateQuality(d)));
    }

    // ---------- 上手さ（quality）の推定 ----------
    public static final int MAX_LOCAL_QUALITY = 75;

    /** 同系色の濃淡の並び（明暗の段）。 */
    private static final int[][] FAMILIES = {
            {Palette.BLACK, Palette.GRAY, Palette.LIGHT_GRAY, Palette.WHITE},
            {Palette.BROWN, Palette.RED, Palette.ORANGE, Palette.YELLOW},
            {Palette.RED, Palette.PINK, Palette.WHITE},
            {Palette.PURPLE, Palette.MAGENTA, Palette.PINK},
            {Palette.GREEN, Palette.LIME, Palette.YELLOW},
            {Palette.BLUE, Palette.CYAN, Palette.LIGHT_BLUE, Palette.WHITE},
            {Palette.BROWN, Palette.ORANGE, Palette.YELLOW},
    };

    /**
     * 絵の測れる量から上手さ 0..75 を推定する（AI が使えない時の代用）。
     * 画素数・色数・同系色の濃淡の段数・輪郭のまとまりで加点し、塗りつぶし過ぎ・ノイズ（隣と色がばらばら）は大きく減点する。
     */
    public static int estimateQuality(Drawing d) {
        int n = 0;
        int[] counts = new int[16];
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) { int c = d.get(x, y); if (c >= 0) { n++; counts[c]++; } }
        if (n == 0) return 0;
        int colors = 0;
        for (int c : counts) if (c >= 3) colors++;
        // 濃淡: 同系色のうち 3 画素以上使った色の数 − 1 の合計
        int shade = 0;
        for (int[] f : FAMILIES) { int k = 0; for (int c : f) if (counts[c] >= 3) k++; shade += Math.max(0, k - 1); }
        shade = Math.min(4, shade);
        // 隣り合う画素の色の変化（4近傍）と、最大の連結成分（8近傍）
        int pairs = 0, diff = 0;
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            int c = d.get(x, y);
            if (c < 0) continue;
            int r = d.get(x + 1, y), b = d.get(x, y + 1);
            if (r >= 0) { pairs++; if (r != c) diff++; }
            if (b >= 0) { pairs++; if (b != c) diff++; }
        }
        double t = diff / (double) n; // ノイズは約1.8、まとまった絵は1未満
        boolean[][] seen = new boolean[N][N];
        int largest = 0;
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            if (d.get(x, y) < 0 || seen[y][x]) continue;
            int size = 0; java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
            q.add(new int[]{x, y}); seen[y][x] = true;
            while (!q.isEmpty()) {
                int[] p = q.poll(); size++;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int nx = p[0] + dx, ny = p[1] + dy;
                    if (nx < 0 || ny < 0 || nx >= N || ny >= N || seen[ny][nx] || d.get(nx, ny) < 0) continue;
                    seen[ny][nx] = true; q.add(new int[]{nx, ny});
                }
            }
            largest = Math.max(largest, size);
        }
        // 同じ色の仲間が隣（8近傍）にいる画素の割合。点々のノイズは低い。
        int withMate = 0;
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            int c = d.get(x, y);
            if (c < 0) continue;
            boolean mate = false;
            for (int dy = -1; dy <= 1 && !mate; dy++) for (int dx = -1; dx <= 1; dx++)
                if ((dx != 0 || dy != 0) && d.get(x + dx, y + dy) == c) { mate = true; break; }
            if (mate) withMate++;
        }
        double mateFactor = Math.min(1.0, withMate / (double) n / 0.8);
        mateFactor *= mateFactor;
        double cohesion = largest / (double) n;
        double coverage = n / (double) (N * N);

        double score = Math.min(1.0, n / 150.0) * 15          // 手間（画素数）
                + Math.min(5, colors) * 4                      // 色数
                + shade * 7                                    // 濃淡の段数
                + cohesion * 10;                               // 輪郭のまとまり
        double fillFactor = coverage <= 0.5 ? 1.0 : Math.max(0.05, 1.0 - (coverage - 0.5) / 0.4);
        double noiseFactor = t <= 0.7 ? 1.0 : Math.max(0.05, 1.0 - (t - 0.7) / 0.6);
        // 単色は濃淡ゼロなので上限が低い。全体を 0.9 倍して 75 以下に収める。
        int q = (int) Math.round(score * 0.9 * fillFactor * noiseFactor * mateFactor);
        return Math.max(0, Math.min(MAX_LOCAL_QUALITY, q));
    }

    // ---------- 防具 ----------
    static String[] armorWords(ArmorSlot slot) {
        return switch (slot) {
            case HEAD -> new String[]{"兜", "ヘルム", "帽子"};
            case CHEST -> new String[]{"鎧", "胸当て", "ローブ"};
            case LEGS -> new String[]{"すね当て", "脚甲", "ズボン"};
            case FEET -> new String[]{"靴", "ブーツ", "具足"};
        };
    }

    /** 防具向けの属性（色→効果）。FIRE/FREEZE/POISON は殴ってきた相手への反撃、他は着ている間の自分への効果。 */
    static EffectType armorEffectFor(int color) {
        return switch (color) {
            case Palette.RED, Palette.ORANGE -> EffectType.FIRE;
            case Palette.LIGHT_BLUE, Palette.CYAN -> EffectType.FREEZE;
            case Palette.GREEN -> EffectType.POISON;
            case Palette.LIME -> EffectType.SPEED;
            case Palette.YELLOW -> EffectType.JUMP;
            case Palette.PINK, Palette.MAGENTA -> EffectType.REGEN;
            case Palette.WHITE, Palette.PURPLE -> EffectType.NIGHT_VISION;
            case Palette.BLUE -> EffectType.WATER_BREATHING;
            default -> EffectType.RESISTANCE; // 黒・茶・灰
        };
    }

    /** 防具の絵を判定する。kind=ARMOR、damage 0、名前は「属性の言葉＋部位の言葉」。最後に Balance.clamp。 */
    public static ItemSpec judgeArmor(ArmorSkin skin, long seed) {
        ArmorSlot slot = skin.slot();
        Random rnd = new Random(seed * 0x9E3779B97F4A7C15L + skin.hashCode());
        int[] dye = new int[ArmorSkin.W * ArmorSkin.H];
        int[] counts = new int[16];
        int n = 0;
        for (int i = 0; i < dye.length; i++) {
            int c = skin.get(i % ArmorSkin.W, i / ArmorSkin.W);
            if (c == 0) { dye[i] = -1; continue; }
            dye[i] = Palette.nearest(c & 0xFFFFFF); counts[dye[i]]++; n++;
        }
        String[] words = armorWords(slot);
        String shape = words[rnd.nextInt(words.length)];
        if (n == 0) {
            String nm = (rnd.nextInt(2) == 0 ? "素朴な" : "ただの") + shape;
            return Balance.clamp(new ItemSpec(ItemKind.ARMOR, nm, "何も描かれていない、ただの" + slot.label() + "の防具。", 0, 1.0, 1, 0, List.of(), 0));
        }
        int quality = armorQuality(skin, dye, counts, n);

        Integer[] order = new Integer[16];
        for (int i = 0; i < 16; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> counts[b] != counts[a] ? Integer.compare(counts[b], counts[a]) : Integer.compare(a, b));
        int bonus = quality >= 60 ? 2 : quality >= 35 ? 1 : 0;
        List<Effect> effects = new ArrayList<>();
        for (int i = 0; i < 16 && effects.size() < 3; i++) {
            int c = order[i];
            if (counts[c] == 0) break;
            if (i > 0 && counts[c] * 100 < n * 15) break;
            EffectType t = armorEffectFor(c);
            boolean dup = false;
            for (Effect e : effects) if (e.type() == t) dup = true;
            if (dup) continue;
            effects.add(new Effect(t, effects.isEmpty() ? 1 + bonus : 1));
        }
        String name;
        if (effects.isEmpty()) name = "ただの" + shape;
        else {
            String[] m = MODS[effects.get(0).type().ordinal()];
            name = m[rnd.nextInt(m.length)] + shape;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(2, effects.size()); i++) b.append(effectPhrase(effects.get(i).type()));
        if (b.length() == 0) b.append("素朴な味わいの");
        b.append(slot.label()).append("を守る防具。");
        return Balance.clamp(new ItemSpec(ItemKind.ARMOR, name, b.toString(), 0, 1.0, 1, 0, effects, quality));
    }

    /** 防具の上手さ 0..75: 部位の面を塗った割合・色数・濃淡・まとまり。単色の塗りつぶしやノイズは低い。 */
    private static int armorQuality(ArmorSkin skin, int[] dye, int[] counts, int n) {
        int area = 0;
        for (ArmorSlot.Face f : skin.slot().faces()) area += f.w() * f.h();
        double coverage = n / (double) area;
        int colors = 0;
        for (int c : counts) if (c >= 6) colors++;
        int shade = 0;
        for (int[] f : FAMILIES) { int k = 0; for (int c : f) if (counts[c] >= 6) k++; shade += Math.max(0, k - 1); }
        shade = Math.min(4, shade);
        int W = ArmorSkin.W, H = ArmorSkin.H, diff = 0, withMate = 0;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int c = dye[y * W + x];
            if (c < 0) continue;
            if (x + 1 < W && dye[y * W + x + 1] >= 0 && dye[y * W + x + 1] != c) diff++;
            if (y + 1 < H && dye[(y + 1) * W + x] >= 0 && dye[(y + 1) * W + x] != c) diff++;
            boolean mate = false;
            for (int dy = -1; dy <= 1 && !mate; dy++) for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx, ny = y + dy;
                if ((dx != 0 || dy != 0) && nx >= 0 && ny >= 0 && nx < W && ny < H && dye[ny * W + nx] == c) { mate = true; break; }
            }
            if (mate) withMate++;
        }
        double t = diff / (double) n;
        double mateFactor = Math.min(1.0, withMate / (double) n / 0.8);
        mateFactor *= mateFactor;
        double noiseFactor = t <= 0.4 ? 1.0 : Math.max(0.05, 1.0 - (t - 0.4) / 0.5);
        double score = Math.min(1.0, coverage / 0.6) * 22 + Math.min(5, colors) * 4 + shade * 7 + 10;
        if (colors <= 1 && shade == 0) score = Math.min(score, 22); // 単色ベタ塗りは頭打ち
        int q = (int) Math.round(score * 0.9 * noiseFactor * mateFactor);
        return Math.max(0, Math.min(MAX_LOCAL_QUALITY, q));
    }

    // ---------- 色 → 属性 ----------
    static EffectType effectFor(int color, ItemKind kind) {
        boolean offense = kind == ItemKind.MELEE || kind == ItemKind.RANGED || kind == ItemKind.THROWABLE;
        return switch (color) {
            case Palette.RED, Palette.ORANGE -> EffectType.FIRE;
            case Palette.LIGHT_BLUE, Palette.CYAN -> EffectType.FREEZE;
            case Palette.LIME, Palette.GREEN -> EffectType.POISON;
            case Palette.YELLOW -> EffectType.LIGHTNING;
            case Palette.PINK -> offense ? EffectType.LIFESTEAL : EffectType.HEAL;
            case Palette.MAGENTA -> offense ? EffectType.LIFESTEAL : EffectType.REGEN;
            case Palette.WHITE -> EffectType.GLOW;
            case Palette.PURPLE -> EffectType.LEVITATE;
            case Palette.BLUE -> EffectType.WATER_BREATHING;
            case Palette.BLACK -> EffectType.EXPLOSION;
            case Palette.BROWN, Palette.GRAY, Palette.LIGHT_GRAY ->
                    kind == ItemKind.TOOL ? EffectType.MINING : EffectType.RESISTANCE;
            default -> EffectType.LUCK;
        };
    }

    // ---------- 形 ----------
    private static ItemKind decideKind(Shape s) {
        // 0. 細い弧（弓）→ RANGED
        if (s.looksBow()) return ItemKind.RANGED;
        // 1. 細長い棒（斜めでも縦横でも）→ MELEE
        if (s.elongation >= 2.5 && s.thickness <= 5 && s.n >= 8) return ItemKind.MELEE;
        // 2. 筒＋持ち手（横長のバーの下に、端寄りの小さな持ち手）→ RANGED
        if (s.looksRanged()) return ItemKind.RANGED;
        // 3. T字/L字で先が太い → TOOL
        if (s.looksTool()) return ItemKind.TOOL;
        // 4. 穴あき → CHARM
        if (s.hasHole) return ItemKind.CHARM;
        // 5. 丸く詰まっている → FOOD
        if (s.roundish()) return ItemKind.FOOD;
        // 6. 板状で大きい → SHIELD
        if (s.w >= 12 && s.h >= 12 && (s.fill >= 0.6 || s.n >= 360)) return ItemKind.SHIELD;
        // 7. 小さい → THROWABLE
        if (s.n <= 96) return ItemKind.THROWABLE;
        return ItemKind.CHARM;
    }

    private static final class Shape {
        final boolean[][] on = new boolean[N][N]; // [y][x]
        int n, minX = N, minY = N, maxX = -1, maxY = -1, w, h;
        double fill, elongation, thickness, theta, length, cx0, cy0;
        boolean hasHole;
        int[] rows, cols; // bbox 内の行・列ごとの画素数

        Shape(Drawing d) {
            for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) if (d.get(x, y) >= 0) {
                on[y][x] = true; n++;
                minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            }
            if (n == 0) return;
            w = maxX - minX + 1; h = maxY - minY + 1;
            fill = n / (double) (w * h);
            rows = new int[h]; cols = new int[w];
            for (int y = minY; y <= maxY; y++) for (int x = minX; x <= maxX; x++) if (on[y][x]) { rows[y - minY]++; cols[x - minX]++; }
            moments();
            hole();
        }

        void moments() {
            double cx = 0, cy = 0;
            for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) if (on[y][x]) { cx += x; cy += y; }
            cx /= n; cy /= n;
            double xx = 1 / 12.0, yy = 1 / 12.0, xy = 0; // 画素の大きさ分
            for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) if (on[y][x]) {
                xx += (x - cx) * (x - cx) / n; yy += (y - cy) * (y - cy) / n; xy += (x - cx) * (y - cy) / n;
            }
            double tr = xx + yy, det = xx * yy - xy * xy;
            double disc = Math.sqrt(Math.max(0, tr * tr / 4 - det));
            double l1 = tr / 2 + disc, l2 = Math.max(1e-6, tr / 2 - disc);
            elongation = Math.sqrt(l1 / l2);
            theta = 0.5 * Math.atan2(2 * xy, xx - yy);
            length = Math.sqrt(12 * l1);
            cx0 = cx; cy0 = cy;
            thickness = n / Math.sqrt(12 * l1);
        }

        void hole() {
            // bbox の外側1マスを含めて 4 近傍で外から塗りつぶし、届かない空白＝穴
            boolean[][] seen = new boolean[N + 2][N + 2];
            int[] q = new int[(N + 2) * (N + 2)]; int qh = 0, qt = 0;
            int x0 = minX - 1, y0 = minY - 1, x1 = maxX + 1, y1 = maxY + 1;
            q[qt++] = (y0 + 1) * (N + 2) + (x0 + 1); seen[y0 + 1][x0 + 1] = true;
            int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
            while (qh < qt) {
                int cur = q[qh++]; int cx = cur % (N + 2) - 1, cy = cur / (N + 2) - 1;
                for (int k = 0; k < 4; k++) {
                    int nx = cx + dx[k], ny = cy + dy[k];
                    if (nx < x0 || ny < y0 || nx > x1 || ny > y1) continue;
                    if (seen[ny + 1][nx + 1]) continue;
                    if (nx >= 0 && ny >= 0 && nx < N && ny < N && on[ny][nx]) continue;
                    seen[ny + 1][nx + 1] = true; q[qt++] = (ny + 1) * (N + 2) + (nx + 1);
                }
            }
            for (int y = minY; y <= maxY; y++) for (int x = minX; x <= maxX; x++)
                if (!on[y][x] && !seen[y + 1][x + 1]) hasHole = true;
        }

        boolean roundish() {
            double aspect = w / (double) h;
            if (w < 8 || h < 8 || aspect < 0.7 || aspect > 1.43 || fill < 0.45 || fill > 0.95) return false;
            return !on[minY][minX] && !on[minY][maxX] && !on[maxY][minX] && !on[maxY][maxX];
        }

        boolean looksRanged() {
            if (h < 6 || w < 12 || w < 1.3 * h) return false;
            int half = h / 2; // 上 half 行が筒、残りが持ち手
            if (half < 1) return false;
            int top = 0, bot = 0; double botX = 0;
            for (int y = minY; y <= maxY; y++) for (int x = minX; x <= maxX; x++) if (on[y][x]) {
                if (y - minY < h - half) top++; else { bot++; botX += x - minX; }
            }
            if (bot == 0 || top < 0.6 * n) return false;
            int topMinX = N, topMaxX = -1;
            for (int y = minY; y < minY + (h - half); y++) for (int x = minX; x <= maxX; x++) if (on[y][x]) {
                topMinX = Math.min(topMinX, x); topMaxX = Math.max(topMaxX, x);
            }
            if (topMaxX - topMinX + 1 < 0.8 * w) return false;
            double rel = (botX / bot + 0.5) / w; // 0..1
            return Math.abs(rel - 0.5) >= 0.2;
        }

        /** 重心からの距離がほぼ一定＝円の輪郭。弓（弧＋弦）とは区別する。 */
        private boolean ringLike() {
            double[] r = new double[n]; int k = 0; double m = 0;
            for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) if (on[y][x]) { r[k] = Math.hypot(x - cx0, y - cy0); m += r[k++]; }
            m /= n;
            double var = 0;
            for (double v : r) var += (v - m) * (v - m);
            return m > 0 && Math.sqrt(var / n) / m < 0.14;
        }

        boolean looksBow() {
            if (n < 20 || elongation < (hasHole ? 1.15 : 1.4) || thickness > (hasHole ? 7 : 5) || length < 14) return false;
            if (ringLike()) return false;
            double ux = Math.cos(theta), uy = Math.sin(theta);
            double umin = 1e9, umax = -1e9;
            double[] u = new double[n], v = new double[n];
            int k = 0;
            for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) if (on[y][x]) {
                double dx = x - cx0, dy = y - cy0;
                u[k] = dx * ux + dy * uy; v[k] = -dx * uy + dy * ux;
                umin = Math.min(umin, u[k]); umax = Math.max(umax, u[k]); k++;
            }
            double range = umax - umin + 1, ev = 0; int ec = 0;
            for (int i = 0; i < n; i++) if (u[i] - umin < 0.15 * range || umax - u[i] < 0.15 * range) { ev += v[i]; ec++; }
            if (ec == 0) return false;
            ev /= ec;
            double dev = 0, mid = (umin + umax) / 2;
            for (int i = 0; i < n; i++) if (Math.abs(u[i] - mid) <= 0.2 * range) dev = Math.max(dev, Math.abs(v[i] - ev));
            return dev >= 0.15 * range;
        }

        boolean looksTool() {
            if (n < 20) return false;
            return headTail(rows, w, true) || headTail(cols, h, false);
        }

        /** 片側の三分の一が太い（画素が横幅の6割以上）か、広く張っていて（範囲が7割5分以上、弧状の頭も含む）、反対側が細い。 */
        private boolean headTail(int[] p, int cross, boolean byRow) {
            int len = p.length;
            if (len < 8 || cross < 8 || fill >= 0.6) return false;
            int third = Math.max(1, len / 3);
            double a = 0, b = 0;
            for (int i = 0; i < third; i++) { a += p[i]; b += p[len - 1 - i]; }
            a /= third; b /= third;
            double head = Math.max(a, b), tail = Math.min(a, b);
            if (head >= 0.6 * cross && tail <= 0.4 * cross && head >= 2 * tail) return true;
            int e0 = extent(byRow, 0, third), e1 = extent(byRow, len - third, len);
            int hi = Math.max(e0, e1), lo = Math.min(e0, e1);
            return hi >= 0.75 * cross && lo <= 0.35 * cross && tail <= 0.4 * cross;
        }

        /** 行(列) [from,to) の画素が張る範囲（交差方向の最大−最小+1）。 */
        private int extent(boolean byRow, int from, int to) {
            int lo = N, hi = -1;
            for (int i = from; i < to; i++) {
                if (byRow) { int y = minY + i; for (int x = minX; x <= maxX; x++) if (on[y][x]) { lo = Math.min(lo, x); hi = Math.max(hi, x); } }
                else { int x = minX + i; for (int y = minY; y <= maxY; y++) if (on[y][x]) { lo = Math.min(lo, y); hi = Math.max(hi, y); } }
            }
            return hi < lo ? 0 : hi - lo + 1;
        }
    }

    // ---------- 名前・説明 ----------
    /** 属性語は必ず「〜の」（または「〜な」）で終わる形に統一する（助詞の重複や語尾の不整合を避ける）。 */
    private static final String[][] MODS = new String[EffectType.values().length][];
    static {
        put(EffectType.FIRE, "灼熱の", "炎の", "火の");
        put(EffectType.FREEZE, "氷結の", "氷の", "凍結の");
        put(EffectType.POISON, "猛毒の", "毒の", "蝕みの");
        put(EffectType.LIGHTNING, "雷鳴の", "雷の", "稲妻の");
        put(EffectType.KNOCKBACK, "豪快な", "剛力の", "衝撃の");
        put(EffectType.LIFESTEAL, "吸血の", "血染めの", "紅の");
        put(EffectType.HEAL, "癒しの", "命の", "慈愛の");
        put(EffectType.SPEED, "疾風の", "風の", "俊足の");
        put(EffectType.JUMP, "跳躍の", "跳ね馬の", "飛翔の");
        put(EffectType.NIGHT_VISION, "暗視の", "夜の", "月夜の");
        put(EffectType.EXPLOSION, "爆裂の", "爆炎の", "轟音の");
        put(EffectType.WATER_BREATHING, "水底の", "水の", "海の");
        put(EffectType.GLOW, "輝きの", "光の", "星明りの");
        put(EffectType.LEVITATE, "浮遊の", "空の", "雲の");
        put(EffectType.MINING, "掘削の", "鉱山の", "岩砕きの");
        put(EffectType.LUCK, "幸運の", "福の", "四つ葉の");
        put(EffectType.REGEN, "再生の", "生命の", "若返りの");
        put(EffectType.RESISTANCE, "頑丈な", "鉄壁の", "鉄の");
    }
    private static void put(EffectType t, String... w) { MODS[t.ordinal()] = w; }

    /** 全ての属性語（テスト用）。 */
    static String[] modifiers(EffectType t) { return MODS[t.ordinal()].clone(); }

    /** 種類ごとの形の語。弓は専用、FOOD・THROWABLE は見た目の色で選ぶ。color は最も多い色（なければ -1）。 */
    static String[] shapeWords(ItemKind k, boolean bow, int color) {
        return switch (k) {
            case MELEE -> new String[]{"剣", "刀", "槍", "ナイフ"};
            case TOOL -> new String[]{"つるはし", "斧", "ハンマー", "シャベル"};
            case RANGED -> bow ? new String[]{"弓", "長弓"} : new String[]{"銃", "杖", "大筒"};
            case THROWABLE -> switch (color) {
                case Palette.GRAY, Palette.LIGHT_GRAY, Palette.BROWN -> new String[]{"小石", "石つぶて"};
                case Palette.BLACK -> new String[]{"爆弾", "鉄球"};
                default -> new String[]{"手裏剣", "ダーツ", "玉"};
            };
            case FOOD -> switch (color) {
                case Palette.RED -> new String[]{"りんご", "いちご", "ステーキ"};
                case Palette.ORANGE -> new String[]{"みかん", "にんじん", "パン"};
                case Palette.YELLOW -> new String[]{"バナナ", "チーズ", "ケーキ"};
                case Palette.LIME, Palette.GREEN -> new String[]{"青りんご", "メロン", "サラダ"};
                case Palette.PINK, Palette.MAGENTA -> new String[]{"もも", "ケーキ", "ベリー"};
                case Palette.WHITE -> new String[]{"おにぎり", "ミルク", "ケーキ"};
                case Palette.BROWN -> new String[]{"パン", "クッキー", "ステーキ"};
                case Palette.BLUE, Palette.PURPLE -> new String[]{"ぶどう", "ベリー", "ゼリー"};
                case Palette.LIGHT_BLUE, Palette.CYAN -> new String[]{"ゼリー", "ソーダ", "ベリー"};
                default -> new String[]{"干し肉", "黒パン", "おにぎり"};
            };
            case CHARM -> new String[]{"お守り", "指輪", "宝珠"};
            case SHIELD -> new String[]{"盾", "大盾", "丸盾"};
            case ARMOR -> new String[]{"防具"};
            case PET -> new String[]{"相棒", "ちびすけ", "なかま"};
        };
    }

    /** 名前の全組合せ（テスト用）。 */
    static List<String> allNames() {
        List<String> out = new ArrayList<>();
        for (ItemKind k : ItemKind.values())
            for (boolean bow : new boolean[]{false, true}) {
                if (bow && k != ItemKind.RANGED) continue;
                for (int c = -1; c < 16; c++) for (String sh : shapeWords(k, bow, c)) {
                    out.add("素朴な" + sh); out.add("ただの" + sh);
                    for (EffectType t : EffectType.values()) {
                        for (String m : MODS[t.ordinal()]) out.add(m + sh);
                        if (t == EffectType.POISON && k == ItemKind.FOOD) out.add("毒" + sh);
                    }
                }
            }
        for (ArmorSlot sl : ArmorSlot.values())
            for (String sh : armorWords(sl)) {
                out.add("素朴な" + sh); out.add("ただの" + sh);
                for (EffectType t : EffectType.values()) for (String m : MODS[t.ordinal()]) out.add(m + sh);
            }
        return out;
    }

    private static String makeName(ItemKind kind, EffectType primary, boolean bow, int color, Random rnd) {
        String[] shapes = shapeWords(kind, bow, color);
        String shape = shapes[rnd.nextInt(shapes.length)];
        int pattern = rnd.nextInt(3);
        if (primary == null) return pattern == 0 ? "素朴な" + shape : "ただの" + shape;
        String[] m = MODS[primary.ordinal()];
        if (primary == EffectType.POISON && kind == ItemKind.FOOD && pattern == 2) return "毒" + shape; // 毒りんご
        return m[rnd.nextInt(m.length)] + shape;
    }

    private static String effectPhrase(EffectType t) {
        return switch (t) {
            case FIRE -> "炎をまとい";
            case FREEZE -> "冷気を帯び";
            case POISON -> "毒を秘め";
            case LIGHTNING -> "雷を宿し";
            case KNOCKBACK -> "強く弾き";
            case LIFESTEAL -> "生き血を吸い";
            case HEAL -> "傷を癒し";
            case SPEED -> "風のように速く";
            case JUMP -> "足を軽くし";
            case NIGHT_VISION -> "闇を見通し";
            case EXPLOSION -> "爆ぜる力を持ち";
            case WATER_BREATHING -> "水の中でも息ができ";
            case GLOW -> "ほのかに光り";
            case LEVITATE -> "体を浮かせ";
            case MINING -> "岩を掘りやすく";
            case LUCK -> "幸運を呼び";
            case REGEN -> "体力を回復し";
            case RESISTANCE -> "頑丈で";
        };
    }

    private static String kindPhrase(ItemKind k) {
        return switch (k) {
            case MELEE -> "敵を斬る武器";
            case TOOL -> "掘るための道具";
            case RANGED -> "弾を撃ち出す武器";
            case THROWABLE -> "投げて使う品";
            case FOOD -> "食べられる品";
            case CHARM -> "持つと力が湧くお守り";
            case SHIELD -> "身を守る盾";
            case ARMOR -> "身にまとう防具";
            case PET -> "そばにいてくれる相棒";
        };
    }

    private static String makeDesc(ItemKind kind, List<Effect> effects) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(2, effects.size()); i++) b.append(effectPhrase(effects.get(i).type()));
        if (b.length() == 0) b.append("素朴な味わいの");
        b.append(kindPhrase(kind)).append("。");
        String s = b.toString();
        return s.codePointCount(0, s.length()) > ItemSpec.DESC_MAX ? s.substring(0, s.offsetByCodePoints(0, ItemSpec.DESC_MAX)) : s;
    }
}
