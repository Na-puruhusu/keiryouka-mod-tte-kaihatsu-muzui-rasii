package io.github.napuruhusu.keiryouka.core;

import java.util.Random;

/**
 * 区間評価（{@link DensityProgram}）が「本当の値を必ず含む」ことを確かめる。JUnit は使わず、{@code java} だけで動かす。
 *
 * <p>ランダムな式とランダムな角点の値を作り、Minecraft と同じ補間（lerp3）で作ったセル内の各点の値を、
 * 点ごとに計算して、区間の中に入っていることを全ノードについて調べる。
 */
public final class DensityProgramTest {
    private static int checks;

    public static void main(String[] args) {
        vanillaShape();
        edgeCases();
        randomSoundness(1L, 3000);
        randomSoundness(2L, 3000);
        randomSoundness(3L, 3000);
        System.out.println("DensityProgramTest ok (" + checks + " checks)");
    }

    // ---- バニラのオーバーワールドの最終密度と同じ形 ----

    /** min(squeeze(0.64 * 主補間器), 麺の洞窟) の形。補間器: 0=主, 1=麺の切替, 2=太さ, 3=尾根A, 4=尾根B。 */
    private static DensityProgram vanillaLike(int[] rootOut) {
        DensityProgram.Builder b = DensityProgram.builder();
        int main = b.corners(0);
        int sq = b.squeeze(b.mulConst(main, 0.64));
        int toggle = b.corners(1);
        int thickness = b.corners(2);
        int ridgeA = b.abs(b.corners(3));
        int ridgeB = b.abs(b.corners(4));
        int ridged = b.mulConst(b.max(ridgeA, ridgeB, 1.5), 1.5);
        int inner = b.add(thickness, ridged);
        int noodle = b.rangeChoice(toggle, -1000000.0, 0.0, b.constant(64.0), inner);
        rootOut[0] = b.min(sq, noodle, -0.1);
        return b.build();
    }

    private static void vanillaShape() {
        int[] root = new int[1];
        DensityProgram p = vanillaLike(root);
        DensityProgram.Evaluator ev = p.evaluator();
        double[] lo = new double[5];
        double[] hi = new double[5];

        // 地面: 主が全部正、麺は切替が全部負（麺なし）
        set(lo, hi, 0, 1.0, 2.0);
        set(lo, hi, 1, -0.5, -0.1);
        set(lo, hi, 2, -0.1, -0.05);
        set(lo, hi, 3, -1, 1);
        set(lo, hi, 4, -1, 1);
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(root[0]) > 0.0, "solid: lower bound must be positive, got " + ev.lo(root[0]));

        // 空気: 主が全部負。麺が何であっても空気
        set(lo, hi, 0, -2.0, -1.0);
        set(lo, hi, 1, 0.2, 0.9); // 麺の切替あり
        ev.evaluate(lo, hi, 0, 7);
        check(ev.hi(root[0]) < 0.0, "air: upper bound must be negative, got " + ev.hi(root[0]));

