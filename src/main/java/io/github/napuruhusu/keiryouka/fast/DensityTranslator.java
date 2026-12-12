package io.github.napuruhusu.keiryouka.fast;

import io.github.napuruhusu.keiryouka.core.CellClassifier;
import io.github.napuruhusu.keiryouka.core.DensityProgram;
import java.util.IdentityHashMap;
import java.util.List;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;

/**
 * NoiseChunk が包み終えた密度関数の木を、{@link DensityProgram} に写す。
 *
 * <p>補間器（NoiseInterpolator）より外側の、足し算・掛け算・min/max・範囲選択などの薄い部分だけを読む。
 * 補間器の中身（ノイズの計算）は読まない（角点の値は実行時に分かっているので、式の葉にするだけ）。
 * 知らない部品が1つでもあれば {@link Unsupported} を投げ、そのチャンクはバニラの処理に任せる。
 * 木は同じ部品を共有していることがあるので、同じオブジェクトは1回だけ写す。
 */
final class DensityTranslator {
    /** 読めない部品があった。 */
    static final class Unsupported extends Exception {
        private static final long serialVersionUID = 1L;

        Unsupported(String message) {
            super(message, null, false, false);
        }
    }

    static final class Result {
        final DensityProgram program;
        final int density;
        final CellClassifier.Veins veins;
        final int toggle;
        final int ridged;

        Result(DensityProgram program, int density, CellClassifier.Veins veins, int toggle, int ridged) {
            this.program = program;
            this.density = density;
            this.veins = veins;
            this.toggle = toggle;
            this.ridged = ridged;
        }
    }

    private final DensityProgram.Builder builder = DensityProgram.builder();
    private final IdentityHashMap<DensityFunction, Integer> memo = new IdentityHashMap<>();
    private final IdentityHashMap<NoiseChunk.NoiseInterpolator, Integer> interpolatorIndex = new IdentityHashMap<>();

    private DensityTranslator(List<NoiseChunk.NoiseInterpolator> interpolators) {
        for (int i = 0; i < interpolators.size(); i++) {
            interpolatorIndex.put(interpolators.get(i), i);
        }
    }

    static Result translate(
            List<NoiseChunk.NoiseInterpolator> interpolators,
            DensityFunction finalDensity,
            DensityFunction veinToggle,
            DensityFunction veinRidged,
            boolean veinsEnabled) throws Unsupported {
        DensityTranslator t = new DensityTranslator(interpolators);
        int density = t.node(finalDensity);
        CellClassifier.Veins veins = CellClassifier.Veins.DISABLED;
        int toggle = -1;
        int ridged = -1;
        if (veinsEnabled) {
            try {
                toggle = t.node(veinToggle);
                ridged = t.node(veinRidged);
                veins = CellClassifier.Veins.PROVABLE;
            } catch (Unsupported e) {
                veins = CellClassifier.Veins.UNKNOWN;
            }
        }
        return new Result(t.builder.build(), density, veins, toggle, ridged);
    }

    private int node(DensityFunction f) throws Unsupported {
        Integer hit = memo.get(f);
        if (hit != null) {
            return hit;
        }
        int id = build(f);
        memo.put(f, id);
        return id;
    }

    private int build(DensityFunction f) throws Unsupported {
        if (f instanceof NoiseChunk.NoiseInterpolator) {
            Integer index = interpolatorIndex.get(f);
            if (index == null) {
                throw new Unsupported("interpolator is not in the chunk's list");
            }
            return builder.corners(index);
        }
        if (f instanceof DensityFunctions.Constant) {
            return builder.constant(((DensityFunctions.Constant) f).value());
        }
        if (f instanceof DensityFunctions.Ap2) {
            DensityFunctions.Ap2 ap = (DensityFunctions.Ap2) f;
            DensityFunction second = ap.argument2();
            int x = node(ap.argument1());
            int y = node(second);
            DensityFunctions.TwoArgumentSimpleFunction.Type type = ap.type();
            if (type == DensityFunctions.TwoArgumentSimpleFunction.Type.ADD) {
                return builder.add(x, y);
            } else if (type == DensityFunctions.TwoArgumentSimpleFunction.Type.MUL) {
                return builder.mul(x, y);
            } else if (type == DensityFunctions.TwoArgumentSimpleFunction.Type.MIN) {
                return builder.min(x, y, second.minValue());
            } else if (type == DensityFunctions.TwoArgumentSimpleFunction.Type.MAX) {
                return builder.max(x, y, second.maxValue());
            }
            throw new Unsupported("Ap2 type " + type);
        }
        if (f instanceof DensityFunctions.MulOrAdd) {
            DensityFunctions.MulOrAdd m = (DensityFunctions.MulOrAdd) f;
            int x = node(m.input());
            if (m.specificType() == DensityFunctions.MulOrAdd.Type.MUL) {
                return builder.mulConst(x, m.argument());
            } else if (m.specificType() == DensityFunctions.MulOrAdd.Type.ADD) {
                return builder.addConst(x, m.argument());
            }
            throw new Unsupported("MulOrAdd type " + m.specificType());
        }
        if (f instanceof DensityFunctions.Mapped) {
            DensityFunctions.Mapped m = (DensityFunctions.Mapped) f;
            int x = node(m.input());
            DensityFunctions.Mapped.Type type = m.type();
            if (type == DensityFunctions.Mapped.Type.ABS) {
                return builder.abs(x);
            } else if (type == DensityFunctions.Mapped.Type.SQUARE) {
                return builder.square(x);
            } else if (type == DensityFunctions.Mapped.Type.CUBE) {
                return builder.cube(x);
            } else if (type == DensityFunctions.Mapped.Type.HALF_NEGATIVE) {
                return builder.halfNegative(x);
            } else if (type == DensityFunctions.Mapped.Type.QUARTER_NEGATIVE) {
                return builder.quarterNegative(x);
            } else if (type == DensityFunctions.Mapped.Type.SQUEEZE) {
                return builder.squeeze(x);
            }
            throw new Unsupported("Mapped type " + type);
        }
        if (f instanceof DensityFunctions.Clamp) {
            DensityFunctions.Clamp c = (DensityFunctions.Clamp) f;
            return builder.clamp(node(c.input()), c.minValue(), c.maxValue());
        }
        if (f instanceof DensityFunctions.RangeChoice) {
            DensityFunctions.RangeChoice r = (DensityFunctions.RangeChoice) f;
            int input = node(r.input());
            int in = node(r.whenInRange());
            int out = node(r.whenOutOfRange());
            return builder.rangeChoice(input, r.minInclusive(), r.maxExclusive(), in, out);
        }
        if (f instanceof DensityFunctions.YClampedGradient) {
            DensityFunctions.YClampedGradient g = (DensityFunctions.YClampedGradient) f;
            return builder.yGradient(g.fromY(), g.toY(), g.fromValue(), g.toValue());
        }
        if (f instanceof DensityFunctions.BlendDensity) {
            // Blender が空のときだけここに来る（呼び出し側で保証）。空の Blender は値をそのまま返す。
            return node(((DensityFunctions.BlendDensity) f).input());
        }
        throw new Unsupported(f.getClass().getName());
    }
}
