package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 何も変えない計測用の Mixin。補間器ごとに、角点の計算（スライスの充填）にかかる時間を測る。 */
@Mixin(NoiseChunk.NoiseInterpolator.class)
public abstract class MixinNoiseInterpolatorProbe {
    @Inject(method = "fillArray", at = @At("HEAD"))
    private void keiryouka$fillBegin(double[] values, DensityFunction.ContextProvider provider, CallbackInfo ci) {
        Probe.interpolatorBegin();
    }

    @Inject(method = "fillArray", at = @At("RETURN"))
    private void keiryouka$fillEnd(double[] values, DensityFunction.ContextProvider provider, CallbackInfo ci) {
        DensityFunction wrapped = ((NoiseChunk.NoiseInterpolator) (Object) this).wrapped();
        Probe.interpolatorEnd(wrapped, wrapped.minValue(), wrapped.maxValue());
    }
}
