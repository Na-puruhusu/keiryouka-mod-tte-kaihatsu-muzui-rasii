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
  5. 最適化ありの実行で、高速版の充填が実際に使われている（chunks_fast が 0 でない）。
  6. （--paranoid を渡したとき）自己点検つきの実行で、空気・地面と判定したセルが、バニラの計算結果と1ブロックも食い違わない。
     地表の「深い所を飛ばす」判定も、バニラのルールを評価した結果と1ブロックも食い違わない。
  7. 最適化ありの実行で、地表の高速化が実際に使われ、飛ばしたブロックがある。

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
    stages = {}  # (phase, name) -> (calls, wall_ms, cpu_ms or None)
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
                elif key in ("fast_fallback", "paranoid_detail", "interp"):
                    meta.setdefault("_" + key, []).append(value)
                elif key == "stage":
                    # 例: "T2 noise_fill calls 256 wall_ms 1234.5 cpu_ms 1200.0"
                    t = value.split()
                    if len(t) == 8 and t[2] == "calls" and t[4] == "wall_ms" and t[6] == "cpu_ms":
                        cpu = None if t[7] == "-" else float(t[7])
                        stages[(t[0], t[1])] = (int(t[3]), float(t[5]), cpu)
                else:
                    meta[key] = value
                continue
            stage, cx, cz, digest = line.split(" ")
            hashes[(stage, int(cx), int(cz))] = digest
    return meta, hashes, done, errors, stages


# 1チャンクにつき1回走る工程（光は別。下の share を参照）
CHUNK_STAGES = ["structure_starts", "structure_references", "biomes", "noise_fill", "surface", "carvers", "features"]


def timing_report(runs):
    """工程ごとの時間の表。バニラ2回と最適化ありを並べる（CI の実行機は揺れるので、バニラ同士の差が目安になる）。"""
    names = list(runs)
    out = []
    phases = []
    for _, _, _, _, stages in runs.values():
        for phase, _ in stages:
            if phase not in phases:
                phases.append(phase)
    if not phases:
        return out
    order = ["noise_chunk_init", "structure_starts", "structure_references", "biomes", "noise_fill", "noise_corners", "noise_cells",
             "prelim_surface", "prelim_in_fill", "aquifer_fluid", "substance_solid", "substance_open", "block_state",
             "set_block", "heightmap", "fast_classify", "fast_airfloor", "fast_solid", "surface", "carvers", "features", "light"]
    out.append("工程ごとの時間（呼び出し回数、壁時計の合計 ms、1回あたり ms）。T1=地形の前半（暖機を含む）、T2=地形の後半、F=地物の段階")
    for phase in ("T1", "T2", "F", "ALL"):
        if phase not in phases:
            continue
        out.append("[%s]" % phase)
        out.append("  %-22s" % "stage" + "".join("%-34s" % n for n in names))
        for stage in order:
            cells = []
            seen = False
            for n in names:
                st = runs[n][4].get((phase, stage))
                if st is None or st[0] == 0:
                    cells.append("%-34s" % "-")
                    continue
                seen = True
                calls, wall, _ = st
                cells.append("%-34s" % ("%d  %.0f ms  %.3f /call" % (calls, wall, wall / calls)))
            if seen:
                out.append("  %-22s" % stage + "".join(cells))
    # 1チャンクあたりの内訳（T2 の落ち着いた値。地物と光は F から）
    out.append("1チャンクあたりの見積り（ms。T2 の工程別の平均＋F の地物。光は F の光の合計÷地物の回数）")
    for n in names:
        stages = runs[n][4]

        def avg(phase, stage):
            st = stages.get((phase, stage))
            return st[1] / st[0] if st and st[0] else None

        parts = {}
        for stage in CHUNK_STAGES:
            v = avg("F", stage) if stage == "features" else avg("T2", stage)
            if v is not None:
                parts[stage] = v
        f_feat = stages.get(("F", "features"))
        f_light = stages.get(("F", "light"))
        if f_feat and f_feat[0] and f_light:
            parts["light"] = f_light[1] / f_feat[0]
        total = sum(parts.values())
        if total > 0:
            share = "  ".join("%s %.2f (%.0f%%)" % (k, v, 100.0 * v / total) for k, v in parts.items())
            out.append("  %-9s 合計 %.2f ms/chunk: %s" % (n, total, share))
            fill_st = stages.get(("T2", "noise_fill"))
            corners_st = stages.get(("T2", "noise_corners"))
            cells_st = stages.get(("T2", "noise_cells"))
            if fill_st and fill_st[0] and corners_st and cells_st:
                # 角点とセルは1チャンクの中で何度も呼ばれるので、doFill の回数（=チャンク数）で割って1チャンクあたりにする。
                fill = fill_st[1] / fill_st[0]
                corners = corners_st[1] / fill_st[0]
                cells = cells_st[1] / fill_st[0]
                out.append("  %-9s noise_fill %.2f ms/chunk の内訳: 角点 %.2f ms（%.0f%%）、セル %.2f ms（%.0f%%）、残り（ブロックごとの処理）%.2f ms"
                           % ("", fill, corners, 100.0 * corners / fill, cells, 100.0 * cells / fill,
                              fill - corners - cells))
                # ブロックごとの処理の細かい内訳（1チャンクあたり。64回に1回だけ測った工程は換算値）
                detail = []
                for label, name in (("地表の見積り", "prelim_in_fill"), ("水脈の中心", "aquifer_fluid"),
                                    ("水の計算（地面）", "substance_solid"), ("水の計算（空気・水・洞窟）", "substance_open"),
                                    ("状態の決定（全体）", "block_state"), ("ブロックの書き込み", "set_block"),
                                    ("高さマップ", "heightmap"), ("高速版: セルの分類", "fast_classify"),
                                    ("高速版: 空気の高さ", "fast_airfloor"), ("高速版: 地面セルの書き込み", "fast_solid")):
                    st = stages.get(("T2", name))
                    if st and st[0]:
                        detail.append("%s %.0f 回 %.2f ms" % (label, st[0] / fill_st[0], st[1] / fill_st[0]))
                if detail:
                    out.append("  %-9s 1チャンクあたり: %s" % ("", "、".join(detail)))
    return out


