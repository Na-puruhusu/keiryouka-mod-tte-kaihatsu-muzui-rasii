package io.github.napuruhusu.keiryouka;

import com.mojang.logging.LogUtils;
import io.github.napuruhusu.keiryouka.verify.VerifyHarness;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * チャンク生成を軽くする MOD。出力はバニラとブロック単位で同一に保つ。
 *
 * <p>この MOD はブロックもアイテムも登録しない。Mixin で生成の内部処理に薄く接続するだけで、
 * 計算の中身は {@code core} パッケージ（Minecraft に依存しない純 Java）に置く。
 */
@Mod(Keiryouka.MOD_ID)
public final class Keiryouka {
    public static final String MOD_ID = "keiryouka";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Keiryouka() {
        LOGGER.info("[{}] loaded. optimizations enabled = {}", MOD_ID, KeiryoukaConfig.ENABLED);
        if (KeiryoukaConfig.VERIFY_OUT != null) {
            // 検証用の出力先が指定されたときだけ、ハーネスをサーバーのイベントに登録する。
            MinecraftForge.EVENT_BUS.register(new VerifyHarness());
            LOGGER.info("[{}] verification harness armed, output = {}", MOD_ID, KeiryoukaConfig.VERIFY_OUT);
        }
    }
}
