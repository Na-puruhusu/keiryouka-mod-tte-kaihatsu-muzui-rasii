#!/usr/bin/env python3
"""検証ハーネスの出力（チャンクごとのブロックの指紋）を比べる。

使い方:
  compare_hashes.py --vanilla-a A.txt --vanilla-b B.txt --mod C.txt

A と B は最適化を止めた（バニラ処理の）実行を2回、C は最適化ありの実行。確かめること:

  1. どの実行も最後まで終わっている（"# done" があり、"# error" がない）。
  2. バニラを2回作って、地形（T）も地物（F）も指紋がすべて同じ。違うなら、この検証の土台が成り立たない。
     （地物は隣のチャンクにはみ出すので、ハーネスが生成の順を固定して作る。詳しくは VerifyPlan）
  3. 最適化ありの指紋が、バニラと同じ。
  4. 最適化ありの実行で、Mixin が実際に効いている（noise_chunks が 0 でない）。

どれかが崩れたら終了コード 1 を返す。結果は標準出力と、$GITHUB_STEP_SUMMARY があればそこにも書く。
"""
import argparse
import os
import sys


def load(path):
    meta = {}
    hashes = {}
    done = False
    errors = []
    with open(path, encoding="utf-8") as f:
        for raw in f:
            line = raw.rstrip("\n")
            if not line:
                continue
            if line.startswith("# "):
                key, _, value = line[2:].partition(" ")
                if key == "done":
                    done = True
                elif key == "error":
                    errors.append(value)
                else:
                    meta[key] = value
                continue
            stage, cx, cz, digest = line.split(" ")
            hashes[(stage, int(cx), int(cz))] = digest
    return meta, hashes, done, errors


def count(keys, stage):
    return sum(1 for k in keys if k[0] == stage)


def first(items, n=10):
    return ", ".join("%s(%d,%d)" % k for k in sorted(items)[:n])


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--vanilla-a", required=True)
    parser.add_argument("--vanilla-b", required=True)
    parser.add_argument("--mod", required=True)
    args = parser.parse_args()

    runs = {
        "vanilla-a": load(args.vanilla_a),
        "vanilla-b": load(args.vanilla_b),
        "mod": load(args.mod),
    }
    problems = []
    notes = []

    for name, (meta, hashes, done, errors) in runs.items():
        if errors:
            problems.append("%s: ハーネスがエラーで止まった: %s" % (name, errors[0]))
        if not done:
            problems.append("%s: 最後まで終わっていない（# done がない）" % name)
        expected = int(meta.get("targets", "0"))
        if expected == 0 or len(hashes) != expected:
            problems.append("%s: 指紋の数が合わない（期待 %d、実際 %d）" % (name, expected, len(hashes)))

    seeds = {meta.get("seed") for meta, _, _, _ in runs.values()}
    if len(seeds) != 1:
        problems.append("実行ごとにシードが違う: %s" % sorted(seeds, key=str))

    a = runs["vanilla-a"][1]
    b = runs["vanilla-b"][1]
    c = runs["mod"][1]
    if set(a) != set(b) or set(a) != set(c):
        problems.append("実行ごとに、生成したチャンクの集合が違う")

    unstable = sorted(k for k in a if k in b and a[k] != b[k])
    unstable_terrain = [k for k in unstable if k[0] == "T"]
    unstable_full = [k for k in unstable if k[0] == "F"]
    if unstable_terrain:
        problems.append(
            "バニラ同士で地形(T)の指紋が違う: %d チャンク（例: %s）。生成順に依存する部分があるので、検証の見直しが必要"
            % (len(unstable_terrain), first(unstable_terrain))
        )
    if unstable_full:
        problems.append(
            "バニラ同士で地物(F)の指紋が違う: %d / %d チャンク（例: %s）。生成順を固定しても揺れるなら、検証の見直しが必要"
            % (len(unstable_full), count(a, "F"), first(unstable_full))
        )

    unstable_set = set(unstable_full)
    compared = [k for k in a if k in c and k not in unstable_set]
    mismatches = sorted(k for k in compared if a[k] != c[k])
    if mismatches:
        problems.append(
            "最適化ありがバニラと違う: %d / %d チャンク（地形 %d、地物 %d。例: %s）"
            % (
                len(mismatches),
                len(compared),
                count(mismatches, "T"),
                count(mismatches, "F"),
                first(mismatches),
            )
        )

    noise = int(runs["mod"][0].get("noise_chunks", "0"))
    if noise <= 0:
        problems.append("最適化ありの実行で NoiseChunk が1つも数えられていない（Mixin が効いていない）")

    lines = []
    lines.append("seed = %s" % runs["mod"][0].get("seed"))
    lines.append("比べたチャンク: 地形 %d、地物 %d（全体 %d、うち地物の不安定 %d は除外）"
                 % (count(compared, "T"), count(compared, "F"), len(a), len(unstable_full)))
    for name, (meta, _, _, _) in runs.items():
        lines.append("%-9s noise_chunks=%s terrain=%s features=%s elapsed_ms=%s enabled=%s"
                     % (name, meta.get("noise_chunks"), meta.get("terrain_chunks"), meta.get("features_chunks"),
                        meta.get("elapsed_ms"), meta.get("enabled")))
    lines.extend("メモ: " + n for n in notes)
    if problems:
        lines.extend("NG: " + p for p in problems)
    else:
        lines.append("OK: 最適化ありの出力は、バニラとブロック単位で一致した")

    text = "\n".join(lines)
    print(text)

    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("### 検証結果（seed %s）\n\n```\n%s\n```\n" % (runs["mod"][0].get("seed"), text))

    if problems and os.environ.get("GITHUB_ACTIONS"):
        # Actions の注釈にも残す（ログを開かなくても、失敗の理由が見えるように）。
        escaped = "%0A".join(text.replace("%", "%25").replace("\r", "").split("\n"))
        print("::error title=verify failed (seed %s)::%s" % (runs["mod"][0].get("seed"), escaped))

    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
