package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.fast.SurfaceFast;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 地表の処理（buildSurface）が、ルールの木から「この文脈でのルール」を作る所。ここで、深い部分を飛ばす計画を文脈につけ、
 * ルールを包む。buildSurface のほかの処理には手を入れない。
 */
@Mixin(SurfaceSystem.class)
public abstract class MixinSurfaceSystemBuild {
    // RuleSource は Function<Context, SurfaceRule> を継承しているので、呼び出しは Function.apply の形（引数も戻りも Object）になる。
    @Redirect(
            method = "buildSurface",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/SurfaceRules$RuleSource;apply(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object keiryouka$wrapRule(SurfaceRules.RuleSource source, Object context) {
        SurfaceRules.Context ctx = (SurfaceRules.Context) context;
        SurfaceRules.SurfaceRule real = source.apply(ctx);
        return SurfaceFast.wrap(source, ctx, real);
    }
}
