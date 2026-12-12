package io.github.napuruhusu.keiryouka.fast;

import io.github.napuruhusu.keiryouka.Keiryouka;
import io.github.napuruhusu.keiryouka.KeiryoukaConfig;
import io.github.napuruhusu.keiryouka.Probe;
import io.github.napuruhusu.keiryouka.core.CellClassifier;
import io.github.napuruhusu.keiryouka.core.DensityProgram;
import io.github.napuruhusu.keiryouka.mixin.BeardifierAccess;
import io.github.napuruhusu.keiryouka.mixin.NoiseBasedChunkGeneratorInvoker;
import io.github.napuruhusu.keiryouka.mixin.NoiseChunkAccess;
import io.github.napuruhusu.keiryouka.mixin.NoiseInterpolatorAccess;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * 地形の充填（NoiseBasedChunkGenerator.doFill）の高速版。結果はバニラとブロック単位で同じ。
 *
 * <p>バニラは、セル（4×8×4 ブロック）ごとにブロックの密度を補間で作り、水の計算・鉱脈の判定を通して、ブロックを書き込む。
 * 空気だけ（上空）や地面だけ（地下）のセルでも、128 ブロックぶん全部を計算する。この版は、セルの角点の範囲から
 * 「全ブロックが空気」「全ブロックが地面」と<strong>証明できた</strong>セルだけ、計算を省く。
 * 証明できないセルは、バニラと同じ手順でそのまま計算する。ブロックを書く順番もバニラと同じにして、
 * パレットの並びや高さマップも同じになるようにしている。
 *
 * <p>省く根拠（空気）: 密度が負なら、水の計算は水面より上では「空気」と答える。ただし水の計算は、近くの水脈の中心ごとの
 * 流体の高さで決まる。その高さは、海面・溶岩面（-54）・中心の列の地表の見積りのどれかより高くならない。
 * 中心の列は、チャンクの周囲 3×3 の範囲に限られるので、その地表の見積りの最大 +8 以上の高さなら、どの高さの流体とも
 * 圧力の項が負になり、必ず空気になる。
 */
public final class FastFill {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    /** 空気と言い切る高さの余裕（ブロック）。 */
    private static final int AIR_HEIGHT_MARGIN = 8;
    /** バニラの全体の流体の選び方にある、溶岩の面の高さ。 */
    private static final int LAVA_LEVEL = -54;
    /** 水脈の中心が取りうる位置を、4 ブロック刻み（地表の見積りの刻み）で覆う、チャンク端からの相対位置。 */
    private static final int[] CENTRE_OFFSETS = {-16, -12, -8, 0, 4, 8, 16, 20, 24};

    private static final AtomicBoolean LOGGED_ERROR = new AtomicBoolean();

    private FastFill() {
    }

    /**
     * @return 高速版で充填した（呼び出し側はバニラの処理を止める）なら true。false なら何も変えていないので、バニラの処理に任せる。
     */
    public static boolean tryFill(
            NoiseBasedChunkGenerator generator,
            NoiseBasedChunkGeneratorInvoker invoker,
            Blender blender,
            StructureManager structures,
            RandomState randomState,
            ChunkAccess chunk,
            int minCellY,
            int cellCountY) {
        if (!KeiryoukaConfig.ENABLED || !KeiryoukaConfig.FAST_FILL) {
            return false;
        }
        Plan plan;
        try {
            plan = Plan.create(generator, invoker, blender, structures, randomState, chunk);
        } catch (RuntimeException e) {
            // 準備の段階では、チャンクにまだ何も書いていない。バニラに任せる。
            FastStats.fallback("prepare-error " + e.getClass().getSimpleName());
            if (LOGGED_ERROR.compareAndSet(false, true)) {
                Keiryouka.LOGGER.error("[{}] fast fill could not prepare, using vanilla processing", Keiryouka.MOD_ID, e);
            }
            plan = null;
        }
        if (plan == null) {
            FastStats.CHUNKS_VANILLA.increment();
            return false;
        }
        fill(plan, chunk, minCellY, cellCountY);
        FastStats.CHUNKS_FAST.increment();
        return true;
    }

