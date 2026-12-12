package io.github.napuruhusu.keiryouka.mixin;

import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** NoiseChunk の非公開メンバーを読むための口。AT ではなく Mixin にして、製品版の名前の食い違いを避ける。 */
@Mixin(NoiseChunk.class)
public interface NoiseChunkAccess {
    @Accessor("interpolators")
    List<NoiseChunk.NoiseInterpolator> keiryouka$interpolators();

    @Accessor("beardifier")
    DensityFunctions.BeardifierOrMarker keiryouka$beardifier();

    @Accessor("cellWidth")
    int keiryouka$cellWidth();

    @Accessor("cellHeight")
    int keiryouka$cellHeight();

    @Invoker("getInterpolatedState")
    BlockState keiryouka$getInterpolatedState();
}
