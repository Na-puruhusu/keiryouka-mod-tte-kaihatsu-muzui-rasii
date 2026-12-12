package io.github.napuruhusu.keiryouka.core;

import java.util.List;

/**
 * 地表ルール（SurfaceRules）の木を、「地表より十分深い所」に限って、高さ y だけで結果が決まるかどうか調べる。
 *
 * <p>バニラの地表の処理は、列ごとに上から下まで、ブロック1つずつ「文脈の更新 → ルールの評価」を繰り返す。
 * 地表より深い所（y が最小地表高さ minSurfaceLevel より下）では、オーバーワールドのルールは
 * 「岩盤の層 → 深層岩の層 → 何もしない」のように、y だけで決まる。その部分を飛ばすための表を作る。
 *
 * <p>前提は「abovePreliminarySurface の条件が偽」ただ1つ。その前提のもとで、ルールの木を次の意味で評価する
 * （バニラと同じ。Sequence は最初に null でない結果、Test は条件が真のときだけ中身、Gradient は端の外だけ確定）。
 * 結果が y だけで確定しないもの（biome や noise の条件、gradient の乱数の帯など）は UNKNOWN にして、
 * その y はバニラの処理に任せる。
 *
 * <p>ここは Minecraft に依存しない形（自前の木）にしてあり、バニラの木からの変換は別の所でやる。
 */
public final class SurfaceDeepTable {
    /** 確定しない。バニラの処理で評価する。 */
    public static final byte UNKNOWN = 0;
    /** どのルールも当てはまらない（null）。 */
    public static final byte NONE = 1;
    /** 決まったブロック状態になる。 */
    public static final byte STATE = 2;

    private static final int FALSE = 0;
    private static final int TRUE = 1;
    private static final int MAYBE = -1;

    // ---- ルールの木 ----

    public abstract static class Rule {
    }

    /** 順に評価して、最初の null でない結果。 */
    public static final class Seq extends Rule {
        final List<Rule> rules;

        public Seq(List<Rule> rules) {
            this.rules = rules;
        }
    }

    /** 条件が真のときだけ中身を評価する。 */
    public static final class Test extends Rule {
        final Cond cond;
        final Rule then;

        public Test(Cond cond, Rule then) {
            this.cond = cond;
            this.then = then;
        }
    }

    /** 常に決まったブロック状態を返す。 */
    public static final class Block extends Rule {
        final Object state;

        public Block(Object state) {
            this.state = state;
        }
    }

    /** 中身が分からない規則（バンドランドの帯など）。 */
    public static final class OpaqueRule extends Rule {
    }

    public abstract static class Cond {
    }

    /** 「最小地表高さ以上」。前提により、ここでは常に偽。 */
    public static final class AbovePrelim extends Cond {
    }

    public static final class Not extends Cond {
        final Cond target;

        public Not(Cond target) {
            this.target = target;
        }
    }

    /** y が trueAtAndBelow 以下なら真、falseAtAndAbove 以上なら偽、間は乱数（確定しない）。 */
    public static final class Gradient extends Cond {
        final int trueAtAndBelow;
        final int falseAtAndAbove;

        public Gradient(int trueAtAndBelow, int falseAtAndAbove) {
            this.trueAtAndBelow = trueAtAndBelow;
            this.falseAtAndAbove = falseAtAndAbove;
        }
    }

    /** 中身が分からない条件（biome、noise、stone depth など）。 */
    public static final class OpaqueCond extends Cond {
    }

    // ---- 表 ----

    private final int minY;
    private final byte[] kind;
    private final Object[] state;
    private final boolean usesAbovePrelim;
    private final int definite;

    private SurfaceDeepTable(int minY, byte[] kind, Object[] state, boolean usesAbovePrelim, int definite) {
        this.minY = minY;
        this.kind = kind;
        this.state = state;
        this.usesAbovePrelim = usesAbovePrelim;
        this.definite = definite;
    }

    /** minY（含む）から maxY（含まない）までの各 y について、結果を求める。 */
    public static SurfaceDeepTable build(Rule root, int minY, int maxY) {
        int n = Math.max(0, maxY - minY);
        byte[] kind = new byte[n];
        Object[] state = new Object[n];
        int definite = 0;
        Object[] holder = new Object[1];
        for (int i = 0; i < n; i++) {
            holder[0] = null;
            byte k = eval(root, minY + i, holder);
            kind[i] = k;
            if (k == STATE) {
                state[i] = holder[0];
            }
            if (k != UNKNOWN) {
                definite++;
            }
        }
        return new SurfaceDeepTable(minY, kind, state, usesAbovePrelim(root), definite);
    }

    /** y での結果の種類。範囲外は UNKNOWN。 */
    public byte kind(int y) {
        int i = y - minY;
        return i < 0 || i >= kind.length ? UNKNOWN : kind[i];
    }

    /** kind(y) が STATE のときのブロック状態。NONE のときは null。 */
    public Object state(int y) {
        int i = y - minY;
        return i < 0 || i >= state.length ? null : state[i];
    }

    /** ルールが abovePreliminarySurface を使っているか。使っていなければ、この表で飛ばせる所はない（飛ばす意味がない）。 */
    public boolean usesAbovePrelim() {
        return usesAbovePrelim;
    }

    /** 確定した y の数。 */
    public int definiteCount() {
        return definite;
    }

    // ---- 評価 ----

    /** root を y で評価する。STATE のときは holder[0] にブロック状態を入れる。 */
    static byte eval(Rule rule, int y, Object[] holder) {
        if (rule instanceof Seq) {
            for (Rule r : ((Seq) rule).rules) {
                byte k = eval(r, y, holder);
                if (k != NONE) {
                    // UNKNOWN（後ろの規則がどうあれ確定しない）か、STATE（ここで決まる）。
                    return k;
                }
            }
            return NONE;
        }
        if (rule instanceof Test) {
            Test t = (Test) rule;
            int c = cond(t.cond, y);
            if (c == MAYBE) {
                return UNKNOWN;
            }
            return c == TRUE ? eval(t.then, y, holder) : NONE;
        }
        if (rule instanceof Block) {
            holder[0] = ((Block) rule).state;
            return STATE;
        }
        return UNKNOWN;
    }

    static int cond(Cond c, int y) {
        if (c instanceof AbovePrelim) {
            return FALSE;
        }
        if (c instanceof Not) {
            int v = cond(((Not) c).target, y);
            return v == MAYBE ? MAYBE : 1 - v;
        }
        if (c instanceof Gradient) {
            Gradient g = (Gradient) c;
            if (y <= g.trueAtAndBelow) {
                return TRUE;
            }
            if (y >= g.falseAtAndAbove) {
                return FALSE;
            }
            return MAYBE;
        }
        return MAYBE;
    }

    private static boolean usesAbovePrelim(Rule rule) {
        if (rule instanceof Seq) {
            for (Rule r : ((Seq) rule).rules) {
                if (usesAbovePrelim(r)) {
                    return true;
                }
            }
            return false;
        }
        if (rule instanceof Test) {
            Test t = (Test) rule;
            return condUsesAbovePrelim(t.cond) || usesAbovePrelim(t.then);
        }
        return false;
    }

    private static boolean condUsesAbovePrelim(Cond c) {
        if (c instanceof AbovePrelim) {
            return true;
        }
        return c instanceof Not && condUsesAbovePrelim(((Not) c).target);
    }
}
