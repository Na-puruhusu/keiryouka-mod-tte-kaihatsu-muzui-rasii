package io.github.napuruhusu.keiryouka.fast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;

/** 高速化の実績の数え上げ。検証の出力に書き出して、「本当に高速版が使われたか」「バニラと食い違わなかったか」を見る。 */
public final class FastStats {
    public static final LongAdder CHUNKS_FAST = new LongAdder();
    public static final LongAdder CHUNKS_VANILLA = new LongAdder();
    public static final LongAdder CELLS_AIR = new LongAdder();
    public static final LongAdder CELLS_SOLID = new LongAdder();
    public static final LongAdder CELLS_MIXED = new LongAdder();
    /** 空気だと証明できたが、水の計算が空気と答える高さと言い切れず、バニラの処理に回したセル。 */
    public static final LongAdder CELLS_AIR_DENIED = new LongAdder();
    /** 自己点検（PARANOID）でバニラの処理と照らし合わせたセルの数と、食い違った数。 */
    public static final LongAdder PARANOID_CELLS = new LongAdder();
    public static final LongAdder PARANOID_MISMATCH = new LongAdder();

    /** 地表の高速化を使ったチャンク。 */
    public static final LongAdder SURFACE_CHUNKS = new LongAdder();
    /** 地表の処理で、ブロックを1つずつ見た回数と、そのうち飛ばした回数（列の切り替えのときにまとめて足すので、最後の1列ぶんは入らない）。 */
    public static final LongAdder SURFACE_Y_VISITED = new LongAdder();
    public static final LongAdder SURFACE_Y_SKIPPED = new LongAdder();
    /** 自己点検（PARANOID）で、飛ばせると判定したブロックをバニラのルールで評価して照らした数と、食い違った数。 */
    public static final LongAdder SURFACE_VERIFIED = new LongAdder();
    public static final LongAdder SURFACE_MISMATCH = new LongAdder();

    private static final Map<String, LongAdder> FALLBACKS = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<String> DETAILS = new ConcurrentLinkedQueue<>();
    private static final int MAX_DETAILS = 20;

    private FastStats() {
    }

    /** 高速版に回せなかった理由を数える（バニラの処理で済ませる）。 */
    public static void fallback(String reason) {
        FALLBACKS.computeIfAbsent(reason, k -> new LongAdder()).increment();
    }

    /** 食い違いの詳細（最初の数件だけ残す）。 */
    public static void detail(String text) {
        if (DETAILS.size() < MAX_DETAILS) {
            DETAILS.add(text);
        }
    }

    /** 出力ファイルに書く行。 */
    public static List<String> describe() {
        List<String> lines = new ArrayList<>();
        lines.add("# fast chunks_fast " + CHUNKS_FAST.sum() + " chunks_vanilla " + CHUNKS_VANILLA.sum()
                + " cells_air " + CELLS_AIR.sum() + " cells_solid " + CELLS_SOLID.sum() + " cells_mixed " + CELLS_MIXED.sum()
                + " cells_air_denied " + CELLS_AIR_DENIED.sum());
        lines.add("# paranoid " + (io.github.napuruhusu.keiryouka.KeiryoukaConfig.PARANOID ? "on" : "off")
                + " cells " + PARANOID_CELLS.sum() + " mismatches " + PARANOID_MISMATCH.sum());
        lines.add("# surface chunks_fast " + SURFACE_CHUNKS.sum() + " y_visited " + SURFACE_Y_VISITED.sum()
                + " y_skipped " + SURFACE_Y_SKIPPED.sum() + " verified " + SURFACE_VERIFIED.sum()
                + " mismatches " + SURFACE_MISMATCH.sum());
        for (Map.Entry<String, LongAdder> e : new TreeMap<>(FALLBACKS).entrySet()) {
            lines.add("# fast_fallback " + e.getKey().replace('\n', ' ') + " " + e.getValue().sum());
        }
        for (String d : DETAILS) {
            lines.add("# paranoid_detail " + d.replace('\n', ' '));
        }
        return lines;
    }
}
