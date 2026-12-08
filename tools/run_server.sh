#!/usr/bin/env bash
# 検証ハーネスを積んだ専用サーバーを1回動かして、ブロックの指紋ファイルを作る。
#
# 使い方（値は環境変数で渡す）:
#   BASE_DIR=forge-base      導入済みの Forge サーバー（コピー元。この中身は変えない）
#   RUN_DIR=forge-run        実行用の作業場所（毎回作り直す）
#   MOD_JAR=jar/keiryouka-0.1.0.jar
#   SEED=12345               ワールドのシード
#   ENABLED=true|false       false なら最適化を止めた（バニラ処理の）実行になる
#   OUT=out/mod.txt          指紋ファイルの出力先（ログは OUT に .console.log / .latest.log を付けた名前で並ぶ）
#   HEAP=4G  TIMEOUT_SEC=1500   （省略可）
#
# ハーネスの細かい設定（KEIRYOUKA_VERIFY_TERRAIN_PATCHES など）は、環境変数のまま引き継がれる。
set -euo pipefail

: "${BASE_DIR:?BASE_DIR is required}"
: "${RUN_DIR:?RUN_DIR is required}"
: "${MOD_JAR:?MOD_JAR is required}"
: "${SEED:?SEED is required}"
: "${OUT:?OUT is required}"
ENABLED="${ENABLED:-true}"
HEAP="${HEAP:-4G}"
TIMEOUT_SEC="${TIMEOUT_SEC:-1500}"

out_abs="$(mkdir -p "$(dirname "$OUT")" && cd "$(dirname "$OUT")" && pwd)/$(basename "$OUT")"
jar_abs="$(cd "$(dirname "$MOD_JAR")" && pwd)/$(basename "$MOD_JAR")"
console_log="${out_abs%.txt}.console.log"
latest_log="${out_abs%.txt}.latest.log"
rm -f "$out_abs" "$console_log" "$latest_log"

# 毎回まっさらな状態から始める（前の実行のワールドを引きずらない）。
rm -rf "$RUN_DIR"
cp -a "$BASE_DIR" "$RUN_DIR"
cd "$RUN_DIR"
rm -rf world logs crash-reports mods
mkdir -p mods
cp "$jar_abs" mods/

echo "eula=true" > eula.txt
cat > server.properties <<EOF
level-name=world
level-seed=${SEED}
online-mode=false
# 検証で長く固まっても、サーバーに止められないようにする。
max-tick-time=-1
server-port=25565
spawn-protection=0
spawn-monsters=false
spawn-animals=false
spawn-npcs=false
allow-nether=false
enable-command-block=false
view-distance=4
simulation-distance=4
sync-chunk-writes=false
EOF
printf -- '-Xms1G\n-Xmx%s\n-Dfile.encoding=UTF-8\n' "$HEAP" > user_jvm_args.txt

args_file="$(ls libraries/net/minecraftforge/forge/*/unix_args.txt | head -n 1)"

echo "== run: seed=${SEED} enabled=${ENABLED} out=${out_abs}"
export KEIRYOUKA_ENABLED="$ENABLED"
export KEIRYOUKA_VERIFY_OUT="$out_abs"

set +e
timeout "$TIMEOUT_SEC" java @user_jvm_args.txt "@${args_file}" nogui < /dev/null > "$console_log" 2>&1
status=$?
set -e

[ -f logs/latest.log ] && cp logs/latest.log "$latest_log"

echo "== java exit status: ${status}"
if [ "$status" -eq 124 ]; then
  echo "時間切れ（${TIMEOUT_SEC} 秒）で止めました" >&2
fi

if ! grep -q '^# done$' "$out_abs" 2>/dev/null; then
  echo "検証が最後まで終わっていません。コンソールの末尾:" >&2
  tail -n 80 "$console_log" >&2 || true
  if [ -n "${GITHUB_ACTIONS:-}" ]; then
    # Actions の注釈にも残す（ログを開かなくても、失敗の理由が見えるように）。
    msg="$(tail -n 40 "$console_log" | sed -e 's/%/%25/g' -e 's/\r//g' | awk '{printf "%s%%0A", $0}')"
    echo "::error title=server run failed (seed ${SEED}, enabled ${ENABLED})::${msg}"
  fi
  exit 1
fi
echo "== finished: $(grep -c -v '^#' "$out_abs") chunks hashed"
grep '^# ' "$out_abs" | sed 's/^/   /'
