package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 何も変えない計測用の Mixin。NoiseChunk が作られた回数と、地形密度の計算の内訳（角点・セル）の時間を測る。
 * 地形には触れない。Mixin の設定・refmap・製品版 jar での名前変換が正しく働いていることを、CI で確かめる役も兼ねる。
 */
@Mixin(NoiseChunk.class)
public abstract class MixinNoiseChunkProbe {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void keiryouka$countNoiseChunks(CallbackInfo ci) {
        Probe.NOISE_CHUNKS.incrementAndGet();
    }

    // NoiseChunk の作成（チャンク生成で使う入口）。コンストラクターの先頭への差し込みは避けて、呼び出し口で測る。
    @Inject(method = "forChunk", at = @At("HEAD"))
    private static void keiryouka$forChunkBegin(CallbackInfoReturnable<NoiseChunk> cir) {
        Probe.enter(Probe.Stage.NOISE_CHUNK_INIT);
    }

    @Inject(method = "forChunk", at = @At("RETURN"))
    private static void keiryouka$forChunkEnd(CallbackInfoReturnable<NoiseChunk> cir) {
        Probe.exit(Probe.Stage.NOISE_CHUNK_INIT);
    }

    // 角点の計算: 最初の列と、セルの列を進めるたびの列。
    @Inject(method = "initializeForFirstCellX", at = @At("HEAD"))
    private void keiryouka$cornersFirstBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.NOISE_CORNERS);
    }

    @Inject(method = "initializeForFirstCellX", at = @At("RETURN"))
    private void keiryouka$cornersFirstEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.NOISE_CORNERS);
    }

    @Inject(method = "advanceCellX", at = @At("HEAD"))
    private void keiryouka$cornersAdvanceBegin(int cellX, CallbackInfo ci) {
        Probe.enter(Probe.Stage.NOISE_CORNERS);
    }

    @Inject(method = "advanceCellX", at = @At("RETURN"))
    private void keiryouka$cornersAdvanceEnd(int cellX, CallbackInfo ci) {
        Probe.exit(Probe.Stage.NOISE_CORNERS);
    }

    // セルの選択: 8つの角から、セル内のブロックごとの値を補間で作る。
    @Inject(method = "selectCellYZ", at = @At("HEAD"))
    private void keiryouka$cellsBegin(int cellY, int cellZ, CallbackInfo ci) {
        Probe.enter(Probe.Stage.NOISE_CELLS);
    }

    @Inject(method = "selectCellYZ", at = @At("RETURN"))
    private void keiryouka$cellsEnd(int cellY, int cellZ, CallbackInfo ci) {
        Probe.exit(Probe.Stage.NOISE_CELLS);
    }

    // 地表の高さの見積り（水の計算が使う）。キャッシュに無かったときだけ走る。
    @Inject(method = "computePreliminarySurfaceLevel", at = @At("HEAD"))
    private void keiryouka$prelimBegin(long pos, CallbackInfoReturnable<Integer> cir) {
        Probe.enter(Probe.Stage.PRELIM_SURFACE);
        Probe.enter(Probe.Stage.PRELIM_IN_FILL);
    }

    @Inject(method = "computePreliminarySurfaceLevel", at = @At("RETURN"))
    private void keiryouka$prelimEnd(long pos, CallbackInfoReturnable<Integer> cir) {
        Probe.exit(Probe.Stage.PRELIM_IN_FILL);
        Probe.exit(Probe.Stage.PRELIM_SURFACE);
    }

    // ブロックごとの状態の決定（水の計算と鉱脈の判定を含む全体）。
    @Inject(method = "getInterpolatedState", at = @At("HEAD"))
    private void keiryouka$stateBegin(CallbackInfoReturnable<BlockState> cir) {
        Probe.enter(Probe.Stage.BLOCK_STATE);
    }

    @Inject(method = "getInterpolatedState", at = @At("RETURN"))
    private void keiryouka$stateEnd(CallbackInfoReturnable<BlockState> cir) {
        Probe.exit(Probe.Stage.BLOCK_STATE);
    }
}
