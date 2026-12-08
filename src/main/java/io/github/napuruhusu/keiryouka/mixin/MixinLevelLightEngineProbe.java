package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.Probe;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 何も変えない計測用の Mixin。光の計算（光専用のスレッドで走る）の時間を測る。 */
@Mixin(LevelLightEngine.class)
public abstract class MixinLevelLightEngineProbe {
    @Inject(method = "runLightUpdates", at = @At("HEAD"))
    private void keiryouka$lightBegin(CallbackInfoReturnable<Integer> cir) {
        Probe.enter(Probe.Stage.LIGHT);
    }

    @Inject(method = "runLightUpdates", at = @At("RETURN"))
    private void keiryouka$lightEnd(CallbackInfoReturnable<Integer> cir) {
        Probe.exit(Probe.Stage.LIGHT);
    }
}
