package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.structure.Example;
import dev.concord.structure.Examples;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.TestFunction;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Every structure JEI shows (structure/Examples) set down in the test room block by block and put to
 * the game's own check of it two seconds on: an example the game wouldn't take as that structure
 * fails here, so the pages can't drift from the rules.
 */
@GameTestHolder(Concord.MODID)
public final class ExampleTests {
    private ExampleTests() {
    }

    /** Where an example's low corner goes in the room (7 × 9 × 7, its floor under y 1). */
    private static final BlockPos CORNER = new BlockPos(0, 1, 0);

    @GameTestGenerator
    public static List<TestFunction> examples() {
        List<TestFunction> out = new ArrayList<>();
        for (Example e : Examples.all()) {
            String name = "exampletests." + (e.id() + "_" + e.size()).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("_+$", "");
            out.add(new TestFunction("examples", name, Concord.MODID + ":" + Build.ROOM, 100, 0, true, helper -> {
                int[] r = e.reach();
                if (r[0] > 7 || r[1] > 8 || r[2] > 7) helper.fail("it doesn't fit the room: " + r[0] + " × " + r[1] + " × " + r[2]);
                e.blocks().forEach((p, state) -> helper.setBlock(CORNER.offset(p), state));
                helper.runAfterDelay(40, () -> {
                    String problem = e.check().problem(helper.getLevel(), helper.absolutePos(CORNER));
                    if (problem != null) helper.fail("the game doesn't take it: " + problem);
                    helper.succeed();
                });
            }));
        }
        return out;
    }
}
