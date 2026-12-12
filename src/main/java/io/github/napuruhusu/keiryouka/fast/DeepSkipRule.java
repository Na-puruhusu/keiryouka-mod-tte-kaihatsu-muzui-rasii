package io.github.napuruhusu.keiryouka.fast;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SurfaceRules;

/**
 * バニラの地表ルールを包んで、直前の updateY を飛ばした（高さだけで結果が決まる）ブロックでは、表の値をそのまま返す。
 * それ以外は、バニラのルールにそのまま任せる。
 */
public final class DeepSkipRule implements SurfaceRules.SurfaceRule {
    private final SurfaceRules.SurfaceRule real;
    private final SurfaceFast.Plan plan;
    private final SurfaceContextHooks hooks;

    DeepSkipRule(SurfaceRules.SurfaceRule real, SurfaceFast.Plan plan, SurfaceContextHooks hooks) {
        this.real = real;
        this.plan = plan;
        this.hooks = hooks;
    }

    @Override
    public BlockState tryApply(int x, int y, int z) {
        int mode = hooks.keiryouka$mode();
        if (mode == 0) {
            return real.tryApply(x, y, z);
        }
        BlockState table = plan.stateAt(y);
        if (mode == 1) {
            return table;
        }
        // 自己点検: バニラのルールで評価して、表と照らす。返すのはバニラの結果。
        BlockState vanilla = real.tryApply(x, y, z);
        FastStats.SURFACE_VERIFIED.increment();
        if (vanilla != table) {
            FastStats.SURFACE_MISMATCH.increment();
            FastStats.detail("surface y=" + y + " table=" + table + " vanilla=" + vanilla);
        }
        return vanilla;
    }
}
