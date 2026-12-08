package io.github.napuruhusu.keiryouka.verify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 検証の計画と指紋の性質を確かめる。JUnit は使わず、{@code java} だけで動かす（失敗したら例外で終わる）。
 */
public final class VerifyPlanTest {
    private static int checks;

    public static void main(String[] args) {
        sameSeedSamePlan();
        differentSeedDifferentPlan();
        counts();
        noDuplicatesAndSeparated();
        keepsAwayFromOrigin();
        featuresPatchesArePreparedFirst();
        innerChunksAreSurroundedByPreparedOnes();
        hashIsSensitive();
        System.out.println("VerifyPlanTest ok (" + checks + " checks)");
    }

    private static void sameSeedSamePlan() {
        List<VerifyPlan.Target> a = VerifyPlan.plan(12345L, 4, 12, 2, 8, 1500);
        List<VerifyPlan.Target> b = VerifyPlan.plan(12345L, 4, 12, 2, 8, 1500);
        check(a.equals(b), "same seed must give the same plan");
    }

    private static void differentSeedDifferentPlan() {
        List<VerifyPlan.Target> a = VerifyPlan.plan(1L, 4, 12, 2, 8, 1500);
        List<VerifyPlan.Target> b = VerifyPlan.plan(2L, 4, 12, 2, 8, 1500);
        check(!a.equals(b), "different seeds should give different plans");
    }

    private static void counts() {
        List<VerifyPlan.Target> plan = VerifyPlan.plan(7L, 3, 10, 2, 6, 1500);
        check(count(plan, VerifyPlan.TERRAIN) == 3 * 10 * 10, "terrain count");
        check(count(plan, VerifyPlan.PREPARE) == 2 * 8 * 8, "prepare count (inner + one ring)");
        check(count(plan, VerifyPlan.FEATURES) == 2 * 6 * 6, "features count (inner only)");
        check(plan.stream().filter(VerifyPlan.Target::hashed).count() == 3 * 10 * 10 + 2 * 6 * 6, "hashed count");
    }

    private static void noDuplicatesAndSeparated() {
        for (long seed = -20; seed <= 20; seed++) {
            List<VerifyPlan.Target> plan = VerifyPlan.plan(seed, 6, 16, 4, 12, 1500);
            Set<String> seen = new HashSet<>();
            for (VerifyPlan.Target t : plan) {
                check(seen.add(t.stage() + ":" + t.cx() + ":" + t.cz()), "duplicate " + t + " seed " + seed);
            }
            // 地形のチャンクと、地物（下ごしらえを含む）のチャンクは、PATCH_MARGIN 以上離れている。
            for (VerifyPlan.Target a : plan) {
                if (a.stage() != VerifyPlan.TERRAIN) {
                    continue;
                }
                for (VerifyPlan.Target b : plan) {
                    if (b.stage() == VerifyPlan.TERRAIN) {
                        continue;
                    }
                    int dx = Math.abs(a.cx() - b.cx());
                    int dz = Math.abs(a.cz() - b.cz());
                    if (Math.max(dx, dz) < VerifyPlan.PATCH_MARGIN) {
                        throw new AssertionError("terrain and features chunks too close: " + a + " " + b + " seed " + seed);
                    }
                }
            }
            checks++;
        }
    }

    private static void keepsAwayFromOrigin() {
        for (long seed = 0; seed < 50; seed++) {
            for (VerifyPlan.Target t : VerifyPlan.plan(seed, 6, 16, 4, 12, 1500)) {
                check(Math.max(Math.abs(t.cx()), Math.abs(t.cz())) > VerifyPlan.ORIGIN_MARGIN,
                        "too close to the origin: " + t);
            }
        }
    }

    /** 地形のあとに、(下ごしらえ → 指紋) の組がパッチの数だけ並ぶ。 */
    private static void featuresPatchesArePreparedFirst() {
        List<VerifyPlan.Target> plan = VerifyPlan.plan(99L, 2, 5, 3, 4, 1500);
        StringBuilder runs = new StringBuilder();
        char last = 0;
        for (VerifyPlan.Target t : plan) {
            if (t.stage() != last) {
                runs.append(t.stage());
                last = t.stage();
            }
        }
        check(runs.toString().equals("TPFPFPF"), "stage order must be T then (P F) per patch, got " + runs);
    }

    /** 指紋を取る内側のチャンクは、周囲8つも含めて、すべて先に下ごしらえされている。 */
    private static void innerChunksAreSurroundedByPreparedOnes() {
        for (long seed = 0; seed < 30; seed++) {
            List<VerifyPlan.Target> plan = VerifyPlan.plan(seed, 0, 4, 3, 6, 1500);
            Set<String> prepared = new HashSet<>();
            List<VerifyPlan.Target> order = new ArrayList<>(plan);
            for (VerifyPlan.Target t : order) {
                if (t.stage() == VerifyPlan.PREPARE) {
                    prepared.add(t.cx() + ":" + t.cz());
                } else if (t.stage() == VerifyPlan.FEATURES) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            check(prepared.contains((t.cx() + dx) + ":" + (t.cz() + dz)),
                                    "neighbour of " + t + " was not prepared yet");
                        }
                    }
                }
            }
        }
    }

    private static void hashIsSensitive() {
        int[] values = new int[4096];
        for (int i = 0; i < values.length; i++) {
            values[i] = (i * 31) % 17;
        }
        long base = fold(values);
        check(base == fold(values.clone()), "hash must be reproducible");

        int[] changed = values.clone();
        changed[2000] ^= 1;
        check(base != fold(changed), "single value change must change the hash");

        int[] swapped = values.clone();
        int tmp = swapped[10];
        swapped[10] = swapped[11];
        swapped[11] = tmp;
        check(values[10] == values[11] || base != fold(swapped), "order must matter");

        int[] shorter = new int[values.length - 1];
        System.arraycopy(values, 0, shorter, 0, shorter.length);
        check(base != fold(shorter), "length must matter");
    }

    private static long count(List<VerifyPlan.Target> plan, char stage) {
        return plan.stream().filter(t -> t.stage() == stage).count();
    }

    private static long fold(int[] values) {
        long h = BlockHash.start();
        for (int v : values) {
            h = BlockHash.mix(h, v);
        }
        return h;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
