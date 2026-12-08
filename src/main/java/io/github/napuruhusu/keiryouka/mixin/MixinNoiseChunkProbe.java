package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
}
