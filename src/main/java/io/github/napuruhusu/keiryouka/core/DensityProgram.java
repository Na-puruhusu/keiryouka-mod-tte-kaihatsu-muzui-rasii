package io.github.napuruhusu.keiryouka.core;

import java.util.Arrays;

/**
 * 密度関数の式を、セル（4×8×4 ブロックの直方体）ごとの上下限で評価するための、Minecraft に依存しない小さな中間表現。
 *
 * <p>Minecraft の地形は、角点（セルの頂点）の密度を計算し、セルの中のブロックの密度は8つの角点から線形補間で作る。
 * 角点の値は計算済みなので、補間される値の範囲は「8つの角点の最小〜最大」と分かる。それを式の葉（{@link #CORNERS}）にして、
 * 式全体の値の範囲を区間演算で求める。範囲がすべて正（地面）かすべて負（空気）と分かるセルは、ブロックごとの計算を省ける。
 *
 * <p>区間は「必ず含む」ように計算する（本当の値が範囲の外に出ることはない）。範囲が広めに出る分には安全で、省ける数が減るだけ。
 * 各演算は、Minecraft の {@code DensityFunctions} の式と同じ意味で書いてある（{@link #MIN}・{@link #MAX} は
 * 引数2の宣言上の最小・最大による近道まで含めて、同じ結果になる範囲を出す）。
 *
 * <p>この表現は不変で、スレッド間で共有できる。評価（{@link Evaluator}）は作業用の配列を持つので、スレッドごとに作る。
 */
public final class DensityProgram {
    /** 定数 {@code p0}。 */
    public static final int CONST = 0;
    /** 補間器 {@code a} の、セルの8つの角点の値（最小〜最大）。 */
    public static final int CORNERS = 1;
    /** y だけで決まる傾き: {@code clampedMap(y, p0, p1, p2, p3)}。 */
    public static final int YGRAD = 2;
    public static final int ADD = 3;
    public static final int MUL = 4;
    /** {@code a < b.min ? a : min(a, b)}。{@code p0} は b の宣言上の最小値。 */
    public static final int MIN = 5;
    /** {@code a > b.max ? a : max(a, b)}。{@code p0} は b の宣言上の最大値。 */
    public static final int MAX = 6;
    /** {@code a * p0}。 */
    public static final int MULC = 7;
    /** {@code a + p0}。 */
    public static final int ADDC = 8;
    public static final int ABS = 9;
    public static final int SQUARE = 10;
    public static final int CUBE = 11;
    public static final int HALF_NEGATIVE = 12;
    public static final int QUARTER_NEGATIVE = 13;
    public static final int SQUEEZE = 14;
    /** {@code clamp(a, p0, p1)}。 */
    public static final int CLAMP = 15;
    /** {@code a ∈ [p0, p1) ? b : c}。 */
    public static final int RANGE = 16;
    /** 中身が分からない関数。宣言上の範囲 [p0, p1] だけを使う。 */
    public static final int BOUNDS = 17;

    private final int[] op;
    private final int[] a;
    private final int[] b;
    private final int[] c;
    private final double[] p0;
    private final double[] p1;
    private final double[] p2;
    private final double[] p3;
    private final int interpolatorCount;

    private DensityProgram(Builder builder) {
        this.op = Arrays.copyOf(builder.op, builder.size);
        this.a = Arrays.copyOf(builder.a, builder.size);
        this.b = Arrays.copyOf(builder.b, builder.size);
        this.c = Arrays.copyOf(builder.c, builder.size);
        this.p0 = Arrays.copyOf(builder.p0, builder.size);
        this.p1 = Arrays.copyOf(builder.p1, builder.size);
        this.p2 = Arrays.copyOf(builder.p2, builder.size);
        this.p3 = Arrays.copyOf(builder.p3, builder.size);
        int max = -1;
        for (int i = 0; i < builder.size; i++) {
            if (op[i] == CORNERS) {
                max = Math.max(max, a[i]);
            }
        }
        this.interpolatorCount = max + 1;
    }

