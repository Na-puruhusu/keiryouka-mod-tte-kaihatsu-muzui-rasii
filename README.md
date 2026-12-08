# keiryouka（Minecraft 軽量化 MOD）

Minecraft **1.20.1 / Forge 47.4.28 / Java 17** 向けの、チャンク生成を軽くする MOD です。
条件は一つだけ、**出力がバニラとブロック単位で同じであること**。地形も洞窟も、シードから決まるものは変わりません。

## 状態

いまは土台と検証の仕組みまでで、**最適化はまだ入っていません**。
入っているのは、Mixin が実際に効いているかを確かめるための数え上げだけで、地形には触れません。

| 段階 | 内容 | 状態 |
|---|---|---|
| M1 | Gradle / Mixin / CI の土台と、バニラの出力を指紋にして比べる検証ハーネス | CI で動作確認中 |
| M2 | 区間解析のライブラリ（`core`。Minecraft に依存しない純 Java）とそのテスト | 未着手 |
| M3 | 生成処理への Mixin の接続（キルスイッチ付き）と、バニラとの一致を CI で確認 | 未着手 |

## 何を軽くするか（M2 以降）

チャンク生成の地形の段階（NOISE）は、1チャンクあたり約 7 万回のノイズ計算を使います。
その大半は「ここは必ず空気」「ここは必ず岩」と、値の取りうる範囲から**証明できる場所**です。
証明できた場所の計算を省き、証明できない場所はバニラと同じ計算をします。
近似はしないので、省いた結果は計算した結果と一致します。

考え方と見積もりは、設計書（Claude Docs「Minecraft軽量化MOD設計書：チャンク生成を中心に」）にあります。

## 構成

```
src/main/java/io/github/napuruhusu/keiryouka/
  Keiryouka.java          MOD の入口（ブロックもアイテムも登録しない）
  KeiryoukaConfig.java    実行時のスイッチ（キルスイッチ、検証の出力先）
  Probe.java              Mixin が効いているかの数え上げ
  mixin/                  生成処理への薄い接続（Mixin）
  core/                   最適化の中身。Minecraft に依存しない純 Java（M2 で追加）
  verify/                 検証ハーネス（指紋を作る側）
src/test/java/…           core と verify の純 Java テスト（JUnit なし、java だけで動く）
tools/                    検証を回すスクリプト（Forge サーバーの導入、実行、指紋の比較）
.github/workflows/        build.yml（ビルド）、verify.yml（サーバーを動かして検証）
```

## ビルド

GitHub Actions が push のたびに `./gradlew build` を動かします（開発用の名前でコンパイルし、`reobfJar` でゲーム用の名前に変換）。
できた jar は、Actions の実行結果から artifact `keiryouka-jar` としてダウンロードできます。
ファイル名は `keiryouka-<バージョン>.jar` で、Forge 1.20.1（47.4.28）を入れたゲームかサーバーの `mods` フォルダに置きます。

手元でビルドするなら、Java 17 を用意して `./gradlew build`（Minecraft と Forge をダウンロードするので、初回は時間がかかります）。

タグ（`v0.1.0` のような `v` で始まるもの）を付けて push すると、その jar がリリースに添付されます。
タグを付ける前に、`gradle.properties` の `mod_version` を上げてください。

## 検証

`verify.yml` が、build 成功のあとに次のことをします。**製品版と同じ構成の Forge 専用サーバー**に jar を入れて動かすので、
`reobfJar` の変換や Mixin の読み込みまで本番どおりに確かめられます。

1. サーバーを起動し、ハーネスが決まったチャンクを生成して、ブロックの指紋をファイルに書く。
2. これを、最適化を止めて（バニラ処理で）2回、最適化ありで1回、シードごとに行う。
3. `tools/compare_hashes.py` が指紋を比べる。

比べるのは2種類です。

- **T（地形）**: 地形・表面・洞窟の掘り込みまで。周りの生成順に影響されないので、バニラ同士でも毎回まったく同じになるはずです。同じにならなければ検証の土台が成り立たないので、失敗として扱います。
- **F（完成）**: 木や鉱石などの地物まで。隣のチャンクと重なる場所で生成順の影響を受けうるので、バニラ同士で毎回同じだったチャンクだけを比べます。

手動で回すときは、Actions の `verify` を `workflow_dispatch` で実行し、パッチの数と大きさを指定します。

## キルスイッチ

環境変数 `KEIRYOUKA_ENABLED=false`（または JVM 引数 `-Dkeiryouka.enabled=false`）で、すべての最適化を止めてバニラ処理に戻せます。
検証の「バニラ側」もこれで作ります。値は JVM の起動時に一度だけ読みます。

## ライセンス

まだ決めていません（`gradle.properties` の `mod_license` は `All Rights Reserved`）。
決めたら `LICENSE` を置き、`mod_license` を合わせて更新します。
