package io.github.napuruhusu.keiryouka;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 計測用の数え上げ。Mixin が実際に効いていることの確認と、チャンク生成の各工程にかかる時間の計測に使う。
 * Mixin クラスから直接触れられるように、Mixin のパッケージの外に置く。
 *
 * <p>何も変えない計測だけの仕組みで、地形・地物の出力には触れない。ワールドが生成される各スレッドから呼ばれるので、
 * 集計は {@link LongAdder} で行い、開始時刻はスレッドごとに持つ。
 */
public final class Probe {
    /** 生成された NoiseChunk（地形密度の計算単位。1チャンクにつき1つ）の数。 */
    public static final AtomicLong NOISE_CHUNKS = new AtomicLong();

    /** チャンク生成の工程。名前は出力ファイルにそのまま書く。 */
    public enum Stage {
        /** NoiseChunk の作成（ルーターを包み直す処理を含む）。バイオームの工程の中で最初に走る。 */
        NOISE_CHUNK_INIT("noise_chunk_init", true, false, false),
        STRUCTURE_STARTS("structure_starts", true, false, false),
        STRUCTURE_REFERENCES("structure_references", true, false, false),
        BIOMES("biomes", true, false, false),
        /** 地形密度の計算とブロックの配置（NoiseBasedChunkGenerator.doFill 全体）。 */
        NOISE_FILL("noise_fill", true, false, false),
        /** doFill のうち、角点（4×8×4 ブロックの格子の頂点）の密度を計算する部分。ノイズの計算の大半はここ。 */
        NOISE_CORNERS("noise_corners", false, true, false),
        /** doFill のうち、セルを選んで、セル内のブロックごとの値を補間で作る部分。 */
        NOISE_CELLS("noise_cells", false, true, false),
        /** 地表の高さの見積り（水の計算が使う）。doFill の中・外すべて。 */
        PRELIM_SURFACE("prelim_surface", false, false, false),
        /** 同じ見積りのうち、doFill の中で呼ばれたもの。 */
        PRELIM_IN_FILL("prelim_in_fill", false, true, false),
        /** 水の計算: 水脈の中心ごとの流体の決定（中心ごとに1回）。 */
        AQUIFER_FLUID("aquifer_fluid", false, true, false),
        /** ブロックごとの処理（64回に1回だけ測って、64倍に換算する）。密度が正（地面）のブロック。 */
        SUBSTANCE_SOLID("substance_solid", false, true, true),
        /** 同じく、密度が0以下（空気・水・洞窟）のブロックの水の計算。 */
        SUBSTANCE_OPEN("substance_open", false, true, true),
        /** ブロックごとの状態の決定（水の計算と鉱脈の判定を含む全体）。 */
        BLOCK_STATE("block_state", false, true, true),
        /** セクションへのブロックの書き込み。 */
        SET_BLOCK("set_block", false, true, true),
        /** 高さマップの更新。 */
        HEIGHTMAP("heightmap", false, true, true),
        /** 高速化: セルの角点の範囲を集めて、空気・地面・どちらとも言えないに分類する。 */
        FAST_CLASSIFY("fast_classify", false, true, false),
        /** 高速化: 「空気と言い切れる高さ」を求める（周辺の地表の見積りを集める）。 */
        FAST_AIRFLOOR("fast_airfloor", false, true, false),
        /** 高速化: 地面だけのセルへのブロックの書き込み。 */
        FAST_SOLID("fast_solid", false, true, false),
        SURFACE("surface", true, false, false),
        CARVERS("carvers", true, false, false),
        FEATURES("features", true, false, false),
        /** 光の計算（光専用のスレッドで走る）。 */
        LIGHT("light", true, false, false);

        public final String label;
        /** このスレッド CPU 時間も測る（呼び出し回数が少ない工程だけ。細かい工程は壁時計だけ）。 */
        final boolean cpuTimed;
        /** doFill の中で呼ばれたときだけ数える（高さの問い合わせなど、doFill の外の呼び出しを除く）。 */
        final boolean onlyInsideFill;
        /** 呼び出しが多すぎる工程。{@link #SAMPLE_PERIOD} 回に1回だけ時間を測り、回数と時間をその倍で換算する。 */
        final boolean sampled;
        final LongAdder calls = new LongAdder();
        final LongAdder wallNanos = new LongAdder();
        final LongAdder cpuNanos = new LongAdder();

        Stage(String label, boolean cpuTimed, boolean onlyInsideFill, boolean sampled) {
            this.label = label;
            this.cpuTimed = cpuTimed;
            this.onlyInsideFill = onlyInsideFill;
            this.sampled = sampled;
        }
    }

    private static final int SAMPLE_PERIOD = 64;
    private static final int SAMPLE_MASK = SAMPLE_PERIOD - 1;

    private static final Stage[] STAGES = Stage.values();
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean CPU_TIME = THREADS.isCurrentThreadCpuTimeSupported();

    private static final class ThreadState {
        boolean filling;
        final long[] wallStart = new long[STAGES.length];
        final long[] cpuStart = new long[STAGES.length];
        final int[] counts = new int[STAGES.length];
    }

    private static final ThreadLocal<ThreadState> STATE = ThreadLocal.withInitial(ThreadState::new);

