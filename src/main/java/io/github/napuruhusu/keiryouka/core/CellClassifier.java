package io.github.napuruhusu.keiryouka.core;

/**
 * セル（4×8×4 ブロック）を「空気だけ」「地面だけ」「どちらとも言えない」に分ける。Minecraft に依存しない。
 *
 * <p>分類は {@link DensityProgram} の区間評価で行う。「空気」「地面」と言い切るのは、証明できたときだけ。
 * 証明できなければ必ず {@link #MIXED}（バニラと同じ処理に任せる）にするので、間違っても遅くなるだけで、地形は変わらない。
 *
 * <ul>
 *   <li>{@link #AIR}: セル内の全ブロックの密度が負。しかも水の計算が必ず「空気」と答える高さにある
 *       （呼び出し側が {@code airAllowed} で保証する）。バニラなら何も書き込まれない。</li>
 *   <li>{@link #SOLID}: セル内の全ブロックの密度が正で、鉱脈も必ず出ない。バニラなら全ブロックが標準の地面ブロックになる。</li>
 * </ul>
 *
 * <p>区間は、補間の丸め誤差（lerp が角点の範囲を ulp 単位ではみ出しうること）のぶん、角点の範囲を少し広げてから評価する。
 */
public final class CellClassifier {
    public static final int MIXED = 0;
    public static final int AIR = 1;
    public static final int SOLID = 2;

    /** 鉱脈の判定。 */
    public enum Veins {
        /** 鉱脈は無効の設定。 */
        DISABLED,
        /** 鉱脈の式を区間評価できる。 */
        PROVABLE,
        /** 鉱脈は有効だが、式を読めなかった。y の範囲だけで除外する。 */
        UNKNOWN
    }

    /** 鉱脈が出うる y の範囲（銅 0〜50、鉄 −60〜−8 の和）。この外では鉱脈は必ず null。 */
    static final int VEIN_MIN_Y = -60;
    static final int VEIN_MAX_Y = 50;
    /** 鉱脈の「豊かさ」のしきい値は 0.4。縁での減衰は 0 以下なので、|toggle| がこれ未満なら必ず出ない。少し余裕を見る。 */
    static final double VEIN_TOGGLE_LIMIT = 0.39;

    /** 判定の余裕。区間の端がこれより 0 に近いものは、言い切らない。 */
    private static final double MARGIN = 1.0e-7;

    private final DensityProgram program;
    private final DensityProgram.Evaluator evaluator;
    private final int densityRoot;
    private final Veins veins;
    private final int toggleRoot;
    private final int ridgedRoot;
    private final double[] lo;
    private final double[] hi;

    public CellClassifier(DensityProgram program, int densityRoot, Veins veins, int toggleRoot, int ridgedRoot) {
        this.program = program;
        this.evaluator = program.evaluator();
        this.densityRoot = densityRoot;
        this.veins = veins;
        this.toggleRoot = toggleRoot;
        this.ridgedRoot = ridgedRoot;
        int n = Math.max(1, program.interpolatorCount());
        this.lo = new double[n];
        this.hi = new double[n];
    }

    public DensityProgram program() {
        return program;
    }

    /**
     * @param cornerLo   補間器ごとの、セルの8つの角点の最小値（長さは補間器の数以上）
     * @param cornerHi   同じく最大値
     * @param yMin       セル内のブロックの y の最小値
     * @param yMax       セル内のブロックの y の最大値
     * @param airAllowed 水の計算が必ず空気と答える高さのセルか（空気と言い切ってよいか）
     * @return {@link #AIR}, {@link #SOLID}, {@link #MIXED}
     */
    public int classify(double[] cornerLo, double[] cornerHi, int yMin, int yMax, boolean airAllowed) {
        final int n = program.interpolatorCount();
        for (int i = 0; i < n; i++) {
            double l = cornerLo[i];
            double h = cornerHi[i];
            if (l != l || h != h) {
                return MIXED;
            }
            // lerp の丸めで角点の範囲を超えうるので、相対的に少し広げる。
            double widen = 1.0e-9 * (1.0 + Math.abs(l) + Math.abs(h));
            lo[i] = l - widen;
            hi[i] = h + widen;
        }
        evaluator.evaluate(lo, hi, yMin, yMax);

        double dHi = evaluator.hi(densityRoot);
        if (airAllowed && dHi < -MARGIN) {
            return AIR;
        }
        double dLo = evaluator.lo(densityRoot);
        if (dLo > MARGIN && veinsProvablyAbsent(yMin, yMax)) {
            return SOLID;
        }
        return MIXED;
    }

    private boolean veinsProvablyAbsent(int yMin, int yMax) {
        if (veins == Veins.DISABLED) {
            return true;
        }
        if (yMax < VEIN_MIN_Y || yMin > VEIN_MAX_Y) {
            return true;
        }
        if (veins == Veins.UNKNOWN) {
            return false;
        }
        double tLo = evaluator.lo(toggleRoot);
        double tHi = evaluator.hi(toggleRoot);
        if (Math.max(Math.abs(tLo), Math.abs(tHi)) < VEIN_TOGGLE_LIMIT) {
            return true;
        }
        // 鉱脈の「尾根」が 0 以上なら、必ず出ない。
        return evaluator.lo(ridgedRoot) > MARGIN;
    }
}
