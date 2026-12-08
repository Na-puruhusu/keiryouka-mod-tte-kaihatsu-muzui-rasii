package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 何も変えない確認用の Mixin。NoiseChunk が作られた回数を数えるだけで、地形には触れない。
 * Mixin の設定・refmap・製品版 jar での名前変換が正しく働いていることを、CI で確かめるために置く。
 */
@Mixin(NoiseChunk.class)
public abstract class MixinNoiseChunkProbe {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void keiryouka$countNoiseChunks(CallbackInfo ci) {
        Probe.NOISE_CHUNKS.incrementAndGet();
    }
}
