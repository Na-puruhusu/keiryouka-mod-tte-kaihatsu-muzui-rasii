package io.github.napuruhusu.keiryouka.mixin;

import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 補間器が持つ2枚の角点の面（slice[z][y]）を読むための口。面は cellX が進むたびに入れ替わるので、そのつど読み直す。 */
@Mixin(NoiseChunk.NoiseInterpolator.class)
public interface NoiseInterpolatorAccess {
    @Accessor("slice0")
    double[][] keiryouka$slice0();

    @Accessor("slice1")
    double[][] keiryouka$slice1();
}
