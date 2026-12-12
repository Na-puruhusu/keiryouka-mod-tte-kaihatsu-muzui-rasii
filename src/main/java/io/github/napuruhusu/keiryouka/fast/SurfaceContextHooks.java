package io.github.napuruhusu.keiryouka.fast;

import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.WorldGenerationContext;

/**
 * 地表ルールの文脈（SurfaceRules.Context）に Mixin で足す口。地表の処理（buildSurface）が作った文脈だけに計画をつけ、
 * ほかの使われ方（topMaterial など）には何も起こさない。
 */
public interface SurfaceContextHooks {
    /** この文脈で、深い部分を飛ばす計画を使う。 */
    void keiryouka$attach(SurfaceFast.Plan plan);

    /** 直前の updateY の扱い。0=いつもどおり、1=飛ばした（バニラの updateY を実行していない）、2=自己点検（バニラも実行した）。 */
    int keiryouka$mode();

    ChunkAccess keiryouka$chunk();

    WorldGenerationContext keiryouka$genContext();
}