def _ints(text, names):
    """「name N name N ...」の並びから、数を取り出す。"""
    t = text.split()
    result = {n: 0 for n in names}
    for i in range(len(t) - 1):
        if t[i] in result:
            try:
                result[t[i]] = int(t[i + 1])
            except ValueError:
                pass
    return result


def parse_fast(meta):
    return _ints(meta.get("fast", ""), ["chunks_fast", "chunks_vanilla", "cells_air", "cells_solid", "cells_mixed", "cells_air_denied"])


def parse_paranoid(meta):
    return _ints(meta.get("paranoid", ""), ["cells", "mismatches"])


def parse_surface(meta):
    return _ints(meta.get("surface", ""), ["chunks_fast", "y_visited", "y_skipped", "verified", "mismatches"])


def count(keys, stage):
    return sum(1 for k in keys if k[0] == stage)


def first(items, n=10):
    return ", ".join("%s(%d,%d)" % k for k in sorted(items)[:n])


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--vanilla-a", required=True)
    parser.add_argument("--vanilla-b", required=True)
    parser.add_argument("--mod", required=True)
    parser.add_argument("--paranoid", help="自己点検つきで最適化ありを動かした実行（任意）")
    args = parser.parse_args()

    runs = {
        "vanilla-a": load(args.vanilla_a),
        "vanilla-b": load(args.vanilla_b),
        "mod": load(args.mod),
    }
    paranoid_run = load(args.paranoid) if args.paranoid else None
    problems = []
    notes = []

    for name, (meta, hashes, done, errors, _) in runs.items():
        if errors:
            problems.append("%s: ハーネスがエラーで止まった: %s" % (name, errors[0]))
        if not done:
            problems.append("%s: 最後まで終わっていない（# done がない）" % name)
        expected = int(meta.get("targets", "0"))
        if expected == 0 or len(hashes) != expected:
            problems.append("%s: 指紋の数が合わない（期待 %d、実際 %d）" % (name, expected, len(hashes)))

    seeds = {meta.get("seed") for meta, _, _, _, _ in runs.values()}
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

    fast = parse_fast(runs["mod"][0])
    if fast["chunks_fast"] <= 0:
        problems.append("最適化ありの実行で、高速版の充填が1チャンクも使われていない（理由: %s）"
                        % (", ".join(runs["mod"][0].get("_fast_fallback", [])) or "不明"))
    if fast["chunks_fast"] > 0 and fast["cells_air"] + fast["cells_solid"] == 0:
        problems.append("高速版は動いたが、空気・地面のセルを1つも見つけていない（判定が働いていない）")

    surface = parse_surface(runs["mod"][0])
    if str(runs["mod"][0].get("fastsurface", "true")) == "true":
        if surface["chunks_fast"] <= 0:
            problems.append("最適化ありの実行で、地表の高速化が1チャンクも使われていない（理由: %s）"
                            % (", ".join(v for v in runs["mod"][0].get("_fast_fallback", []) if v.startswith("surface_")) or "不明"))
        elif surface["y_skipped"] <= 0:
            problems.append("地表の高速化は動いたが、飛ばしたブロックが1つもない（判定が働いていない）")

    if paranoid_run is not None:
        pmeta, phashes, pdone, perrors, _ = paranoid_run
        if perrors:
            problems.append("paranoid: ハーネスがエラーで止まった: %s" % perrors[0])
        if not pdone:
            problems.append("paranoid: 最後まで終わっていない（# done がない）")
        if str(pmeta.get("fastfill", "")) != "true paranoid true":
            problems.append("paranoid: 自己点検が有効になっていない（%s）" % pmeta.get("fastfill"))
        pfast = parse_fast(pmeta)
        pp = parse_paranoid(pmeta)
        if pp["cells"] <= 0:
            problems.append("paranoid: 自己点検したセルが 0（点検が働いていない）")
        if pp["mismatches"] > 0:
            problems.append("paranoid: 空気・地面の判定がバニラの計算と食い違った: %d ブロック（%d セルを点検）。例: %s"
                            % (pp["mismatches"], pp["cells"], " / ".join(pmeta.get("_paranoid_detail", [])[:3])))
        psurf = parse_surface(pmeta)
        if str(pmeta.get("fastsurface", "true")) == "true":
            if psurf["verified"] <= 0:
                problems.append("paranoid: 地表の飛ばしを点検したブロックが 0（点検が働いていない）")
            if psurf["mismatches"] > 0:
                problems.append("paranoid: 地表の飛ばしがバニラのルールの結果と食い違った: %d ブロック（%d を点検）。例: %s"
                                % (psurf["mismatches"], psurf["verified"], " / ".join(pmeta.get("_paranoid_detail", [])[:3])))
        pset = {k for k in phashes if k not in unstable_set}
        pbad = sorted(k for k in pset if k in a and a[k] != phashes[k])
        if pbad:
            problems.append("paranoid: 出力がバニラと違う: %d チャンク（例: %s）" % (len(pbad), first(pbad)))

    lines = []
    lines.append("seed = %s" % runs["mod"][0].get("seed"))
    lines.append("比べたチャンク: 地形 %d、地物 %d（全体 %d、うち地物の不安定 %d は除外）"
                 % (count(compared, "T"), count(compared, "F"), len(a), len(unstable_full)))
    for name, (meta, _, _, _, _) in runs.items():
        lines.append("%-9s noise_chunks=%s terrain=%s features=%s elapsed_ms=%s enabled=%s"
                     % (name, meta.get("noise_chunks"), meta.get("terrain_chunks"), meta.get("features_chunks"),
                        meta.get("elapsed_ms"), meta.get("enabled")))
    lines.append("高速版: 使ったチャンク %d、バニラに任せたチャンク %d。セル: 空気 %d、地面 %d、どちらとも言えない %d"
                 "（空気だが高さの証明が足りず見送り %d）"
                 % (fast["chunks_fast"], fast["chunks_vanilla"], fast["cells_air"], fast["cells_solid"], fast["cells_mixed"],
                    fast["cells_air_denied"]))
    total_cells = fast["cells_air"] + fast["cells_solid"] + fast["cells_mixed"]
    if total_cells:
        lines.append("  セルの内訳: 空気 %.1f%%、地面 %.1f%%、混在 %.1f%%（飛ばせたセル %.1f%%）"
                     % (100.0 * fast["cells_air"] / total_cells, 100.0 * fast["cells_solid"] / total_cells,
                        100.0 * fast["cells_mixed"] / total_cells,
                        100.0 * (fast["cells_air"] + fast["cells_solid"]) / total_cells))
    for reason in runs["mod"][0].get("_fast_fallback", []):
        lines.append("  バニラに任せた理由: " + reason)
    if surface["y_visited"]:
        lines.append("地表の高速化: 使ったチャンク %d。ブロックを見た %d 回のうち、飛ばせたのは %d 回（%.1f%%）"
                     % (surface["chunks_fast"], surface["y_visited"], surface["y_skipped"],
                        100.0 * surface["y_skipped"] / surface["y_visited"]))
    if paranoid_run is not None:
        pp = parse_paranoid(paranoid_run[0])
        lines.append("自己点検: %d セルをバニラの計算と照合、食い違い %d ブロック" % (pp["cells"], pp["mismatches"]))
        ps = parse_surface(paranoid_run[0])
        lines.append("自己点検（地表）: %d ブロックをバニラのルールと照合、食い違い %d" % (ps["verified"], ps["mismatches"]))
    interp = runs["mod"][0].get("_interp", [])
    if interp:
        rows = []
        for v in interp:
            t = v.split()
            if len(t) == 5 and t[1] == "calls" and t[3] == "wall_ms":
                rows.append((float(t[4]), t[0], int(t[2])))
        total = sum(r[0] for r in rows)
        lines.append("補間器ごとの角点の計算時間（全期間の合計。名前は式の種類と宣言上の範囲）")
        for wall, key, calls in sorted(rows, reverse=True):
            lines.append("  %-60s %6d 回 %8.0f ms（%4.1f%%）" % (key, calls, wall, 100.0 * wall / total if total else 0.0))
    lines.extend("メモ: " + n for n in notes)
    lines.extend(timing_report(runs))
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
