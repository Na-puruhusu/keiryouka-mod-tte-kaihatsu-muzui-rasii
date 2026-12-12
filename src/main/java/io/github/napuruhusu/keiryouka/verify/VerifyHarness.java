package io.github.napuruhusu.keiryouka.verify;

import io.github.napuruhusu.keiryouka.Keiryouka;
import io.github.napuruhusu.keiryouka.KeiryoukaConfig;
import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 検証ハーネス。サーバーが起動したあと、決まったチャンクを決まった順に生成して、ブロックの指紋をファイルに書き出す。
 *
 * <p>バニラ処理（{@code KEIRYOUKA_ENABLED=false}）で作った指紋と、最適化を入れて作った指紋を比べれば、
 * 「出力がバニラとブロック単位で同じか」を調べられる。比べる単位は2つ（詳しくは {@link VerifyPlan}）。
 * <ul>
 *   <li>{@code T}（地形）: 地形・表面・洞窟の掘り込みまで（ChunkStatus.CARVERS。1.20.1 では地物の前の最後の段階）。
 *       周りのチャンクの生成順に影響されないので、バニラ同士でも毎回まったく同じになるはず。</li>
 *   <li>{@code F}（地物）: 木や鉱石などの地物まで（ChunkStatus.FEATURES）。地物は隣のチャンクにはみ出して置かれる。
 *       そのため生成の順を固定し、1チャンクずつ順に作る。</li>
 * </ul>
 *
 * <p>サーバーは止めずに、1ティックにつき数十ミリ秒ぶんだけ進める。生成の待ち中も、サーバーは普通に回り続ける。
 *
 * <p>出力は {@code # } で始まる説明行と、{@code 種別 cx cz 指紋} の行。最後の {@code # done} 行があれば最後まで終わっている。
 */
public final class VerifyHarness {
    private static final Logger LOGGER = Keiryouka.LOGGER;
    /** 1ティックで検証に使ってよい時間。長すぎるとサーバーが追いつけなくなる。 */
    private static final long TICK_BUDGET_NANOS = 35_000_000L;
    private static final long LOG_INTERVAL_NANOS = 10_000_000_000L;

    private MinecraftServer server;
    private ServerLevel level;
    private List<VerifyPlan.Target> targets;
    private int next;
    private BufferedWriter out;
    private boolean finished;
    private boolean halt;

    private long startNanos;
    private long lastLogNanos;
    private long terrainNanos;
    private long featuresNanos;
    private int terrainCount;
    private int featuresCount;

    /** 工程ごとの時間の集計を取る時点: 開始、地形の前半の終わり、地形の終わり、最後。 */
    private int terrainTargets;
    private int processed;
    private long[] snapStart;
    private long[] snapTerrainMid;
    private long[] snapTerrainEnd;

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (server != null) {
            return;
        }
        try {
            server = event.getServer();
            level = server.overworld();
            halt = KeiryoukaConfig.flag("keiryouka.verify.halt", "KEIRYOUKA_VERIFY_HALT", true);
            int range = KeiryoukaConfig.integer("keiryouka.verify.range", "KEIRYOUKA_VERIFY_RANGE", 1500);
            int terrainPatches = KeiryoukaConfig.integer("keiryouka.verify.terrain.patches", "KEIRYOUKA_VERIFY_TERRAIN_PATCHES", 6);
            int terrainSize = KeiryoukaConfig.integer("keiryouka.verify.terrain.size", "KEIRYOUKA_VERIFY_TERRAIN_SIZE", 16);
            int featuresPatches = KeiryoukaConfig.integer("keiryouka.verify.features.patches", "KEIRYOUKA_VERIFY_FEATURES_PATCHES", 3);
            int featuresSize = KeiryoukaConfig.integer("keiryouka.verify.features.size", "KEIRYOUKA_VERIFY_FEATURES_SIZE", 8);

            long seed = level.getSeed();
            targets = VerifyPlan.plan(seed, terrainPatches, terrainSize, featuresPatches, featuresSize, range);
            long hashed = targets.stream().filter(VerifyPlan.Target::hashed).count();

            Path path = Path.of(KeiryoukaConfig.VERIFY_OUT);
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            out = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
            out.write("# keiryouka-verify 3\n");
            out.write("# seed " + seed + "\n");
            out.write("# enabled " + KeiryoukaConfig.ENABLED + "\n");
            out.write("# fastfill " + KeiryoukaConfig.FAST_FILL + " paranoid " + KeiryoukaConfig.PARANOID + "\n");
            out.write("# fastsurface " + KeiryoukaConfig.FAST_SURFACE + "\n");
            out.write("# terrain_patches " + terrainPatches + " size " + terrainSize + "\n");
            out.write("# features_patches " + featuresPatches + " size " + featuresSize + "\n");
            out.write("# requests " + targets.size() + "\n");
            out.write("# targets " + hashed + "\n");
            out.flush();

            terrainTargets = (int) targets.stream().filter(t -> t.stage() == VerifyPlan.TERRAIN).count();
            snapStart = Probe.snapshot();
            startNanos = System.nanoTime();
            lastLogNanos = startNanos;
            LOGGER.info("[{}] verification started: seed={}, enabled={}, requests={}, hashed={}",
                    Keiryouka.MOD_ID, seed, KeiryoukaConfig.ENABLED, targets.size(), hashed);
        } catch (Throwable t) {
            fail(t);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || targets == null || finished) {
            return;
        }
        try {
            long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
            do {
                if (next >= targets.size()) {
                    finish();
                    return;
                }
                process(targets.get(next++));
            } while (System.nanoTime() < deadline);

            long now = System.nanoTime();
            if (now - lastLogNanos >= LOG_INTERVAL_NANOS) {
                lastLogNanos = now;
                LOGGER.info("[{}] verification progress: {}/{}", Keiryouka.MOD_ID, next, targets.size());
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void process(VerifyPlan.Target target) throws IOException {
        boolean terrain = target.stage() == VerifyPlan.TERRAIN;
        // 地形は「掘り込みまで」で止める。それより先（地物）は、隣のチャンクの生成を引き起こすので頼まない。
        // 地物は、頼んだチャンクの地物だけを作る（隣は掘り込みまでしか進めない）。1つずつ頼み、終わるまで待つので、
        // 地物を置く順は計画のとおりに決まる。
        ChunkStatus status = terrain ? ChunkStatus.CARVERS : ChunkStatus.FEATURES;

        long begin = System.nanoTime();
        ChunkAccess chunk = level.getChunkSource().getChunk(target.cx(), target.cz(), status, true);
        long took = System.nanoTime() - begin;
        if (chunk == null) {
            throw new IllegalStateException("chunk was not generated: " + target);
        }

        if (target.hashed()) {
            long hash = hash(chunk);
            out.write(target.stage() + " " + target.cx() + " " + target.cz() + " " + String.format("%016x", hash) + "\n");
        }

        if (terrain) {
            terrainNanos += took;
            terrainCount++;
        } else {
            featuresNanos += took;
            featuresCount++;
        }

        // 工程ごとの時間は、地形の前半（JIT の暖機を含む）、後半（落ち着いた状態）、地物の段階に分けて出す。
        processed++;
        if (terrainTargets >= 2 && processed == terrainTargets / 2) {
            snapTerrainMid = Probe.snapshot();
        }
        if (terrainTargets >= 1 && processed == terrainTargets) {
            snapTerrainEnd = Probe.snapshot();
        }
    }

    /** チャンクの全ブロックを、下の段から順に混ぜる。ブロックは登録番号で表す。 */
    private static long hash(ChunkAccess chunk) {
        long hash = BlockHash.start();
        for (LevelChunkSection section : chunk.getSections()) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        hash = BlockHash.mix(hash, Block.getId(section.getBlockState(x, y, z)));
                    }
                }
            }
        }
        return hash;
    }

    private void finish() throws IOException {
        finished = true;
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        out.write("# noise_chunks " + Probe.NOISE_CHUNKS.get() + "\n");
        out.write("# terrain_chunks " + terrainCount + " ms " + terrainNanos / 1_000_000L + "\n");
        out.write("# features_chunks " + featuresCount + " ms " + featuresNanos / 1_000_000L + "\n");
        out.write("# elapsed_ms " + elapsedMs + "\n");
        writeStages();
        out.write(Probe.describeInterpolators());
        for (String line : io.github.napuruhusu.keiryouka.fast.FastStats.describe()) {
            out.write(line + "\n");
        }
        out.write("# done\n");
        out.flush();
        out.close();
        LOGGER.info("[{}] verification finished: {} requests in {} ms (noise_chunks={})",
                Keiryouka.MOD_ID, targets.size(), elapsedMs, Probe.NOISE_CHUNKS.get());
        exit(0);
    }

    /** 工程ごとの時間（呼び出し回数・壁時計・CPU）。T1=地形の前半、T2=地形の後半、F=地物の段階。 */
    private void writeStages() throws IOException {
        long[] end = Probe.snapshot();
        if (snapTerrainMid != null && snapTerrainEnd != null) {
            out.write(Probe.describe("T1", snapStart, snapTerrainMid));
            out.write(Probe.describe("T2", snapTerrainMid, snapTerrainEnd));
            out.write(Probe.describe("F", snapTerrainEnd, end));
        } else {
            out.write(Probe.describe("ALL", snapStart, end));
        }
    }

    private void fail(Throwable t) {
        finished = true;
        LOGGER.error("[{}] verification failed", Keiryouka.MOD_ID, t);
        try {
            if (out != null) {
                out.write("# error " + t + "\n");
                out.flush();
                out.close();
            }
        } catch (IOException ignored) {
            // 書けないときは、ログに出した内容で判断する。
        }
        exit(1);
    }

    private void exit(int code) {
        System.out.flush();
        System.err.flush();
        if (halt || code != 0) {
            // ワールドの保存を待たずに止める。検証用のワールドは使い捨てで、結果はもうファイルに書いてある。
            Runtime.getRuntime().halt(code);
        } else if (server != null) {
            server.halt(false);
        }
    }
}
