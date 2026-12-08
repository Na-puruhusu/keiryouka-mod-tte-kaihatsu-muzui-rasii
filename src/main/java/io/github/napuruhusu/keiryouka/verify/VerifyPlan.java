package io.github.napuruhusu.keiryouka.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * 検証でどのチャンクを生成して比べるかを決める。Minecraft には依存しない。
 *
 * <p>同じ種値（シード）からは、いつも同じ並びが出る。パッチ（正方形のチャンクのかたまり）は
 * 次の条件で散らす。
 * <ul>
 *   <li>世界の原点から離す。スポーン付近は常に読み込まれて動いているので、生成だけを見たいときに邪魔になる。</li>
 *   <li>パッチ同士も離す。ある地形だけを作った後で、隣の地形生成が前のパッチに触らないようにするため。</li>
 * </ul>
 */
public final class VerifyPlan {
    /** 地形まで（生物の群れや地物の配置より前）を比べる対象。 */
    public static final char TERRAIN = 'T';
    /** 完成状態（FULL）まで作って比べる対象。 */
    public static final char FULL = 'F';

    /** 原点からパッチまでの最小の距離（チャンク）。 */
    static final int ORIGIN_MARGIN = 48;
    /** パッチ同士の最小の間隔（チャンク）。 */
    static final int PATCH_MARGIN = 24;

    /** 1チャンクぶんの検証対象。 */
    public record Target(char stage, int cx, int cz) {
    }

    private VerifyPlan() {
    }

    /**
     * @param seed          ワールドのシード
     * @param terrainPatches 地形だけを比べるパッチの数
     * @param terrainSize   そのパッチの1辺（チャンク）
     * @param fullPatches   完成状態まで作るパッチの数
     * @param fullSize      そのパッチの1辺（チャンク）
     * @param range         パッチを置く範囲（原点から ±range チャンク）
     */
    public static List<Target> plan(long seed, int terrainPatches, int terrainSize,
                                    int fullPatches, int fullSize, int range) {
        SplittableRandom random = new SplittableRandom(seed * 0x9E3779B97F4A7C15L + 0x2545F4914F6CDD1DL);
        List<int[]> placed = new ArrayList<>();
        List<Target> targets = new ArrayList<>();
        place(random, placed, targets, TERRAIN, terrainPatches, terrainSize, range);
        place(random, placed, targets, FULL, fullPatches, fullSize, range);
        return targets;
    }

    private static void place(SplittableRandom random, List<int[]> placed, List<Target> targets,
                              char stage, int count, int size, int range) {
        if (count <= 0 || size <= 0) {
            return;
        }
        if (range <= ORIGIN_MARGIN + size) {
            throw new IllegalArgumentException("range is too small: " + range);
        }
        for (int i = 0; i < count; i++) {
            boolean done = false;
            for (int attempt = 0; attempt < 10_000 && !done; attempt++) {
                int x0 = random.nextInt(-range, range - size);
                int z0 = random.nextInt(-range, range - size);
                if (!farFromOrigin(x0, z0, size) || !farFromOthers(placed, x0, z0, size)) {
                    continue;
                }
                placed.add(new int[] {x0, z0, size});
                for (int dz = 0; dz < size; dz++) {
                    for (int dx = 0; dx < size; dx++) {
                        targets.add(new Target(stage, x0 + dx, z0 + dz));
                    }
                }
                done = true;
            }
            if (!done) {
                throw new IllegalStateException("could not place patch " + i + " of stage " + stage);
            }
        }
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
