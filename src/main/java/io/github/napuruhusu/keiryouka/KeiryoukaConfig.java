package io.github.napuruhusu.keiryouka;

import java.util.Locale;

/**
 * 実行時のスイッチ。システムプロパティを先に見て、なければ環境変数を見る。
 *
 * <ul>
 *   <li>{@code keiryouka.enabled} / {@code KEIRYOUKA_ENABLED}: false にすると、すべての最適化を止めてバニラ処理に戻す
 *       （キルスイッチ。検証で「バニラ側」を作るのにも使う）。</li>
 *   <li>{@code keiryouka.verify.out} / {@code KEIRYOUKA_VERIFY_OUT}: 検証ハーネスの出力先。指定したときだけハーネスが動く。</li>
 * </ul>
 *
 * <p>値は JVM の起動時に一度だけ読む。途中で切り替えると、同じチャンクの途中で処理が変わってしまうため。
 */
public final class KeiryoukaConfig {
    /** false なら、最適化はすべてバニラ処理に戻る。 */
    public static final boolean ENABLED = flag("keiryouka.enabled", "KEIRYOUKA_ENABLED", true);

    /** false なら、チャンク充填の高速化（空気・地面のセルを飛ばす）だけを止める。ほかの処理には関係しない。 */
    public static final boolean FAST_FILL = flag("keiryouka.fastfill", "KEIRYOUKA_FASTFILL", true);

    /** false なら、地表の処理の高速化（地表より深く、高さだけで結果が決まるブロックを飛ばす）だけを止める。 */
    public static final boolean FAST_SURFACE = flag("keiryouka.fastsurface", "KEIRYOUKA_FASTSURFACE", true);

    /** true なら、空気・地面と判定したセルもバニラの処理で確かめ、食い違いを数える（検証用。遅い）。地表の飛ばしも同様に確かめる。出力はバニラのまま。 */
    public static final boolean PARANOID = flag("keiryouka.paranoid", "KEIRYOUKA_PARANOID", false);

    /** 検証ハーネスの出力先。null ならハーネスは動かない。 */
    public static final String VERIFY_OUT = text("keiryouka.verify.out", "KEIRYOUKA_VERIFY_OUT", null);

    private KeiryoukaConfig() {
    }

    public static String text(String property, String env, String fallback) {
        String value = System.getProperty(property);
        if (value == null || value.isEmpty()) {
            value = System.getenv(env);
        }
        return value == null || value.isEmpty() ? fallback : value;
    }

    public static boolean flag(String property, String env, boolean fallback) {
        String value = text(property, env, null);
        if (value == null) {
            return fallback;
        }
        switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "false":
            case "0":
            case "off":
            case "no":
                return false;
            default:
                return true;
        }
    }

    public static int integer(String property, String env, int fallback) {
        String value = text(property, env, null);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