    public int size() {
        return op.length;
    }

    /** 式が参照する補間器の番号の上限（番号は 0 から）。 */
    public int interpolatorCount() {
        return interpolatorCount;
    }

    /** 式が、補間器 {@code index} の角点を使うか。 */
    public boolean usesInterpolator(int index) {
        for (int i = 0; i < op.length; i++) {
            if (op[i] == CORNERS && a[i] == index) {
                return true;
            }
        }
        return false;
    }

    // ---- Minecraft の式と同じ関数（Mth と DensityFunctions.Mapped） ----

    static double lerp(double t, double from, double to) {
        return from + t * (to - from);
    }

    static double clampedLerp(double from, double to, double t) {
        return t < 0.0 ? from : (t > 1.0 ? to : lerp(t, from, to));
    }

    static double clampedMap(double x, double inMin, double inMax, double outMin, double outMax) {
        return clampedLerp(outMin, outMax, (x - inMin) / (inMax - inMin));
    }

    static double clamp(double x, double min, double max) {
        return x < min ? min : (x > max ? max : x);
    }

    static double squeeze(double x) {
        double c = clamp(x, -1.0, 1.0);
        return c / 2.0 - c * c * c / 24.0;
    }

    static double halfNegative(double x) {
        return x > 0.0 ? x : x * 0.5;
    }

    static double quarterNegative(double x) {
        return x > 0.0 ? x : x * 0.25;
    }

    // ---- 組み立て ----

    public static Builder builder() {
        return new Builder();
    }

    /** 式の組み立て。作った順に番号が付き、子は必ず親より前に作る。 */
    public static final class Builder {
        private int[] op = new int[32];
        private int[] a = new int[32];
        private int[] b = new int[32];
        private int[] c = new int[32];
        private double[] p0 = new double[32];
        private double[] p1 = new double[32];
        private double[] p2 = new double[32];
        private double[] p3 = new double[32];
        private int size;

        private int add(int opcode, int a, int b, int c, double p0, double p1, double p2, double p3) {
            if (size == op.length) {
                int n = size * 2;
                op = Arrays.copyOf(op, n);
                this.a = Arrays.copyOf(this.a, n);
                this.b = Arrays.copyOf(this.b, n);
                this.c = Arrays.copyOf(this.c, n);
                this.p0 = Arrays.copyOf(this.p0, n);
                this.p1 = Arrays.copyOf(this.p1, n);
                this.p2 = Arrays.copyOf(this.p2, n);
                this.p3 = Arrays.copyOf(this.p3, n);
            }
            int id = size++;
            op[id] = opcode;
            this.a[id] = a;
            this.b[id] = b;
            this.c[id] = c;
            this.p0[id] = p0;
            this.p1[id] = p1;
            this.p2[id] = p2;
            this.p3[id] = p3;
            return id;
        }

        private void check(int... children) {
            for (int child : children) {
                if (child < 0 || child >= size) {
                    throw new IllegalArgumentException("child " + child + " is not defined yet (size " + size + ")");
                }
            }
        }

        public int constant(double value) {
            return add(CONST, 0, 0, 0, value, 0, 0, 0);
        }

        public int corners(int interpolator) {
            if (interpolator < 0) {
                throw new IllegalArgumentException("interpolator " + interpolator);
            }
            return add(CORNERS, interpolator, 0, 0, 0, 0, 0, 0);
        }

        public int yGradient(double fromY, double toY, double fromValue, double toValue) {
            return add(YGRAD, 0, 0, 0, fromY, toY, fromValue, toValue);
        }

        public int add(int x, int y) {
            check(x, y);
            return add(ADD, x, y, 0, 0, 0, 0, 0);
        }

        public int mul(int x, int y) {
            check(x, y);
            return add(MUL, x, y, 0, 0, 0, 0, 0);
        }

