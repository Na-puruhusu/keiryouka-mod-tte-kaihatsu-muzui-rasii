package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 何も変えない計測用の Mixin。チャンク生成の工程（バイオーム・地形密度・表面・洞窟）の時間を測る。
 * private メソッド（doFill, doCreateBiomes）への差し込みが、製品版の名前（SRG）に正しく変換されることの確認も兼ねる。
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class MixinNoiseBasedChunkGeneratorProbe {
    @Inject(method = "doCreateBiomes", at = @At("HEAD"))
    private void keiryouka$biomesBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.BIOMES);
    }

    @Inject(method = "doCreateBiomes", at = @At("RETURN"))
    private void keiryouka$biomesEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.BIOMES);
    }

    @Inject(method = "doFill", at = @At("HEAD"))
    private void keiryouka$fillBegin(CallbackInfoReturnable<ChunkAccess> cir) {
        Probe.enter(Probe.Stage.NOISE_FILL);
    }

    @Inject(method = "doFill", at = @At("RETURN"))
    private void keiryouka$fillEnd(CallbackInfoReturnable<ChunkAccess> cir) {
        Probe.exit(Probe.Stage.NOISE_FILL);
    }

    // buildSurface は同じ名前で2つあるので、引数まで書いて区別する（ChunkStatus.SURFACE が呼ぶ4引数のほう）。
    @Inject(
            method = "buildSurface(Lnet/minecraft/server/level/WorldGenRegion;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/chunk/ChunkAccess;)V",
            at = @At("HEAD"))
    private void keiryouka$surfaceBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.SURFACE);
    }

    @Inject(
            method = "buildSurface(Lnet/minecraft/server/level/WorldGenRegion;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/chunk/ChunkAccess;)V",
            at = @At("RETURN"))
    private void keiryouka$surfaceEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.SURFACE);
    }

    @Inject(method = "applyCarvers", at = @At("HEAD"))
    private void keiryouka$carversBegin(CallbackInfo ci) {
        Probe.enter(Probe.Stage.CARVERS);
    }

    @Inject(method = "applyCarvers", at = @At("RETURN"))
    private void keiryouka$carversEnd(CallbackInfo ci) {
        Probe.exit(Probe.Stage.CARVERS);
    }
}
