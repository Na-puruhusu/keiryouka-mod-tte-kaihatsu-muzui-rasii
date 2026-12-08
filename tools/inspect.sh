#!/usr/bin/env bash
# 開発用: Minecraft の指定したクラスをデコンパイルして、公開鍵で暗号化した1つのファイルにまとめる。
#
# 最適化を差し込む場所（実際のコード）を確かめるために使う。このリポジトリは公開なので、
# Mojang のコードを平文でログや artifact に出さない。結果は tools/inspect_pub.pem で暗号化し、
# 秘密鍵を持つ人（開発者の手元）だけが読む。
#
# 使い方: tools/inspect.sh <出力ディレクトリ> <クラス名> [<クラス名> ...]
#   クラス名は net/minecraft/... の形式。内部クラス（Foo$Bar）も一緒に取り出す。
#   事前に ./gradlew compileJava を済ませておく（ForgeGradle が名前変換済みの jar を作る）。
#
# 出力: <出力ディレクトリ>/decompiled.tgz.enc （AES-256-CBC）, key.enc （RSA-OAEP で暗号化した鍵）, classes.txt
#
# 復号（手元）:
#   openssl pkeyutl -decrypt -inkey inspect_priv.pem -pkeyopt rsa_padding_mode:oaep -in key.enc -out key.txt
#   openssl enc -d -aes-256-cbc -pbkdf2 -in decompiled.tgz.enc -out decompiled.tgz -pass file:key.txt
set -euo pipefail

out="${1:?usage: inspect.sh <out-dir> <class> [<class> ...]}"
shift
[ "$#" -ge 1 ] || { echo "クラス名を1つ以上指定してください" >&2; exit 1; }

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
jar="$(find "$root/build/fg_cache" -name '*_mapped_official_*.jar' | head -n 1)"
[ -n "$jar" ] || { echo "名前変換済みの Minecraft の jar が見つかりません（先に ./gradlew compileJava）" >&2; exit 1; }
echo "Minecraft の jar: $jar"

work="$(mktemp -d)"
mkdir -p "$out" "$work/classes" "$work/decompiled"

vineflower_version="1.10.1"
curl -fsSL --retry 5 --retry-delay 5 -o "$work/vineflower.jar" \
  "https://repo1.maven.org/maven2/org/vineflower/vineflower/${vineflower_version}/vineflower-${vineflower_version}.jar"

: > "$out/classes.txt"
found=0
for cls in "$@"; do
  if unzip -o -q "$jar" "${cls}.class" -d "$work/classes" 2>/dev/null; then
    unzip -o -q "$jar" "${cls}\$*.class" -d "$work/classes" 2>/dev/null || true
    echo "$cls" >> "$out/classes.txt"
    found=$((found + 1))
  else
    # 名前の見当違いに気づけるよう、同じ名前のクラスがどこにあるかを出す（クラス名だけで、コードは出さない）。
    echo "クラスが見つかりません: $cls （同じ名前の候補:）" >&2
    unzip -Z1 "$jar" | grep "/${cls##*/}\.class\$" | head -n 5 >&2 || true
  fi
done
[ "$found" -ge 1 ] || { echo "取り出せたクラスが1つもありません" >&2; exit 1; }
echo "取り出したクラスファイル: $(find "$work/classes" -name '*.class' | wc -l)"

java -jar "$work/vineflower.jar" -dgs=1 -asc=1 -rsy=1 -e="$jar" "$work/classes" "$work/decompiled" > "$work/vineflower.log" 2>&1 || {
  tail -n 40 "$work/vineflower.log" >&2
  exit 1
}
echo "デコンパイルしたファイル: $(find "$work/decompiled" -name '*.java' | wc -l)（$(du -sk "$work/decompiled" | cut -f1) KB）"

tar czf "$work/decompiled.tgz" -C "$work/decompiled" .
openssl rand -hex 32 > "$work/key.txt"
openssl enc -aes-256-cbc -pbkdf2 -salt -in "$work/decompiled.tgz" -out "$out/decompiled.tgz.enc" -pass "file:$work/key.txt"
openssl pkeyutl -encrypt -pubin -inkey "$root/tools/inspect_pub.pem" -pkeyopt rsa_padding_mode:oaep \
  -in "$work/key.txt" -out "$out/key.enc"
rm -rf "$work"
ls -l "$out"
