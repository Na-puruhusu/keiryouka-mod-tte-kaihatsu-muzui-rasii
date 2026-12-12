package io.github.napuruhusu.keiryouka.fast;

import io.github.napuruhusu.keiryouka.KeiryoukaConfig;
import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.WorldGenerationContext;

/**
 * 地表の処理の高速化。地表より深い所（y が最小地表高さより下）では、オーバーワールドの地表ルールは岩盤・深層岩の層という
 * 「高さだけで決まる」結果になる。そこでは、ブロックごとの文脈の更新とルールの評価を省いて、表の値を使う。
 *
 * <p>バニラの木を {@link SurfaceDeepTable} の木に写し、高さごとの表を作る。写せない規則や条件は「中身不明」にして、
 * その高さはバニラの処理に任せる。木が abovePreliminarySurface を使っていなければ（ネザー、エンドなど）、何もしない。
 */
public final class SurfaceFast {
    private static final int CACHE_LIMIT = 32;

    private SurfaceFast() {
    }

    /** ある地表ルール・高さの範囲に対する、飛ばしの計画。 */
    public static final class Plan {
        public final SurfaceDeepTable table;
        public final boolean verify;

        Plan(SurfaceDeepTable table, boolean verify) {
            this.table = table;
            this.verify = verify;
        }

        /** 表の値（確定していて、NONE なら null）。 */
        public BlockState stateAt(int y) {
            return (BlockState) table.state(y);
        }
    }

    private static final class Entry {
        final Plan plan;
        final String reason;

        Entry(Plan plan, String reason) {
            this.plan = plan;
            this.reason = reason;
        }
    }

    private static final class Key {
        final SurfaceRules.RuleSource rule;
        final int minY;
        final int maxY;
        final int genMinY;
        final int genDepth;

        Key(SurfaceRules.RuleSource rule, int minY, int maxY, int genMinY, int genDepth) {
            this.rule = rule;
            this.minY = minY;
            this.maxY = maxY;
            this.genMinY = genMinY;
            this.genDepth = genDepth;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key k = (Key) o;
            // 規則の木は深く比べると重いので、同じオブジェクトかどうかだけを見る（違うオブジェクトなら、別の表を作るだけ）。
            return rule == k.rule && minY == k.minY && maxY == k.maxY && genMinY == k.genMinY && genDepth == k.genDepth;
        }

        @Override
        public int hashCode() {
            return ((System.identityHashCode(rule) * 31 + minY) * 31 + maxY) * 31 + genMinY * 7 + genDepth;
        }
    }

    private static final ConcurrentHashMap<Key, Entry> CACHE = new ConcurrentHashMap<>();

    /**
     * buildSurface が作った文脈とルールを受けて、使えるなら計画をつけた包みのルールを返す。使えなければ元のルールのまま返す。
     */
    public static SurfaceRules.SurfaceRule wrap(
            SurfaceRules.RuleSource source, SurfaceRules.Context context, SurfaceRules.SurfaceRule real) {
        if (!KeiryoukaConfig.ENABLED || !KeiryoukaConfig.FAST_SURFACE) {
            return real;
        }
        SurfaceContextHooks hooks = (SurfaceContextHooks) (Object) context;
        Entry entry = entryFor(source, hooks.keiryouka$chunk(), hooks.keiryouka$genContext());
        if (entry.plan == null) {
            FastStats.fallback("surface_" + entry.reason);
            return real;
        }
        hooks.keiryouka$attach(entry.plan);
        FastStats.SURFACE_CHUNKS.increment();
        return new DeepSkipRule(real, entry.plan, hooks);
    }

    private static Entry entryFor(SurfaceRules.RuleSource source, ChunkAccess chunk, WorldGenerationContext gen) {
        Key key = new Key(source, chunk.getMinBuildHeight(), chunk.getMaxBuildHeight(), gen.getMinGenY(), gen.getGenDepth());
        Entry entry = CACHE.get(key);
        if (entry == null) {
            entry = build(key, gen);
            if (CACHE.size() >= CACHE_LIMIT) {
                CACHE.clear();
            }
            CACHE.putIfAbsent(key, entry);
        }
        return entry;
    }

    private static Entry build(Key key, WorldGenerationContext gen) {
        try {
            SurfaceDeepTable table = SurfaceDeepTable.build(translate(key.rule, gen), key.minY, key.maxY);
            if (!table.usesAbovePrelim()) {
                return new Entry(null, "not_applicable");
            }
            if (table.definiteCount() == 0) {
                return new Entry(null, "nothing_definite");
            }
            return new Entry(new Plan(table, KeiryoukaConfig.PARANOID), null);
        } catch (RuntimeException e) {
            return new Entry(null, "translate_failed");
        }
    }

    // ---- バニラの木 → 自前の木 ----

    private static SurfaceDeepTable.Rule translate(SurfaceRules.RuleSource rule, WorldGenerationContext gen) {
        if (rule instanceof SurfaceRules.SequenceRuleSource) {
            List<SurfaceDeepTable.Rule> rules = new ArrayList<>();
            for (SurfaceRules.RuleSource r : ((SurfaceRules.SequenceRuleSource) rule).sequence()) {
                rules.add(translate(r, gen));
            }
            return new SurfaceDeepTable.Seq(rules);
        }
        if (rule instanceof SurfaceRules.TestRuleSource) {
            SurfaceRules.TestRuleSource t = (SurfaceRules.TestRuleSource) rule;
            return new SurfaceDeepTable.Test(translate(t.ifTrue(), gen), translate(t.thenRun(), gen));
        }
        if (rule instanceof SurfaceRules.BlockRuleSource) {
            // バニラは BlockRuleSource.apply で rule を返し、rule.tryApply は state を返す。
            return new SurfaceDeepTable.Block(((SurfaceRules.BlockRuleSource) rule).rule().state());
        }
        return new SurfaceDeepTable.OpaqueRule();
    }

    private static SurfaceDeepTable.Cond translate(SurfaceRules.ConditionSource cond, WorldGenerationContext gen) {
        if (cond instanceof SurfaceRules.AbovePreliminarySurface) {
            return new SurfaceDeepTable.AbovePrelim();
        }
        if (cond instanceof SurfaceRules.NotConditionSource) {
            return new SurfaceDeepTable.Not(translate(((SurfaceRules.NotConditionSource) cond).target(), gen));
        }
        if (cond instanceof SurfaceRules.VerticalGradientConditionSource) {
            SurfaceRules.VerticalGradientConditionSource v = (SurfaceRules.VerticalGradientConditionSource) cond;
            return new SurfaceDeepTable.Gradient(v.trueAtAndBelow().resolveY(gen), v.falseAtAndAbove().resolveY(gen));
        }
        return new SurfaceDeepTable.OpaqueCond();
    }
}