    // ---- 準備 ----

    /** 1チャンクぶんの、高速版で使う情報。 */
    private static final class Plan {
        NoiseChunk noiseChunk;
        NoiseChunkAccess access;
        Aquifer aquifer;
        BlockState defaultBlock;
        int cellWidth;
        int cellHeight;
        CellClassifier classifier;
        NoiseInterpolatorAccess[] interpolators;
        boolean[] used;
        int airFloor;

        static Plan create(
                NoiseBasedChunkGenerator generator,
                NoiseBasedChunkGeneratorInvoker invoker,
                Blender blender,
                StructureManager structures,
                RandomState randomState,
                ChunkAccess chunk) {
            if (generator.getClass() != NoiseBasedChunkGenerator.class) {
                return reject("generator-class");
            }
            if (blender != Blender.empty()) {
                return reject("blender");
            }
            // バニラの doFill も最初に同じことをする（すでにあればそれが返る）。
            NoiseChunk nc = chunk.getOrCreateNoiseChunk(c -> invoker.keiryouka$createNoiseChunk(c, structures, blender, randomState));
            if (!((Object) nc instanceof NoiseChunkRoots)) {
                return reject("no-roots");
            }
            NoiseChunkRoots roots = (NoiseChunkRoots) (Object) nc;
            if (roots.keiryoukaFinalDensity() == null) {
                return reject("no-roots");
            }
            NoiseGeneratorSettings settings = generator.generatorSettings().value();
            NoiseChunkAccess access = (NoiseChunkAccess) (Object) nc;

            int cw = access.keiryouka$cellWidth();
            int ch = access.keiryouka$cellHeight();
            if (cw <= 0 || ch <= 0 || 16 % cw != 0) {
                return reject("cell-size");
            }

            Aquifer aquifer = nc.aquifer();
            boolean airRule;
            if (settings.aquifersEnabled()) {
                if (aquifer.getClass() != Aquifer.NoiseBasedAquifer.class) {
                    return reject("aquifer-class");
                }
                airRule = true;
            } else {
                airRule = false; // 水の計算が無い設定: 空気の証明は使わない（地面だけ飛ばす）。
            }

            // 構造物が地形を変える項（Beardifier）は、中身がある間は範囲を言えないので、バニラに任せる。
            DensityFunctions.BeardifierOrMarker beardifier = access.keiryouka$beardifier();
            if (!(beardifier instanceof Beardifier)) {
                return reject("beardifier-type");
            }
            BeardifierAccess bf = (BeardifierAccess) (Object) beardifier;
            if (bf.keiryouka$pieceIterator().hasNext() || bf.keiryouka$junctionIterator().hasNext()) {
                return reject("structures");
            }

            List<NoiseChunk.NoiseInterpolator> list = access.keiryouka$interpolators();
            DensityTranslator.Result tr;
            try {
                tr = DensityTranslator.translate(
                        list,
                        roots.keiryoukaFinalDensity(),
                        roots.keiryoukaVeinToggle(),
                        roots.keiryoukaVeinRidged(),
                        settings.oreVeinsEnabled());
            } catch (DensityTranslator.Unsupported e) {
                return reject("translate " + e.getMessage());
            }
            DensityProgram program = tr.program;
            if (program.interpolatorCount() > list.size()) {
                return reject("interpolator-count");
            }

            Plan plan = new Plan();
            plan.noiseChunk = nc;
            plan.access = access;
            plan.aquifer = aquifer;
            plan.defaultBlock = settings.defaultBlock();
            plan.cellWidth = cw;
            plan.cellHeight = ch;
            plan.classifier = new CellClassifier(program, tr.density, tr.veins, tr.toggle, tr.ridged);
            int n = program.interpolatorCount();
            plan.interpolators = new NoiseInterpolatorAccess[n];
            plan.used = new boolean[n];
            for (int i = 0; i < n; i++) {
                plan.used[i] = program.usesInterpolator(i);
                plan.interpolators[i] = (NoiseInterpolatorAccess) (Object) list.get(i);
            }
            plan.airFloor = airRule ? airFloor(nc, chunk.getPos(), settings.seaLevel()) : Integer.MAX_VALUE;
            return plan;
        }