        // 地表: 主が正負をまたぐ
        set(lo, hi, 0, -0.5, 0.5);
        set(lo, hi, 1, -0.5, -0.1);
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(root[0]) < 0.0 && ev.hi(root[0]) > 0.0, "surface: must straddle zero");

        // 地面だが、麺の切替が正で、尾根が0に近い: 麺で穴が開きうる
        set(lo, hi, 0, 1.0, 2.0);
        set(lo, hi, 1, 0.1, 0.3);
        set(lo, hi, 2, -0.1, -0.05);
        set(lo, hi, 3, -0.02, 0.02);
        set(lo, hi, 4, -0.02, 0.02);
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(root[0]) < 0.0, "noodle may carve: lower bound must be negative");

        // 地面で、麺の切替が正でも、尾根Aが0から十分離れている: 穴は開かない
        set(lo, hi, 3, 0.25, 0.4);
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(root[0]) > 0.0, "noodle ridges far from zero: still solid, got " + ev.lo(root[0]));
    }

    private static void set(double[] lo, double[] hi, int i, double l, double h) {
        lo[i] = l;
        hi[i] = h;
    }

    // ---- 端の場合 ----

    private static void edgeCases() {
        DensityProgram.Builder b = DensityProgram.builder();
        int x = b.corners(0);
        int zero = b.constant(0.0);
        int m = b.mul(zero, x);
        int unknown = b.bounds(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
        int mu = b.mul(x, unknown);
        int sum = b.add(unknown, b.constant(1.0));
        int rc = b.rangeChoice(x, 0.0, 1.0, b.constant(5.0), b.constant(-5.0));
        DensityProgram p = b.build();
        DensityProgram.Evaluator ev = p.evaluator();
        double[] lo = {0.5};
        double[] hi = {0.7};
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(m) == 0.0 && ev.hi(m) == 0.0, "0 * anything is 0");
        check(ev.lo(mu) == Double.NEGATIVE_INFINITY && ev.hi(mu) == Double.POSITIVE_INFINITY, "x * unbounded is unbounded");
        check(ev.lo(sum) == Double.NEGATIVE_INFINITY, "unbounded + 1 is unbounded");
        check(ev.lo(rc) == 5.0 && ev.hi(rc) == 5.0, "input inside the range picks whenIn");
        // 範囲の境目: 0.0 は含み、1.0 は含まない
        lo[0] = 1.0;
        hi[0] = 2.0;
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(rc) == -5.0 && ev.hi(rc) == -5.0, "input at the exclusive upper bound picks whenOut");
        lo[0] = 0.0;
        hi[0] = 0.0;
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(rc) == 5.0 && ev.hi(rc) == 5.0, "input at the inclusive lower bound picks whenIn");
        lo[0] = 0.9;
        hi[0] = 1.1;
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(rc) == -5.0 && ev.hi(rc) == 5.0, "straddling picks both");
        // 上端がちょうど範囲の上限（含まない）に触れる区間は、範囲の外の点も含む
        lo[0] = 0.5;
        hi[0] = 1.0;
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(rc) == -5.0 && ev.hi(rc) == 5.0, "interval touching the exclusive upper bound picks both");
        tightness();
    }

    /** 区間が広すぎないこと（空気・地面の見分けがつく範囲で、きつく評価できていること）。 */
    private static void tightness() {
        DensityProgram.Builder b = DensityProgram.builder();
        int x = b.corners(0);
        int neg = b.mulConst(x, -2.0);
        int half = b.halfNegative(x);
        int quarter = b.quarterNegative(x);
        int shifted = b.addConst(x, 3.0);
        DensityProgram p = b.build();
        DensityProgram.Evaluator ev = p.evaluator();
        double[] lo = {-4.0};
        double[] hi = {2.0};
        ev.evaluate(lo, hi, 0, 7);
        check(ev.lo(neg) == -4.0 && ev.hi(neg) == 8.0, "x * -2 over [-4,2] is [-4,8]");
        check(ev.lo(half) == -2.0 && ev.hi(half) == 2.0, "halfNegative over [-4,2] is [-2,2]");
        check(ev.lo(quarter) == -1.0 && ev.hi(quarter) == 2.0, "quarterNegative over [-4,2] is [-1,2]");
        check(ev.lo(shifted) == -1.0 && ev.hi(shifted) == 5.0, "x + 3 over [-4,2] is [-1,5]");
    }

    // ---- ランダムな式で、区間が本当の値を含むか ----

    private static void randomSoundness(long seed, int programs) {
        Random rnd = new Random(seed);
        for (int n = 0; n < programs; n++) {
            int interpolators = 1 + rnd.nextInt(5);
            DensityProgram.Builder b = DensityProgram.builder();
            int nodes = 4 + rnd.nextInt(36);
            int[] ids = new int[nodes];
            for (int i = 0; i < nodes; i++) {
                ids[i] = randomNode(rnd, b, ids, i, interpolators);
            }
            DensityProgram p = b.build();
            DensityProgram.Evaluator ev = p.evaluator();
            double[] scratch = new double[p.size()];

            for (int cell = 0; cell < 12; cell++) {
                double[][] corners = new double[interpolators][8];
                double[] lo = new double[interpolators];
                double[] hi = new double[interpolators];
                for (int k = 0; k < interpolators; k++) {
                    double scale = new double[]{0.02, 0.2, 1.0, 5.0, 100.0}[rnd.nextInt(5)];
                    double offset = rnd.nextInt(4) == 0 ? 0.0 : rnd.nextGaussian() * scale;
                    lo[k] = Double.POSITIVE_INFINITY;
                    hi[k] = Double.NEGATIVE_INFINITY;
                    for (int c = 0; c < 8; c++) {
                        double v = offset + rnd.nextGaussian() * scale * (rnd.nextBoolean() ? 1.0 : 0.1);
                        corners[k][c] = v;
                        lo[k] = Math.min(lo[k], v);
                        hi[k] = Math.max(hi[k], v);
                    }
                }
                int y0 = -64 + 8 * rnd.nextInt(48);
                ev.evaluate(lo, hi, y0, y0 + 7);

                double[] interpolated = new double[interpolators];
                for (int ix = 0; ix < 4; ix++) {
                    for (int iy = 0; iy < 8; iy++) {
                        for (int iz = 0; iz < 4; iz++) {
                            double fx = ix / 4.0;
                            double fy = iy / 8.0;
                            double fz = iz / 4.0;
                            for (int k = 0; k < interpolators; k++) {
                                double[] c = corners[k];
                                interpolated[k] = lerp3(fx, fy, fz, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7]);
                            }
                            p.point(interpolated, y0 + iy, scratch);
                            for (int i = 0; i < p.size(); i++) {
                                double v = scratch[i];
                                if (v != v) {
                                    continue; // 点の値が数にならない（無限大どうしの演算）は、比べようがない
                                }
                                double l = ev.lo(i);
                                double h = ev.hi(i);
                                double tol = 1e-9 * (1.0 + Math.abs(finite(l)) + Math.abs(finite(h)));
                                if (!(v >= l - tol && v <= h + tol)) {
                                    throw new AssertionError("unsound at node " + i + " (op " + describeOp(p, i) + "): value " + v
                                            + " not in [" + l + ", " + h + "], program " + n + " seed " + seed + " cell " + cell);
                                }
                                checks++;
                            }
                        }
                    }
                }
            }
        }
    }

    private static double finite(double x) {
        return Double.isInfinite(x) ? 0.0 : x;
    }

    private static String describeOp(DensityProgram p, int node) {
        return "#" + node;
    }

    /** Minecraft の {@code Mth.lerp3} と同じ順序の補間（添字は x, y, z の順に 0/1）。 */
    static double lerp3(double dx, double dy, double dz, double c000, double c100, double c010, double c110,
                        double c001, double c101, double c011, double c111) {
        return DensityProgram.lerp(dz,
                lerp2(dx, dy, c000, c100, c010, c110),
                lerp2(dx, dy, c001, c101, c011, c111));
    }

    private static double lerp2(double dx, double dy, double c00, double c10, double c01, double c11) {
        return DensityProgram.lerp(dy,
                DensityProgram.lerp(dx, c00, c10),
                DensityProgram.lerp(dx, c01, c11));
    }

    private static int randomNode(Random rnd, DensityProgram.Builder b, int[] ids, int count, int interpolators) {
        // 最初のいくつかは葉にする
        int kind = count < 3 ? rnd.nextInt(3) : rnd.nextInt(17);
        switch (kind) {
            case 0:
                return b.constant(randomConstant(rnd));
            case 1:
                return b.corners(rnd.nextInt(interpolators));
            case 2: {
                double from = -64 + rnd.nextInt(300);
                double to = from + (rnd.nextBoolean() ? 1 : -1) * (1 + rnd.nextInt(200));
                return b.yGradient(from, to, randomConstant(rnd), randomConstant(rnd));
            }
            case 3:
                return b.add(pick(rnd, ids, count), pick(rnd, ids, count));
            case 4:
                return b.mul(pick(rnd, ids, count), pick(rnd, ids, count));
            case 5:
                return b.min(pick(rnd, ids, count), pick(rnd, ids, count), randomBound(rnd));
            case 6:
                return b.max(pick(rnd, ids, count), pick(rnd, ids, count), randomBound(rnd));
            case 7:
                return b.mulConst(pick(rnd, ids, count), randomConstant(rnd));
            case 8:
                return b.addConst(pick(rnd, ids, count), randomConstant(rnd));
            case 9:
                return b.abs(pick(rnd, ids, count));
            case 10:
                return b.square(pick(rnd, ids, count));
            case 11:
                return b.cube(pick(rnd, ids, count));
            case 12:
                return rnd.nextBoolean() ? b.halfNegative(pick(rnd, ids, count)) : b.quarterNegative(pick(rnd, ids, count));
            case 13:
                return b.squeeze(pick(rnd, ids, count));
            case 14: {
                double a = randomConstant(rnd);
                double c = randomConstant(rnd);
                return b.clamp(pick(rnd, ids, count), Math.min(a, c), Math.max(a, c));
            }
            default: {
                double a = randomConstant(rnd);
                double c = randomConstant(rnd);
                return b.rangeChoice(pick(rnd, ids, count), Math.min(a, c), Math.max(a, c) + 0.001,
                        pick(rnd, ids, count), pick(rnd, ids, count));
            }
        }
    }

    private static int pick(Random rnd, int[] ids, int count) {
        // 直近のものを選びやすくして、深い式を作る
        int back = rnd.nextInt(4) == 0 ? rnd.nextInt(count) : Math.min(count - 1, rnd.nextInt(3));
        return ids[count - 1 - back];
    }

    private static double randomConstant(Random rnd) {
        switch (rnd.nextInt(5)) {
            case 0:
                return 0.0;
            case 1:
                return rnd.nextInt(7) - 3;
            case 2:
                return rnd.nextGaussian() * 0.1;
            case 3:
                return rnd.nextGaussian() * 10;
            default:
                return rnd.nextGaussian();
        }
    }

    /** 宣言上の最小・最大。正しい値のときも、わざと間違った値のときもある（宣言が嘘でも結果が同じ意味になることを確かめる）。 */
    private static double randomBound(Random rnd) {
        return rnd.nextInt(3) == 0 ? randomConstant(rnd) : (rnd.nextBoolean() ? -1.0 : 1.0) * (1 + rnd.nextInt(3));
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
