package io.github.napuruhusu.keiryouka.core;

import java.util.Random;

/**
 * {@link CellClassifier} の「空気／地面と言い切ったとき、セル内のどの点でも本当にそうなる」ことを確かめる。
 * バニラのオーバーワールドと同じ形の式（最終密度・鉱脈の切替・鉱脈の尾根）で、ランダムな角点から作ったセルを調べる。
 */
public final class CellClassifierTest {
    private static final int MAIN = 0;
    private static final int NOODLE_TOGGLE = 1;
    private static final int THICKNESS = 2;
    private static final int RIDGE_A = 3;
    private static final int RIDGE_B = 4;
    private static final int VEIN_TOGGLE = 5;
    private static final int VEIN_A = 6;
    private static final int VEIN_B = 7;
    private static final int INTERPOLATORS = 8;

    public static void main(String[] args) {
        int[] roots = new int[3];
        DensityProgram p = build(roots);
        long[] counts = new long[3];
        for (CellClassifier.Veins mode : new CellClassifier.Veins[] {
            CellClassifier.Veins.PROVABLE, CellClassifier.Veins.UNKNOWN, CellClassifier.Veins.DISABLED}) {
            run(p, roots, mode, counts, 11L + mode.ordinal());
        }
        if (counts[CellClassifier.AIR] < 1000 || counts[CellClassifier.SOLID] < 1000 || counts[CellClassifier.MIXED] < 1000) {
            throw new AssertionError("scenarios too lopsided: " + counts[0] + "/" + counts[1] + "/" + counts[2]);
        }
        System.out.println("CellClassifierTest ok (mixed=" + counts[CellClassifier.MIXED] + ", air=" + counts[CellClassifier.AIR]
                + ", solid=" + counts[CellClassifier.SOLID] + ")");
    }

    private static DensityProgram build(int[] roots) {
        DensityProgram.Builder b = DensityProgram.builder();
        int sq = b.squeeze(b.mulConst(b.corners(MAIN), 0.64));
        int ridgeA = b.abs(b.corners(RIDGE_A));
        int ridgeB = b.abs(b.corners(RIDGE_B));
        int ridged = b.mulConst(b.max(ridgeA, ridgeB, 1.5), 1.5);
        int inner = b.add(b.corners(THICKNESS), ridged);
        int noodle = b.rangeChoice(b.corners(NOODLE_TOGGLE), -1000000.0, 0.0, b.constant(64.0), inner);
        roots[0] = b.min(sq, noodle, -0.1);
        roots[1] = b.corners(VEIN_TOGGLE);
        int veinA = b.abs(b.corners(VEIN_A));
        int veinB = b.abs(b.corners(VEIN_B));
        roots[2] = b.addConst(b.max(veinA, veinB, 1.0), -0.08);
        return b.build();
    }

    private static void run(DensityProgram p, int[] roots, CellClassifier.Veins mode, long[] counts, long seed) {
        Random rnd = new Random(seed);
        CellClassifier classifier = new CellClassifier(p, roots[0], mode, roots[1], roots[2]);
        double[] lo = new double[INTERPOLATORS];
        double[] hi = new double[INTERPOLATORS];
        double[][] corner = new double[INTERPOLATORS][8];
        double[] interpolated = new double[INTERPOLATORS];
        double[] scratch = new double[p.size()];
        for (int n = 0; n < 60000; n++) {
            for (int i = 0; i < INTERPOLATORS; i++) {
                double centre;
                double spread;
                switch (i) {
                    case MAIN:
                        centre = (rnd.nextDouble() - 0.5) * 4.0;
                        spread = rnd.nextBoolean() ? rnd.nextDouble() * 0.3 : rnd.nextDouble() * 1.5;
                        break;
                    case NOODLE_TOGGLE:
                        centre = (rnd.nextDouble() - 0.5) * 1.0;
                        spread = rnd.nextDouble() * 0.5;
                        break;
                    case THICKNESS:
                        centre = -0.1 + rnd.nextDouble() * 0.05;
                        spread = 0.0;
                        break;
                    case VEIN_TOGGLE:
                        centre = (rnd.nextDouble() - 0.5) * 1.4;
                        spread = rnd.nextDouble() * 0.4;
                        break;
                    default:
                        centre = (rnd.nextDouble() - 0.5) * 0.8;
                        spread = rnd.nextDouble() * 0.3;
                        break;
                }
                double mn = Double.POSITIVE_INFINITY;
                double mx = Double.NEGATIVE_INFINITY;
                for (int k = 0; k < 8; k++) {
                    double v = centre + (rnd.nextDouble() * 2.0 - 1.0) * spread;
                    corner[i][k] = v;
                    mn = Math.min(mn, v);
                    mx = Math.max(mx, v);
                }
                lo[i] = mn;
                hi[i] = mx;
            }
            int cellMinY = (rnd.nextInt(48) - 8) * 8; // -64 .. 312
            int yMin = cellMinY;
            int yMax = cellMinY + 7;
            boolean airAllowed = rnd.nextInt(4) != 0;
            int result = classifier.classify(lo, hi, yMin, yMax, airAllowed);
            counts[result]++;
            if (result == CellClassifier.MIXED) {
                continue;
            }
            if (result == CellClassifier.AIR && !airAllowed) {
                throw new AssertionError("AIR although not allowed");
            }
            for (int x = 0; x < 4; x++) {
                for (int z = 0; z < 4; z++) {
                    for (int y = 0; y < 8; y++) {
                        double dx = x / 4.0;
                        double dy = y / 8.0;
                        double dz = z / 4.0;
                        for (int i = 0; i < INTERPOLATORS; i++) {
                            double[] c = corner[i];
                            // バニラの Mth.lerp3 と同じ並び: c000, c100, c010, c110, c001, c101, c011, c111
                            interpolated[i] = DensityProgram.lerp(dz,
                                    DensityProgram.lerp(dy, DensityProgram.lerp(dx, c[0], c[1]), DensityProgram.lerp(dx, c[2], c[3])),
                                    DensityProgram.lerp(dy, DensityProgram.lerp(dx, c[4], c[5]), DensityProgram.lerp(dx, c[6], c[7])));
                        }
                        p.point(interpolated, yMin + y, scratch);
                        double d = scratch[roots[0]];
                        if (result == CellClassifier.AIR) {
                            check(d < 0.0, "AIR cell has density " + d);
                        } else {
                            check(d > 0.0, "SOLID cell has density " + d);
                            if (mode != CellClassifier.Veins.DISABLED) {
                                check(veinFillerIsNull(scratch[roots[1]], scratch[roots[2]], yMin + y),
                                        "SOLID cell may contain a vein: toggle=" + scratch[roots[1]] + " ridged=" + scratch[roots[2]] + " y=" + (yMin + y));
                            }
                        }
                    }
                }
            }
        }
    }

    /** 鉱脈の判定の「乱数を使わない部分」だけで、必ず null になると言えるか。 */
    private static boolean veinFillerIsNull(double toggle, double ridged, int y) {
        boolean copper = toggle > 0.0;
        int minY = copper ? 0 : -60;
        int maxY = copper ? 50 : -8;
        int top = maxY - y;
        int bottom = y - minY;
        if (bottom < 0 || top < 0) {
            return true;
        }
        int m = Math.min(top, bottom);
        double edge = DensityProgram.clampedMap(m, 0.0, 20.0, -0.2, 0.0);
        if (Math.abs(toggle) + edge < (double) 0.4F) {
            return true;
        }
        return ridged >= 0.0;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
