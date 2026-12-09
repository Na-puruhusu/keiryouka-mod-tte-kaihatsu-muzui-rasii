package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 何も変えない計測用の Mixin。水の計算（水脈）の、水脈の中心ごとの決定と、ブロックごとの判定の時間を測る。 */
@Mixin(Aquifer.NoiseBasedAquifer.class)
public abstract class MixinAquiferProbe {
    @Inject(method = "computeFluid", at = @At("HEAD"))
    private void keiryouka$fluidBegin(int x, int y, int z, CallbackInfoReturnable<Aquifer.FluidStatus> cir) {
        Probe.enter(Probe.Stage.AQUIFER_FLUID);
    }

    @Inject(method = "computeFluid", at = @At("RETURN"))
    private void keiryouka$fluidEnd(int x, int y, int z, CallbackInfoReturnable<Aquifer.FluidStatus> cir) {
        Probe.exit(Probe.Stage.AQUIFER_FLUID);
    }

    @Inject(method = "computeSubstance", at = @At("HEAD"))
    private void keiryouka$substanceBegin(DensityFunction.FunctionContext context, double density, CallbackInfoReturnable<BlockState> cir) {
        Probe.enter(density > 0.0 ? Probe.Stage.SUBSTANCE_SOLID : Probe.Stage.SUBSTANCE_OPEN);
    }

    @Inject(method = "computeSubstance", at = @At("RETURN"))
    private void keiryouka$substanceEnd(DensityFunction.FunctionContext context, double density, CallbackInfoReturnable<BlockState> cir) {
        Probe.exit(Probe.Stage.SUBSTANCE_SOLID);
        Probe.exit(Probe.Stage.SUBSTANCE_OPEN);
    }
}
