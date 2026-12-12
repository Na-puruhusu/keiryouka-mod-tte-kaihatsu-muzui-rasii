package io.github.napuruhusu.keiryouka.core;

import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.AbovePrelim;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Block;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Cond;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Gradient;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Not;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.OpaqueCond;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.OpaqueRule;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Rule;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Seq;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable.Test;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * {@link SurfaceDeepTable} の「確定と言ったら、前提（abovePreliminarySurface が偽）のもとで、確定しない部分が
 * どう転んでも、バニラと同じ結果になる」ことを確かめる。ランダムな木で、確定しない部分のあらゆる転び方を数え上げて照らす。
 * あわせて、バニラのオーバーワールドと同じ形の木で、期待する表になることを確かめる。
 */
public final class SurfaceDeepTableTest {
    private static final Object OPAQUE_STATE = "opaque";

    public static void main(String[] args) {
        overworldShape();
        long[] counts = new long[3];
        Random rnd = new Random(20201207L);
        for (int n = 0; n < 4000; n++) {
            List<Object> sites = new ArrayList<>();
            Rule tree = randomRule(rnd, 3, sites);
            check(tree, sites, counts);
        }
        if (counts[SurfaceDeepTable.NONE] < 2000 || counts[SurfaceDeepTable.STATE] < 2000 || counts[SurfaceDeepTable.UNKNOWN] < 2000) {
            throw new AssertionError("scenarios too lopsided: " + counts[0] + "/" + counts[1] + "/" + counts[2]);
        }
        System.out.println("SurfaceDeepTableTest ok (unknown=" + counts[0] + ", none=" + counts[1] + ", state=" + counts[2] + ")");
    }

    // ---- バニラのオーバーワールドと同じ形 ----

    private static void overworldShape() {
        Object bedrock = "bedrock";
        Object deepslate = "deepslate";
        Object grass = "grass";
        // 地表側（abovePreliminarySurface が真のときだけ入る）。中身は分からない条件ばかり。
        Rule surface = new Test(new AbovePrelim(), new Seq(list(
                new Test(new OpaqueCond(), new Block(grass)),
                new OpaqueRule())));
        Rule root = new Seq(list(
                new Test(new Gradient(-64, -59), new Block(bedrock)),
                surface,
                new Test(new Gradient(0, 8), new Block(deepslate))));
        SurfaceDeepTable t = SurfaceDeepTable.build(root, -64, 320);
        if (!t.usesAbovePrelim()) {
            throw new AssertionError("uses abovePrelim");
        }
        for (int y = -64; y < 320; y++) {
            byte expectKind;
            Object expectState = null;
            if (y <= -64) {
                expectKind = SurfaceDeepTable.STATE;
                expectState = bedrock;
            } else if (y < -59) {
                expectKind = SurfaceDeepTable.UNKNOWN; // 岩盤の乱数の帯
            } else if (y <= 0) {
                expectKind = SurfaceDeepTable.STATE;
                expectState = deepslate;
            } else if (y < 8) {
                expectKind = SurfaceDeepTable.UNKNOWN; // 深層岩の乱数の帯
            } else {
                expectKind = SurfaceDeepTable.NONE;
            }
            if (t.kind(y) != expectKind || t.state(y) != expectState) {
                throw new AssertionError("overworld shape at y=" + y + ": kind " + t.kind(y) + " state " + t.state(y));
            }
        }
        if (t.kind(-65) != SurfaceDeepTable.UNKNOWN || t.kind(320) != SurfaceDeepTable.UNKNOWN) {
            throw new AssertionError("out of range must be unknown");
        }
        // abovePreliminarySurface を使わない木（ネザーやエンドの形）は、飛ばす意味がないと分かる。
        SurfaceDeepTable none = SurfaceDeepTable.build(new Test(new Gradient(0, 8), new Block(deepslate)), -64, 320);
        if (none.usesAbovePrelim()) {
            throw new AssertionError("must not use abovePrelim");
        }
    }

    // ---- ランダムな木 ----

    private static List<Rule> list(Rule... rules) {
        List<Rule> l = new ArrayList<>();
        for (Rule r : rules) {
            l.add(r);
        }
        return l;
    }

