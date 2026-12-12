package io.github.napuruhusu.keiryouka.mixin;

import io.github.napuruhusu.keiryouka.core.SurfaceDeepTable;
import io.github.napuruhusu.keiryouka.fast.FastStats;
import io.github.napuruhusu.keiryouka.fast.SurfaceContextHooks;
import io.github.napuruhusu.keiryouka.fast.SurfaceFast;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 地表ルールの文脈。計画がついた文脈（buildSurface が作ったもの）だけ、updateY を飛ばせる。
 *
 * <p>飛ばしてよい条件は2つ: (1) y が最小地表高さより下（abovePreliminarySurface が偽）で、(2) その y のルールの結果が
 * 高さだけで確定している（表で UNKNOWN でない）。このとき、バニラなら updateY してからルールを評価するが、updateY が
 * 変えるのは次の updateY が必ず上書きする値だけなので、省いても観測できる違いはない（文脈の条件の覚え書きは、
 * 飛ばさなかった updateY のたびに更新番号が進むので、古い結果を拾うこともない）。
 */
@Mixin(SurfaceRules.Context.class)
public abstract class MixinSurfaceContext implements SurfaceContextHooks {
    @Final
    @Shadow
    private ChunkAccess chunk;

    @Final
    @Shadow
    private WorldGenerationContext context;

    @Shadow
    protected abstract int getMinSurfaceLevel();

    @Unique
    private SurfaceFast.Plan keiryouka$plan;

    @Unique
    private int keiryouka$mode;

    @Unique
    private int keiryouka$visited;

    @Unique
    private int keiryouka$skipped;

    @Override
    public void keiryouka$attach(SurfaceFast.Plan plan) {
        this.keiryouka$plan = plan;
    }

    @Override
    public int keiryouka$mode() {
        return this.keiryouka$mode;
    }

    @Override
    public ChunkAccess keiryouka$chunk() {
        return this.chunk;
    }

    @Override
    public WorldGenerationContext keiryouka$genContext() {
        return this.context;
    }

    @Inject(method = "updateY", at = @At("HEAD"), cancellable = true)
    private void keiryouka$skipUpdateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z, CallbackInfo ci) {
        SurfaceFast.Plan plan = this.keiryouka$plan;
        if (plan == null) {
            return;
        }
        this.keiryouka$visited++;
        if (plan.table.kind(y) != SurfaceDeepTable.UNKNOWN && y < this.getMinSurfaceLevel()) {
            this.keiryouka$skipped++;
            if (plan.verify) {
                this.keiryouka$mode = 2; // バニラの updateY もそのまま実行し、ルールの評価で表と照らす
            } else {
                this.keiryouka$mode = 1;
                ci.cancel();
            }
        } else {
            this.keiryouka$mode = 0;
        }
    }

    // 列が変わるとき、数えた分をまとめて足す（ブロックごとに LongAdder を触ると遅いので）。
    @Inject(method = "updateXZ", at = @At("HEAD"))
    private void keiryouka$flushCounts(int x, int z, CallbackInfo ci) {
        if (this.keiryouka$visited != 0) {
            FastStats.SURFACE_Y_VISITED.add(this.keiryouka$visited);
            FastStats.SURFACE_Y_SKIPPED.add(this.keiryouka$skipped);
            this.keiryouka$visited = 0;
            this.keiryouka$skipped = 0;
        }
        this.keiryouka$mode = 0;
    }
}
