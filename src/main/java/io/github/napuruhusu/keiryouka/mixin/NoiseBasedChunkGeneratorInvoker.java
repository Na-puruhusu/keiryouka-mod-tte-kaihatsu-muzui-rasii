package io.github.napuruhusu.keiryouka.mixin;

import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** バニラと同じ NoiseChunk の作り方を呼ぶための口（doFill の頭で、バニラより先に NoiseChunk が要るため）。 */
@Mixin(NoiseBasedChunkGenerator.class)
public interface NoiseBasedChunkGeneratorInvoker {
    @Invoker("createNoiseChunk")
    NoiseChunk keiryouka$createNoiseChunk(ChunkAccess chunk, StructureManager structures, Blender blender, RandomState randomState);
}
