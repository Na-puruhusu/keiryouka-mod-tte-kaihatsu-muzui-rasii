package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.fast.NoiseChunkRoots;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * NoiseChunk の作成時、ルーターを自分の木で包み直す呼び出しの結果から、最終密度と鉱脈の式の根を控える。
 * 結果は変えない（呼び出しをそのまま行って、返ってきたものを覚えるだけ）。
 */
@Mixin(NoiseChunk.class)
public abstract class MixinNoiseChunkRoots implements NoiseChunkRoots {
    @Unique
    private DensityFunction keiryouka$finalDensity;
    @Unique
    private DensityFunction keiryouka$veinToggle;
    @Unique
    private DensityFunction keiryouka$veinRidged;

    @Redirect(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"))
    private NoiseRouter keiryouka$captureRoots(NoiseRouter router, DensityFunction.Visitor visitor) {
        NoiseRouter mapped = router.mapAll(visitor);
        this.keiryouka$finalDensity = mapped.finalDensity();
        this.keiryouka$veinToggle = mapped.veinToggle();
        this.keiryouka$veinRidged = mapped.veinRidged();
        return mapped;
    }

    @Override
    public DensityFunction keiryoukaFinalDensity() {
        return this.keiryouka$finalDensity;
    }

    @Override
    public DensityFunction keiryoukaVeinToggle() {
        return this.keiryouka$veinToggle;
    }

    @Override
    public DensityFunction keiryoukaVeinRidged() {
        return this.keiryouka$veinRidged;
    }
}
