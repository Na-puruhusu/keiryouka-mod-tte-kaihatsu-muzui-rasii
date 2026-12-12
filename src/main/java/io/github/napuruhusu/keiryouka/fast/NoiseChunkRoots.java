package io.github.napuruhusu.keiryouka.fast;

import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * NoiseChunk が「包み終えた」あとの密度関数の根。NoiseChunk の作成時に Mixin が控えておく。
 * バニラの NoiseChunk は、これらを自分の中に残さないため。
 */
public interface NoiseChunkRoots {
    DensityFunction keiryoukaFinalDensity();

    DensityFunction keiryoukaVeinToggle();

    DensityFunction keiryoukaVeinRidged();
}