        public int min(int x, int y, double declaredMinOfY) {
            check(x, y);
            return add(MIN, x, y, 0, declaredMinOfY, 0, 0, 0);
        }

        public int max(int x, int y, double declaredMaxOfY) {
            check(x, y);
            return add(MAX, x, y, 0, declaredMaxOfY, 0, 0, 0);
        }

        public int mulConst(int x, double constant) {
            check(x);
            return add(MULC, x, 0, 0, constant, 0, 0, 0);
        }

        public int addConst(int x, double constant) {
            check(x);
            return add(ADDC, x, 0, 0, constant, 0, 0, 0);
        }

        public int abs(int x) {
            check(x);
            return add(ABS, x, 0, 0, 0, 0, 0, 0);
        }

        public int square(int x) {
            check(x);
            return add(SQUARE, x, 0, 0, 0, 0, 0, 0);
        }

        public int cube(int x) {
            check(x);
            return add(CUBE, x, 0, 0, 0, 0, 0, 0);
        }

        public int halfNegative(int x) {
            check(x);
            return add(HALF_NEGATIVE, x, 0, 0, 0, 0, 0, 0);
        }

        public int quarterNegative(int x) {
            check(x);
            return add(QUARTER_NEGATIVE, x, 0, 0, 0, 0, 0, 0);
        }

        public int squeeze(int x) {
            check(x);
            return add(SQUEEZE, x, 0, 0, 0, 0, 0, 0);
        }

        public int clamp(int x, double min, double max) {
            check(x);
            return add(CLAMP, x, 0, 0, min, max, 0, 0);
        }

        public int rangeChoice(int input, double minInclusive, double maxExclusive, int whenIn, int whenOut) {
            check(input, whenIn, whenOut);
            return add(RANGE, input, whenIn, whenOut, minInclusive, maxExclusive, 0, 0);
        }

        public int bounds(double min, double max) {
            return add(BOUNDS, 0, 0, 0, min, max, 0, 0);
        }

        public DensityProgram build() {
            return new DensityProgram(this);
        }
    }

    // ---- 評価 ----

    /** 式を評価する作業用の入れ物。1つのスレッド（1チャンクの生成）で使い回す。 */
    public final class Evaluator {
        private final double[] lo = new double[op.length];
        private final double[] hi = new double[op.length];

