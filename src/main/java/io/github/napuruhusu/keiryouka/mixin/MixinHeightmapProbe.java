package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 何も変えない計測用の Mixin。地形の配置中（doFill の中）の、高さマップの更新の時間を測る。 */
@Mixin(Heightmap.class)
public abstract class MixinHeightmapProbe {
    private static final String UPDATE = "update(IIILnet/minecraft/world/level/block/state/BlockState;)Z";

    @Inject(method = UPDATE, at = @At("HEAD"))
    private void keiryouka$updateBegin(int x, int y, int z, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        Probe.enter(Probe.Stage.HEIGHTMAP);
    }

    @Inject(method = UPDATE, at = @At("RETURN"))
    private void keiryouka$updateEnd(int x, int y, int z, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        Probe.exit(Probe.Stage.HEIGHTMAP);
    }
}
