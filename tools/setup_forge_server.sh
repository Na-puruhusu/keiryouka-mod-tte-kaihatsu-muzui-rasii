#!/usr/bin/env bash
# Forge の専用サーバーを、指定したディレクトリに導入する（検証用）。
#
# 使い方: tools/setup_forge_server.sh <導入先ディレクトリ>
#
# Minecraft と Forge の版は gradle.properties から読む（版を2か所に書かないため）。
# 導入済みなら何もしない。インストーラーは Mojang と Forge の配布元から必要なものを取ってくる。
set -euo pipefail

dest="${1:?usage: setup_forge_server.sh <dest-dir>}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

mc="$(sed -n 's/^minecraft_version=//p' "$root/gradle.properties" | tr -d '\r')"
forge="$(sed -n 's/^forge_version=//p' "$root/gradle.properties" | tr -d '\r')"
if [ -z "$mc" ] || [ -z "$forge" ]; then
  echo "minecraft_version / forge_version が gradle.properties に見つかりません" >&2
  exit 1
fi

mkdir -p "$dest"
cd "$dest"

if [ -f "libraries/net/minecraftforge/forge/${mc}-${forge}/unix_args.txt" ]; then
  echo "Forge ${mc}-${forge} は導入済みです: $dest"
  exit 0
fi

url="https://maven.minecraftforge.net/net/minecraftforge/forge/${mc}-${forge}/forge-${mc}-${forge}-installer.jar"
echo "Forge のインストーラーを取得します: $url"
curl -fsSL --retry 5 --retry-delay 5 -o installer.jar "$url"

echo "専用サーバーを導入します（Minecraft 本体と依存ライブラリを取得するので、数分かかります）"
java -jar installer.jar --installServer
rm -f installer.jar installer.jar.log

test -f "libraries/net/minecraftforge/forge/${mc}-${forge}/unix_args.txt"
echo "導入しました: $dest"