        /**
         * 全ノードの範囲を求める。
         *
         * @param cornerLo 補間器ごとの、8つの角点の最小値
         * @param cornerHi 補間器ごとの、8つの角点の最大値
         * @param yMin     セル内のブロックの y の最小値
         * @param yMax     セル内のブロックの y の最大値
         */
        public void evaluate(double[] cornerLo, double[] cornerHi, double yMin, double yMax) {
            final int n = op.length;
            for (int i = 0; i < n; i++) {
                double l;
                double h;
                switch (op[i]) {
                    case CONST:
                        l = h = p0[i];
                        break;
                    case CORNERS:
                        l = cornerLo[a[i]];
                        h = cornerHi[a[i]];
                        break;
                    case YGRAD: {
                        double f0 = clampedMap(yMin, p0[i], p1[i], p2[i], p3[i]);
                        double f1 = clampedMap(yMax, p0[i], p1[i], p2[i], p3[i]);
                        l = Math.min(f0, f1);
                        h = Math.max(f0, f1);
                        break;
                    }
                    case ADD:
                        l = lo[a[i]] + lo[b[i]];
                        h = hi[a[i]] + hi[b[i]];
                        break;
                    case MUL: {
                        double al = lo[a[i]];
                        double ah = hi[a[i]];
                        double bl = lo[b[i]];
                        double bh = hi[b[i]];
                        if (al == 0.0 && ah == 0.0) {
                            l = h = 0.0; // a == 0 のとき、b に関わらず 0
                        } else if (isInfinite(al) || isInfinite(ah) || isInfinite(bl) || isInfinite(bh)) {
                            l = Double.NEGATIVE_INFINITY;
                            h = Double.POSITIVE_INFINITY;
                        } else {
                            double q1 = al * bl;
                            double q2 = al * bh;
                            double q3 = ah * bl;
                            double q4 = ah * bh;
                            l = Math.min(Math.min(q1, q2), Math.min(q3, q4));
                            h = Math.max(Math.max(q1, q2), Math.max(q3, q4));
                        }
                        break;
                    }
                    case MIN: {
                        double al = lo[a[i]];
                        double ah = hi[a[i]];
                        double bl = lo[b[i]];
                        double bh = hi[b[i]];
                        double declared = p0[i];
                        if (ah < declared) {
                            l = al; // 引数1が宣言上の最小より小さいので、引数2を見ずに引数1を返す
                            h = ah;
                        } else if (al >= declared) {
                            l = Math.min(al, bl);
                            h = Math.min(ah, bh);
                        } else {
                            l = Math.min(al, bl);
                            h = ah;
                        }
                        break;
                    }
                    case MAX: {
                        double al = lo[a[i]];
                        double ah = hi[a[i]];
                        double bl = lo[b[i]];
                        double bh = hi[b[i]];
                        double declared = p0[i];
                        if (al > declared) {
                            l = al;
                            h = ah;
                        } else if (ah <= declared) {
                            l = Math.max(al, bl);
                            h = Math.max(ah, bh);
                        } else {
                            l = al;
                            h = Math.max(ah, bh);
                        }
                        break;
                    }
                    case MULC: {
                        double k = p0[i];
                        double xl = lo[a[i]];
                        double xh = hi[a[i]];
                        if (k == 0.0) {
                            l = h = 0.0;
                        } else if (k > 0.0) {
                            l = xl * k;
                            h = xh * k;
                        } else {
                            l = xh * k;
                            h = xl * k;
                        }
                        break;
                    }
                    case ADDC:
                        l = lo[a[i]] + p0[i];
                        h = hi[a[i]] + p0[i];
                        break;
                    case ABS: {
                        double xl = lo[a[i]];
                        double xh = hi[a[i]];
                        if (xl >= 0.0) {
                            l = xl;
                            h = xh;
                        } else if (xh <= 0.0) {
                            l = -xh;
                            h = -xl;
                        } else {
                            l = 0.0;
                            h = Math.max(-xl, xh);
                        }
                        break;
                    }
                    case SQUARE: {
                        double xl = lo[a[i]];
                        double xh = hi[a[i]];
                        if (xl >= 0.0) {
                            l = xl * xl;
                            h = xh * xh;
                        } else if (xh <= 0.0) {
                            l = xh * xh;
                            h = xl * xl;
                        } else {
                            l = 0.0;
                            h = Math.max(xl * xl, xh * xh);
                        }
                        break;
                    }
                    case CUBE: {
                        double xl = lo[a[i]];
                        double xh = hi[a[i]];
                        l = xl * xl * xl;
                        h = xh * xh * xh;
                        break;
                    }
                    case HALF_NEGATIVE:
                        l = halfNegative(lo[a[i]]);
                        h = halfNegative(hi[a[i]]);
                        break;
                    case QUARTER_NEGATIVE:
                        l = quarterNegative(lo[a[i]]);
                        h = quarterNegative(hi[a[i]]);
                        break;
                    case SQUEEZE:
                        l = squeeze(lo[a[i]]);
                        h = squeeze(hi[a[i]]);
                        break;
                    case CLAMP:
                        l = clamp(lo[a[i]], p0[i], p1[i]);
                        h = clamp(hi[a[i]], p0[i], p1[i]);
                        break;
                    case RANGE: {
                        double il = lo[a[i]];
                        double ih = hi[a[i]];
                        double min = p0[i];
                        double max = p1[i];
                        if (il >= min && ih < max) {
                            l = lo[b[i]];
                            h = hi[b[i]];
                        } else if (ih < min || il >= max) {
                            l = lo[c[i]];
                            h = hi[c[i]];
                        } else {
                            l = Math.min(lo[b[i]], lo[c[i]]);
                            h = Math.max(hi[b[i]], hi[c[i]]);
                        }
                        break;
                    }
                    case BOUNDS:
                        l = p0[i];
                        h = p1[i];
                        break;
                    default:
                        throw new IllegalStateException("unknown op " + op[i]);
                }
                // 数として成り立たない結果（無限大どうしの演算など）は、何も言えない範囲にしておく。
                if (l != l || h != h || l > h) {
                    l = Double.NEGATIVE_INFINITY;
                    h = Double.POSITIVE_INFINITY;
                }
                lo[i] = l;
                hi[i] = h;
            }
        }

