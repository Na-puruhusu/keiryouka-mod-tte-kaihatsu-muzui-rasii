package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 何も変えない計測用の Mixin。地形の配置中（doFill の中）の、セクションへのブロックの書き込みの時間を測る。 */
@Mixin(LevelChunkSection.class)
public abstract class MixinLevelChunkSectionProbe {
    private static final String SET_BLOCK_STATE =
            "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;";

    @Inject(method = SET_BLOCK_STATE, at = @At("HEAD"))
    private void keiryouka$setBegin(int x, int y, int z, BlockState state, boolean lock, CallbackInfoReturnable<BlockState> cir) {
        Probe.enter(Probe.Stage.SET_BLOCK);
    }

    @Inject(method = SET_BLOCK_STATE, at = @At("RETURN"))
    private void keiryouka$setEnd(int x, int y, int z, BlockState state, boolean lock, CallbackInfoReturnable<BlockState> cir) {
        Probe.exit(Probe.Stage.SET_BLOCK);
    }
}