        private static Plan reject(String reason) {
            FastStats.fallback(reason);
            return null;
        }
    }

    /**
     * 「この高さ以上のセルなら、密度が負のとき水の計算が必ず空気と答える」高さ。使えないなら {@link Integer#MAX_VALUE}。
     * 水脈の中心が取りうる全部の列の、地表の見積りの最大値で決める。
     */
    private static int airFloor(NoiseChunk nc, ChunkPos pos, int seaLevel) {
        Probe.enter(Probe.Stage.FAST_AIRFLOOR);
        try {
            int top = Math.max(seaLevel, LAVA_LEVEL);
            int x0 = pos.getMinBlockX();
            int z0 = pos.getMinBlockZ();
            for (int dx : CENTRE_OFFSETS) {
                for (int dz : CENTRE_OFFSETS) {
                    int level = nc.preliminarySurfaceLevel(x0 + dx, z0 + dz);
                    if (level == Integer.MAX_VALUE) {
                        return Integer.MAX_VALUE; // 地表が見つからない列がある: 証明に使えない
                    }
                    top = Math.max(top, level);
                }
            }
            return top + AIR_HEIGHT_MARGIN;
        } finally {
            Probe.exit(Probe.Stage.FAST_AIRFLOOR);
        }
    }

    // ---- 充填 ----

    private static void fill(Plan plan, ChunkAccess chunk, int minCellY, int cellCountY) {
        final NoiseChunk nc = plan.noiseChunk;
        final Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        final Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        final ChunkPos chunkPos = chunk.getPos();
        final Writer writer = new Writer(plan, chunk, oceanFloor, surface, minCellY);
        final int cellW = plan.cellWidth;
        final int cellH = plan.cellHeight;
        final int cellsXZ = 16 / cellW;
        final int count = plan.interpolators.length;
        final double[] lo = new double[Math.max(1, count)];
        final double[] hi = new double[Math.max(1, count)];
        final double[][][] slice0 = new double[count][][];
        final double[][][] slice1 = new double[count][][];
        final boolean paranoid = KeiryoukaConfig.PARANOID;

        nc.initializeForFirstCellX();
        for (int cellX = 0; cellX < cellsXZ; cellX++) {
            nc.advanceCellX(cellX);
            for (int i = 0; i < count; i++) {
                if (plan.used[i]) {
                    slice0[i] = plan.interpolators[i].keiryouka$slice0();
                    slice1[i] = plan.interpolators[i].keiryouka$slice1();
                }
            }
            for (int cellZ = 0; cellZ < cellsXZ; cellZ++) {
                for (int cellY = cellCountY - 1; cellY >= 0; cellY--) {
                    int yMin = (minCellY + cellY) * cellH;
                    Probe.enter(Probe.Stage.FAST_CLASSIFY);
                    int kind;
                    try {
                        kind = classify(plan, slice0, slice1, lo, hi, cellZ, cellY, yMin);
                    } finally {
                        Probe.exit(Probe.Stage.FAST_CLASSIFY);
                    }
                    if (kind == CellClassifier.AIR && yMin < plan.airFloor) {
                        FastStats.CELLS_AIR_DENIED.increment();
                        kind = CellClassifier.MIXED;
                    }
                    switch (kind) {
                        case CellClassifier.AIR:
                            FastStats.CELLS_AIR.increment();
                            if (paranoid) {
                                writer.exactCell(cellX, cellZ, cellY, CellClassifier.AIR);
                            }
                            break;
                        case CellClassifier.SOLID:
                            FastStats.CELLS_SOLID.increment();
                            if (paranoid) {
                                writer.exactCell(cellX, cellZ, cellY, CellClassifier.SOLID);
                            } else {
                                Probe.enter(Probe.Stage.FAST_SOLID);
                                try {
                                    writer.solidCell(cellX, cellZ, cellY);
                                } finally {
                                    Probe.exit(Probe.Stage.FAST_SOLID);
                                }
                            }
                            break;
                        default:
                            FastStats.CELLS_MIXED.increment();
                            writer.exactCell(cellX, cellZ, cellY, CellClassifier.MIXED);
                            break;
                    }
                }
            }
            nc.swapSlices();
        }
        nc.stopInterpolation();
    }