    private Probe() {
    }

    private static long cpuNow() {
        return CPU_TIME ? THREADS.getCurrentThreadCpuTime() : 0L;
    }

    /** 工程の開始。同じスレッドで同じ工程が入れ子になることはない（途中で例外が出たら、その回は数えない）。 */
    public static void enter(Stage stage) {
        ThreadState state = STATE.get();
        int i = stage.ordinal();
        if (stage.onlyInsideFill && !state.filling) {
            state.wallStart[i] = 0L;
            return;
        }
        if (stage.sampled && (++state.counts[i] & SAMPLE_MASK) != 0) {
            state.wallStart[i] = 0L;
            return;
        }
        if (stage == Stage.NOISE_FILL) {
            state.filling = true;
        }
        state.cpuStart[i] = stage.cpuTimed ? cpuNow() : 0L;
        state.wallStart[i] = System.nanoTime();
    }

    /** 工程の終わり。 */
    public static void exit(Stage stage) {
        ThreadState state = STATE.get();
        int i = stage.ordinal();
        long begin = state.wallStart[i];
        if (stage == Stage.NOISE_FILL) {
            state.filling = false;
        }
        if (begin == 0L) {
            return;
        }
        state.wallStart[i] = 0L;
        long elapsed = System.nanoTime() - begin;
        if (stage.sampled) {
            stage.wallNanos.add(elapsed * SAMPLE_PERIOD);
            stage.calls.add(SAMPLE_PERIOD);
            return;
        }
        stage.wallNanos.add(elapsed);
        if (stage.cpuTimed) {
            stage.cpuNanos.add(cpuNow() - state.cpuStart[i]);
        }
        stage.calls.increment();
    }

    /** いまの集計を、工程ごとに {回数, 壁時計 ns, CPU ns} の並びで返す。2つの時点の差で、その間の値が分かる。 */
    public static long[] snapshot() {
        long[] result = new long[STAGES.length * 3];
        for (int i = 0; i < STAGES.length; i++) {
            result[i * 3] = STAGES[i].calls.sum();
            result[i * 3 + 1] = STAGES[i].wallNanos.sum();
            result[i * 3 + 2] = STAGES[i].cpuNanos.sum();
        }
        return result;
    }

    /** {@link #snapshot()} の2点の差を、出力ファイルの行にする: {@code stage <phase> <name> calls N wall_ms X cpu_ms Y}。 */
    public static String describe(String phase, long[] from, long[] to) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < STAGES.length; i++) {
            long calls = to[i * 3] - from[i * 3];
            double wallMs = (to[i * 3 + 1] - from[i * 3 + 1]) / 1_000_000.0;
            String cpu = STAGES[i].cpuTimed
                    ? String.format(java.util.Locale.ROOT, "%.1f", (to[i * 3 + 2] - from[i * 3 + 2]) / 1_000_000.0)
                    : "-";
            sb.append("# stage ").append(phase).append(' ').append(STAGES[i].label)
                    .append(" calls ").append(calls)
                    .append(String.format(java.util.Locale.ROOT, " wall_ms %.1f", wallMs))
                    .append(" cpu_ms ").append(cpu).append('\n');
        }
        return sb.toString();
    }

    // ---- 補間器ごとの角点の計算時間（どの補間器が重いかを見るための計測） ----

    private static final Map<String, LongAdder[]> INTERPOLATORS = new ConcurrentHashMap<>();
    private static final ThreadLocal<long[]> INTERPOLATOR_START = ThreadLocal.withInitial(() -> new long[1]);

    /** 角点の計算（NOISE_CORNERS）の最中の、補間器 1 本ぶんの充填の開始。 */
    public static void interpolatorBegin() {
        ThreadState state = STATE.get();
        INTERPOLATOR_START.get()[0] = state.wallStart[Stage.NOISE_CORNERS.ordinal()] != 0L ? System.nanoTime() : 0L;
    }

    /** 同じく終わり。{@code key} は補間器の中身を見分ける名前（種類と宣言上の範囲）。 */
    public static void interpolatorEnd(Object wrapped, double min, double max) {
        long[] start = INTERPOLATOR_START.get();
        if (start[0] == 0L) {
            return;
        }
        long elapsed = System.nanoTime() - start[0];
        start[0] = 0L;
        String key = wrapped.getClass().getSimpleName() + String.format(java.util.Locale.ROOT, "[%.3f..%.3f]", min, max);
        LongAdder[] counters = INTERPOLATORS.computeIfAbsent(key, k -> new LongAdder[] {new LongAdder(), new LongAdder()});
        counters[0].increment();
        counters[1].add(elapsed);
    }

    /** 補間器ごとの集計（全期間の合計）を、出力ファイルの行にする。 */
    public static String describeInterpolators() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, LongAdder[]> e : new TreeMap<>(INTERPOLATORS).entrySet()) {
            sb.append("# interp ").append(e.getKey().replace(' ', '_')).append(" calls ").append(e.getValue()[0].sum())
                    .append(String.format(java.util.Locale.ROOT, " wall_ms %.1f", e.getValue()[1].sum() / 1_000_000.0)).append('\n');
        }
        return sb.toString();
    }
}
