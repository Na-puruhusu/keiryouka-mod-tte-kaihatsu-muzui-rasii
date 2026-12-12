package io.github.napuruhusu.keiryouka.mixin;

import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.world.level.levelgen.Beardifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 構造物（村など）が地形を変える項（Beardifier）が空かどうかを調べるための口。 */
@Mixin(Beardifier.class)
public interface BeardifierAccess {
    @Accessor("pieceIterator")
    ObjectListIterator<?> keiryouka$pieceIterator();

    @Accessor("junctionIterator")
    ObjectListIterator<?> keiryouka$junctionIterator();
}
