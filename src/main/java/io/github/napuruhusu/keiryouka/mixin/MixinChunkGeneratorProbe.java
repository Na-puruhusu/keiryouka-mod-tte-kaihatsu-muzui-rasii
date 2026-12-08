package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 何も変えない計測用の Mixin。構造物の開始・参照と、地物（木や鉱石など）の時間を測る。 */
@Mixin(ChunkGenerator.class)
public abstract class MixinChunkGeneratorProbe {
    @Inject(method = "createStructures", at = @At("HEAD"))
    private void keiryouka$structureStartsBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.STRUCTURE_STARTS);
    }

    @Inject(method = "createStructures", at = @At("RETURN"))
    private void keiryouka$structureStartsEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.STRUCTURE_STARTS);
    }

    @Inject(method = "createReferences", at = @At("HEAD"))
    private void keiryouka$structureReferencesBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.STRUCTURE_REFERENCES);
    }

    @Inject(method = "createReferences", at = @At("RETURN"))
    private void keiryouka$structureReferencesEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.STRUCTURE_REFERENCES);
    }

    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void keiryouka$featuresBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.FEATURES);
    }

    @Inject(method = "applyBiomeDecoration", at = @At("RETURN"))
    private void keiryouka$featuresEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.FEATURES);
    }
}
