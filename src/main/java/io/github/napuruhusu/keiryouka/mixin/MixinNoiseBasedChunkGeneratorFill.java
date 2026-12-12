package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import io.github.napuruhusu.keiryouka.fast.FastFill;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 地形の充填（doFill）の入口。空気だけ・地面だけと証明できるセルを飛ばす高速版で充填できるチャンクは、そちらで済ませて
 * バニラの処理を止める。できないチャンク（構造物のある所、Blender のある所など）は何もせず、バニラにそのまま任せる。
 *
 * <p>doFill 全体の時間計測もここで行う（バニラの処理を止めたとき、RETURN の計測が走らないため）。
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class MixinNoiseBasedChunkGeneratorFill {
    @Inject(method = "doFill", at = @At("HEAD"), cancellable = true)
    private void keiryouka$fastFill(
            Blender blender,
            StructureManager structures,
            RandomState randomState,
            ChunkAccess chunk,
            int minCellY,
            int cellCountY,
            CallbackInfoReturnable<ChunkAccess> cir) {
        Probe.enter(Probe.Stage.NOISE_FILL);
        boolean done = false;
        try {
            done = FastFill.tryFill(
                    (NoiseBasedChunkGenerator) (Object) this,
                    (NoiseBasedChunkGeneratorInvoker) (Object) this,
                    blender,
                    structures,
                    randomState,
                    chunk,
                    minCellY,
                    cellCountY);
        } finally {
            if (done) {
                Probe.exit(Probe.Stage.NOISE_FILL);
            }
        }
        if (done) {
            cir.setReturnValue(chunk);
        }
    }

    // バニラの処理が走った場合の終わり。
    @Inject(method = "doFill", at = @At("RETURN"))
    private void keiryouka$fillEnd(CallbackInfoReturnable<ChunkAccess> cir) {
        Probe.exit(Probe.Stage.NOISE_FILL);
    }
}
