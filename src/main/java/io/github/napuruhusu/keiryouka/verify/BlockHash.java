package io.github.napuruhusu.keiryouka.verify;

/**
 * チャンクのブロックを順に混ぜて、64ビットの指紋にする。Minecraft には依存しない。
 *
 * <p>並びが違えば別の値になる（順序に敏感）。値の列が同じなら、いつ誰が計算しても同じ値になる。
 * 暗号用ではない。壊れ方を見つけるための指紋なので、速さを優先して splitmix64 の混ぜ方を使う。
 */
public final class BlockHash {
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private BlockHash() {
    }

    public static long start() {
        return GOLDEN;
    }

    public static long mix(long hash, int value) {
        long z = (hash ^ value) * GOLDEN;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