    private static Rule randomRule(Random rnd, int depth, List<Object> sites) {
        int pick = depth <= 0 ? 2 + rnd.nextInt(2) : rnd.nextInt(5);
        switch (pick) {
            case 0: {
                int n = 1 + rnd.nextInt(4);
                List<Rule> rules = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    rules.add(randomRule(rnd, depth - 1, sites));
                }
                return new Seq(rules);
            }
            case 1:
                return new Test(randomCond(rnd, 2, sites), randomRule(rnd, depth - 1, sites));
            case 2:
                return new Block("state" + rnd.nextInt(3));
            case 3:
                return new Test(randomCond(rnd, 2, sites), new Block("state" + rnd.nextInt(3)));
            default: {
                OpaqueRule o = new OpaqueRule();
                sites.add(o);
                return o;
            }
        }
    }

    private static Cond randomCond(Random rnd, int depth, List<Object> sites) {
        int pick = rnd.nextInt(depth <= 0 ? 3 : 4);
        switch (pick) {
            case 0:
                return new AbovePrelim();
            case 1: {
                int a = -70 + rnd.nextInt(100);
                int b = a + rnd.nextInt(12) - 2; // たまに逆転した帯（true 側が false 側以上）も作る
                Gradient g = new Gradient(a, b);
                sites.add(g);
                return g;
            }
            case 2: {
                OpaqueCond o = new OpaqueCond();
                sites.add(o);
                return o;
            }
            default:
                return new Not(randomCond(rnd, depth - 1, sites));
        }
    }

    // ---- バニラの意味での評価（確定しない所は、与えた割り当てで決める） ----

    private static Object ref(Rule rule, int y, Map<Object, Boolean> assign) {
        if (rule instanceof Seq) {
            for (Rule r : ((Seq) rule).rules) {
                Object v = ref(r, y, assign);
                if (v != null) {
                    return v;
                }
            }
            return null;
        }
        if (rule instanceof Test) {
            Test t = (Test) rule;
            return refCond(t.cond, y, assign) ? ref(t.then, y, assign) : null;
        }
        if (rule instanceof Block) {
            return ((Block) rule).state;
        }
        return assign.get(rule) ? OPAQUE_STATE : null;
    }

    private static boolean refCond(Cond c, int y, Map<Object, Boolean> assign) {
        if (c instanceof AbovePrelim) {
            return false;
        }
        if (c instanceof Not) {
            return !refCond(((Not) c).target, y, assign);
        }
        if (c instanceof Gradient) {
            Gradient g = (Gradient) c;
            if (y <= g.trueAtAndBelow) {
                return true;
            }
            if (y >= g.falseAtAndAbove) {
                return false;
            }
            return assign.get(c);
        }
        return assign.get(c);
    }

    private static void check(Rule tree, List<Object> sites, long[] counts) {
        SurfaceDeepTable table = SurfaceDeepTable.build(tree, -70, 40);
        int bits = sites.size();
        if (bits > 12) {
            return;
        }
        for (int y = -70; y < 40; y++) {
            byte kind = table.kind(y);
            counts[kind]++;
            Object first = null;
            boolean firstSet = false;
            boolean allSame = true;
            for (int mask = 0; mask < (1 << bits); mask++) {
                Map<Object, Boolean> assign = new IdentityHashMap<>();
                for (int i = 0; i < bits; i++) {
                    assign.put(sites.get(i), (mask >> i & 1) != 0);
                }
                Object v = ref(tree, y, assign);
                if (!firstSet) {
                    first = v;
                    firstSet = true;
                } else if (v != first && (v == null || !v.equals(first))) {
                    allSame = false;
                }
                if (kind == SurfaceDeepTable.NONE && v != null) {
                    throw new AssertionError("NONE but result " + v + " at y=" + y);
                }
                if (kind == SurfaceDeepTable.STATE && (v == null || !v.equals(table.state(y)))) {
                    throw new AssertionError("STATE " + table.state(y) + " but result " + v + " at y=" + y);
                }
            }
            if (kind == SurfaceDeepTable.UNKNOWN && allSame) {
                // 保守的に UNKNOWN にしてよい（確定しない部分が実は効かない場合）。だが、確定しない部分が1つもない木で
                // UNKNOWN になっていたら、取りこぼし。
                if (bits == 0) {
                    throw new AssertionError("no unknown parts but UNKNOWN at y=" + y);
                }
            }
        }
    }
}
