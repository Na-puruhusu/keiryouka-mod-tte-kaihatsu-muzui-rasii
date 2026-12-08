package io.github.napuruhusu.keiryouka.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * 検証でどのチャンクを、どの順で生成して比べるかを決める。Minecraft には依存しない。
 *
 * <p>同じ種値（シード）からは、いつも同じ並びが出る。パッチ（正方形のチャンクのかたまり）は
 * 次の条件で散らす。
 * <ul>
 *   <li>世界の原点から離す。スポーン付近は常に読み込まれて動いているので、生成だけを見たいときに邪魔になる。</li>
 *   <li>パッチ同士も離す。あるパッチの生成が、別のパッチに触らないようにするため。</li>
 * </ul>
 *
 * <p>比べる対象は2種類ある。
 * <ul>
 *   <li>{@link #TERRAIN}: 地形・表面・洞窟の掘り込みまで。周りの生成順に影響されない。</li>
 *   <li>{@link #FEATURES}: 木や鉱石などの地物まで。地物は隣のチャンクにはみ出して置かれるので、
 *       生成の順が違うと結果が変わりうる。そこで順を固定する。パッチの外側に1周ぶん余分に（{@link #PREPARE}）、
 *       行ごとに1チャンクずつ地物まで作ってから、内側のチャンクだけを指紋にする。
 *       内側のチャンクに地物を書き込めるのは、そのチャンクと周囲8つだけなので、これで内側は確定する。</li>
 * </ul>
 */
public final class VerifyPlan {
    /** 地形まで（CARVERS）作って、指紋を取る。 */
    public static final char TERRAIN = 'T';
    /** 地物まで（FEATURES）作るだけで、指紋は取らない。パッチの外側の1周ぶんと、内側の下ごしらえ。 */
    public static final char PREPARE = 'P';
    /** 地物まで（FEATURES）作って、指紋を取る。パッチの内側。 */
    public static final char FEATURES = 'F';

    /** 原点からパッチまでの最小の距離（チャンク）。 */
    static final int ORIGIN_MARGIN = 48;
    /** パッチ同士の最小の間隔（チャンク）。 */
    static final int PATCH_MARGIN = 24;

    /** 1チャンクぶんの検証対象。 */
    public record Target(char stage, int cx, int cz) {
        /** 指紋を取る対象か。 */
        public boolean hashed() {
            return stage != PREPARE;
        }
    }

    private VerifyPlan() {
    }

    /**
     * @param seed            ワールドのシード
     * @param terrainPatches  地形だけを比べるパッチの数
     * @param terrainSize     そのパッチの1辺（チャンク）
     * @param featuresPatches 地物まで比べるパッチの数
     * @param featuresSize    そのパッチの内側の1辺（チャンク）。外側に1周ぶん余分に作る
     * @param range           パッチを置く範囲（原点から ±range チャンク）
     * @return 先に地形のパッチをすべて、そのあと地物のパッチを1つずつ（下ごしらえ→指紋の順）
     */
    public static List<Target> plan(long seed, int terrainPatches, int terrainSize,
                                    int featuresPatches, int featuresSize, int range) {
        SplittableRandom random = new SplittableRandom(seed * 0x9E3779B97F4A7C15L + 0x2545F4914F6CDD1DL);
        List<int[]> placed = new ArrayList<>();
        List<Target> targets = new ArrayList<>();

        for (int i = 0; i < Math.max(0, terrainPatches); i++) {
            int[] box = place(random, placed, terrainSize, range);
            for (int dz = 0; dz < terrainSize; dz++) {
                for (int dx = 0; dx < terrainSize; dx++) {
                    targets.add(new Target(TERRAIN, box[0] + dx, box[1] + dz));
                }
            }
        }

        // 地物のパッチは、内側に外側1周ぶんを足した箱で場所を取る。
        int outer = featuresSize + 2;
        for (int i = 0; i < Math.max(0, featuresPatches); i++) {
            int[] box = place(random, placed, outer, range);
            for (int dz = 0; dz < outer; dz++) {
                for (int dx = 0; dx < outer; dx++) {
                    targets.add(new Target(PREPARE, box[0] + dx, box[1] + dz));
                }
            }
            for (int dz = 1; dz <= featuresSize; dz++) {
                for (int dx = 1; dx <= featuresSize; dx++) {
                    targets.add(new Target(FEATURES, box[0] + dx, box[1] + dz));
                }
            }
        }
        return targets;
    }

    /** 条件を満たす場所を探して、箱（x0, z0, size）を置く。 */
    private static int[] place(SplittableRandom random, List<int[]> placed, int size, int range) {
        if (size <= 0) {
            throw new IllegalArgumentException("size must be positive: " + size);
        }
        if (range <= ORIGIN_MARGIN + size) {
            throw new IllegalArgumentException("range is too small: " + range);
        }
        for (int attempt = 0; attempt < 10_000; attempt++) {
            int x0 = random.nextInt(-range, range - size);
            int z0 = random.nextInt(-range, range - size);
            if (farFromOrigin(x0, z0, size) && farFromOthers(placed, x0, z0, size)) {
                int[] box = {x0, z0, size};
                placed.add(box);
                return box;
            }
        }
        throw new IllegalStateException("could not place a patch of size " + size);
    }

    private static boolean farFromOrigin(int x0, int z0, int size) {
        // パッチの箱 [x0, x0+size) × [z0, z0+size) が、原点の箱 [-M, M] に ORIGIN_MARGIN 以上近づかない。
        return separated(x0, z0, size, -ORIGIN_MARGIN, -ORIGIN_MARGIN, 2 * ORIGIN_MARGIN + 1, 0);
    }

    private static boolean farFromOthers(List<int[]> placed, int x0, int z0, int size) {
        for (int[] other : placed) {
            if (!separated(x0, z0, size, other[0], other[1], other[2], PATCH_MARGIN)) {
                return false;
            }
        }
        return true;
    }

    /** 2つの正方形の間が margin 以上空いているか。 */
    private static boolean separated(int ax, int az, int asize, int bx, int bz, int bsize, int margin) {
        boolean apartX = ax + asize + margin <= bx || bx + bsize + margin <= ax;
        boolean apartZ = az + asize + margin <= bz || bz + bsize + margin <= az;
        return apartX || apartZ;
    }
}