        public double lo(int node) {
            return lo[node];
        }

        public double hi(int node) {
            return hi[node];
        }
    }

    public Evaluator evaluator() {
        return new Evaluator();
    }

    /**
     * 1点の値を、Minecraft の式と同じ意味で計算する（区間ではなく本物の値）。
     * 区間の評価が正しいことのテストと、実行中の自己点検（Minecraft 本体の値との一致の確認）に使う。
     *
     * @param interpolated 補間器ごとの、その点での補間後の値
     * @param y            その点の y
     * @param scratch      作業用（長さは {@link #size()} 以上）
     * @return 全ノードの値を {@code scratch} に入れて返す（根の値は {@code scratch[root]}）
     */
    public double[] point(double[] interpolated, double y, double[] scratch) {
        final int n = op.length;
        for (int i = 0; i < n; i++) {
            double v;
            switch (op[i]) {
                case CONST:
                    v = p0[i];
                    break;
                case CORNERS:
                    v = interpolated[a[i]];
                    break;
                case YGRAD:
                    v = clampedMap(y, p0[i], p1[i], p2[i], p3[i]);
                    break;
                case ADD:
                    v = scratch[a[i]] + scratch[b[i]];
                    break;
                case MUL: {
                    double x = scratch[a[i]];
                    v = x == 0.0 ? 0.0 : x * scratch[b[i]];
                    break;
                }
                case MIN: {
                    double x = scratch[a[i]];
                    v = x < p0[i] ? x : Math.min(x, scratch[b[i]]);
                    break;
                }
                case MAX: {
                    double x = scratch[a[i]];
                    v = x > p0[i] ? x : Math.max(x, scratch[b[i]]);
                    break;
                }
                case MULC:
                    v = scratch[a[i]] * p0[i];
                    break;
                case ADDC:
                    v = scratch[a[i]] + p0[i];
                    break;
                case ABS:
                    v = Math.abs(scratch[a[i]]);
                    break;
                case SQUARE: {
                    double x = scratch[a[i]];
                    v = x * x;
                    break;
                }
                case CUBE: {
                    double x = scratch[a[i]];
                    v = x * x * x;
                    break;
                }
                case HALF_NEGATIVE:
                    v = halfNegative(scratch[a[i]]);
                    break;
                case QUARTER_NEGATIVE:
                    v = quarterNegative(scratch[a[i]]);
                    break;
                case SQUEEZE:
                    v = squeeze(scratch[a[i]]);
                    break;
                case CLAMP:
                    v = clamp(scratch[a[i]], p0[i], p1[i]);
                    break;
                case RANGE: {
                    double x = scratch[a[i]];
                    v = x >= p0[i] && x < p1[i] ? scratch[b[i]] : scratch[c[i]];
                    break;
                }
                case BOUNDS:
                    v = Double.NaN; // 中身が分からないので、点の値は出せない
                    break;
                default:
                    throw new IllegalStateException("unknown op " + op[i]);
            }
            scratch[i] = v;
        }
        return scratch;
    }

    private static boolean isInfinite(double x) {
        return x == Double.POSITIVE_INFINITY || x == Double.NEGATIVE_INFINITY;
    }
}
