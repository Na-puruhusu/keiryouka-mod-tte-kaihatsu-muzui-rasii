package io.github.napuruhusu.keiryouka;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Mixin が実際に効いていることを、検証ハーネスが確かめるための数え上げ。
 * Mixin クラスから直接触れられるように、Mixin のパッケージの外に置く。
 */
public final class Probe {
    /** 生成された NoiseChunk（地形密度の計算単位。1チャンクにつき1つ）の数。 */
    public static final AtomicLong NOISE_CHUNKS = new AtomicLong();

    private Probe() {
    }
}