    /** セルの8つの角点から、補間器ごとの最小・最大を集めて分類する。 */
    private static int classify(Plan plan, double[][][] slice0, double[][][] slice1, double[] lo, double[] hi, int cz, int cy, int yMin) {
        final int count = plan.interpolators.length;
        for (int i = 0; i < count; i++) {
            if (!plan.used[i]) {
                continue;
            }
            double[][] a = slice0[i];
            double[][] b = slice1[i];
            double v0 = a[cz][cy];
            double v1 = a[cz + 1][cy];
            double v2 = b[cz][cy];
            double v3 = b[cz + 1][cy];
            double v4 = a[cz][cy + 1];
            double v5 = a[cz + 1][cy + 1];
            double v6 = b[cz][cy + 1];
            double v7 = b[cz + 1][cy + 1];
            lo[i] = Math.min(Math.min(Math.min(v0, v1), Math.min(v2, v3)), Math.min(Math.min(v4, v5), Math.min(v6, v7)));
            hi[i] = Math.max(Math.max(Math.max(v0, v1), Math.max(v2, v3)), Math.max(Math.max(v4, v5), Math.max(v6, v7)));
        }
        return plan.classifier.classify(lo, hi, yMin, yMin + plan.cellHeight - 1, true);
    }

    /** ブロックの書き込み側。バニラの手順（書く順番・呼ぶ関数）を、そのまま再現する。 */
    private static final class Writer {
        private final Plan plan;
        private final NoiseChunk nc;
        private final ChunkAccess chunk;
        private final Heightmap oceanFloor;
        private final Heightmap surface;
        private final int minCellY;
        private final int minX;
        private final int minZ;
        private final boolean debugVoid;
        private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
        private int sectionIndex = Integer.MIN_VALUE;
        private LevelChunkSection section;
        /** 高さマップの「最初の空き」の控え（列ごと）。更新を呼ぶ前に、呼んでも変わらないと分かる場合を飛ばすために使う。 */
        private final int[] oceanTop = new int[256];
        private final int[] surfaceTop = new int[256];

        Writer(Plan plan, ChunkAccess chunk, Heightmap oceanFloor, Heightmap surface, int minCellY) {
            this.plan = plan;
            this.nc = plan.noiseChunk;
            this.chunk = chunk;
            this.oceanFloor = oceanFloor;
            this.surface = surface;
            this.minCellY = minCellY;
            this.minX = chunk.getPos().getMinBlockX();
            this.minZ = chunk.getPos().getMinBlockZ();
            this.debugVoid = SharedConstants.debugVoidTerrain(chunk.getPos());
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    oceanTop[z * 16 + x] = oceanFloor.getFirstAvailable(x, z);
                    surfaceTop[z * 16 + x] = surface.getFirstAvailable(x, z);
                }
            }
        }

        /**
         * 2つの高さマップの更新（バニラは、書いたブロックごとに必ず呼ぶ）。
         * 高さマップの更新は、y が「最初の空き - 2」以下なら何もせず false を返す。その場合の呼び出しは省く。
         * 控えは、高さマップを変えた（true が返った）ときだけ読み直す。この充填の間、高さマップを変えるのはここだけ。
         */
        private void updateHeightmaps(int localX, int y, int localZ, BlockState state) {
            int column = localZ * 16 + localX;
            if (y > oceanTop[column] - 2 && oceanFloor.update(localX, y, localZ, state)) {
                oceanTop[column] = oceanFloor.getFirstAvailable(localX, localZ);
            }
            if (y > surfaceTop[column] - 2 && surface.update(localX, y, localZ, state)) {
                surfaceTop[column] = surface.getFirstAvailable(localX, localZ);
            }
        }

        private LevelChunkSection sectionAt(int y) {
            int index = chunk.getSectionIndex(y);
            if (index != sectionIndex) {
                sectionIndex = index;
                section = chunk.getSection(index);
            }
            return section;
        }

        /** 地面だけと分かったセル: 全ブロックが標準の地面ブロック。バニラと同じ順（y 上から、x、z）で書く。 */
        void solidCell(int cellX, int cellZ, int cellY) {
            final BlockState state = plan.defaultBlock;
            if (state == AIR || debugVoid) {
                return;
            }
            final int cw = plan.cellWidth;
            final int ch = plan.cellHeight;
            for (int ly = ch - 1; ly >= 0; ly--) {
                int y = (minCellY + cellY) * ch + ly;
                int localY = y & 15;
                LevelChunkSection s = sectionAt(y);
                for (int lx = 0; lx < cw; lx++) {
                    int x = minX + cellX * cw + lx;
                    int localX = x & 15;
                    for (int lz = 0; lz < cw; lz++) {
                        int z = minZ + cellZ * cw + lz;
                        int localZ = z & 15;
                        s.setBlockState(localX, localY, localZ, state, false);
                        updateHeightmaps(localX, y, localZ, state);
                    }
                }
            }
        }

        /**
         * バニラと同じ手順で、1セルを計算して書く。
         *
         * @param expect {@link CellClassifier#AIR}/{@link CellClassifier#SOLID} なら、全ブロックの結果がそうなることを確かめて、
         *               食い違いを数える（自己点検）。書くのは常にバニラの結果。{@link CellClassifier#MIXED} なら確かめない。
         */
        void exactCell(int cellX, int cellZ, int cellY, int expect) {
            final int cw = plan.cellWidth;
            final int ch = plan.cellHeight;
            nc.selectCellYZ(cellY, cellZ);
            long mismatches = 0;
            for (int ly = ch - 1; ly >= 0; ly--) {
                int y = (minCellY + cellY) * ch + ly;
                int localY = y & 15;
                LevelChunkSection s = sectionAt(y);
                nc.updateForY(y, (double) ly / (double) ch);
                for (int lx = 0; lx < cw; lx++) {
                    int x = minX + cellX * cw + lx;
                    int localX = x & 15;
                    nc.updateForX(x, (double) lx / (double) cw);
                    for (int lz = 0; lz < cw; lz++) {
                        int z = minZ + cellZ * cw + lz;
                        int localZ = z & 15;
                        nc.updateForZ(z, (double) lz / (double) cw);
                        BlockState state = plan.access.keiryouka$getInterpolatedState();
                        if (expect != CellClassifier.MIXED) {
                            boolean ok = expect == CellClassifier.AIR ? state == AIR : state == null;
                            if (!ok) {
                                mismatches++;
                                FastStats.detail("chunk " + chunk.getPos() + " cell x=" + cellX + " y=" + cellY + " z=" + cellZ
                                        + " block " + x + "," + y + "," + z + " expected " + (expect == CellClassifier.AIR ? "air" : "solid")
                                        + " got " + state);
                            }
                        }
                        if (state == null) {
                            state = plan.defaultBlock;
                        }
                        if (state != AIR && !debugVoid) {
                            s.setBlockState(localX, localY, localZ, state, false);
                            updateHeightmaps(localX, y, localZ, state);
                            if (plan.aquifer.shouldScheduleFluidUpdate() && !state.getFluidState().isEmpty()) {
                                scratch.set(x, y, z);
                                chunk.markPosForPostprocessing(scratch);
                            }
                        }
                    }
                }
            }
            if (expect != CellClassifier.MIXED) {
                FastStats.PARANOID_CELLS.increment();
                if (mismatches > 0) {
                    FastStats.PARANOID_MISMATCH.add(mismatches);
                }
            }
        }
    }
}
