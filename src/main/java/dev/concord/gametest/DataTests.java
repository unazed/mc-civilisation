package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.data.ConcordData;
import dev.concord.room.Box;
import dev.concord.sim.logistics.Distribution;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The saved data: a save written before each structure's settings were kept together (a list per
 * setting) still loads, writes back the same lists, and forgetting the structure clears every one.
 * Built off the world (an empty ConcordData), so it needs only the server's registries.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class DataTests {
    private DataTests() {
    }

    private static final String DIM = "concord:data_test";
    private static final BlockPos AT = new BlockPos(5, 64, -7), STORE = new BlockPos(9, 64, -7);
    /** The lists each structure's settings are saved in. */
    private static final List<String> LISTS = List.of("marks", "names", "cropMix", "links", "linkDraws", "linkRules", "linkSent",
            "allowed", "mineTargets", "plans", "workplaces");

    private static CompoundTag at(String key) {
        CompoundTag t = new CompoundTag();
        t.putString("dimension", DIM);
        t.putLong(key, AT.asLong());
        return t;
    }

    private static ListTag list(Tag... tags) {
        ListTag l = new ListTag();
        for (Tag t : tags) l.add(t);
        return l;
    }

    /** One structure's every setting, laid out as the save had them before. */
    private static CompoundTag oldSave() {
        CompoundTag tag = new CompoundTag();
        CompoundTag marks = at("controller");
        marks.putIntArray("boxes", new int[]{0, 64, -9, 4, 66, -5});
        CompoundTag name = at("controller");
        name.putString("name", "Mill Lane");
        CompoundTag mix = at("farm");
        CompoundTag m = new CompoundTag();
        m.putInt("minecraft:wheat_seeds", 70);
        m.putInt("minecraft:carrot", 30);
        mix.put("mix", m);
        CompoundTag links = at("structure");
        links.putLongArray("from", new long[]{STORE.asLong()});
        links.putLongArray("to", new long[]{STORE.asLong()});
        CompoundTag draws = at("structure");
        draws.putLong("stockpile", STORE.asLong());
        draws.put("goods", list(StringTag.valueOf("fuel")));
        CompoundTag rules = at("structure");
        rules.putString("good", "minecraft:wheat");
        CompoundTag row = new CompoundTag();
        row.putString("to", String.valueOf(STORE.asLong()));
        row.putString("kind", "REST");
        row.putDouble("value", 0);
        rules.put("rules", list(row));
        CompoundTag sent = at("structure");
        sent.putLong("day", 12);
        sent.putString("good", "minecraft:wheat");
        CompoundTag n = new CompoundTag(), o = new CompoundTag();
        n.putLong(String.valueOf(STORE.asLong()), 9);
        o.putDouble(String.valueOf(STORE.asLong()), 0.5);
        sent.put("sent", n);
        sent.put("owed", o);
        CompoundTag allowed = at("structure");
        allowed.putString("group", "concord:fuel");
        allowed.put("items", list(StringTag.valueOf("minecraft:coal"), StringTag.valueOf("minecraft:charcoal")));
        CompoundTag target = at("mine");
        target.putDouble("target", 24);
        CompoundTag plan = at("workshop");
        plan.putString("item", "minecraft:wheat");
        plan.putDouble("rate", 3.5);
        CompoundTag work = at("pos");
        work.putInt("prio", 2);
        work.putInt("cap", 4);
        tag.put("marks", list(marks));
        tag.put("names", list(name));
        tag.put("cropMix", list(mix));
        tag.put("links", list(links));
        tag.put("linkDraws", list(draws));
        tag.put("linkRules", list(rules));
        tag.put("linkSent", list(sent));
        tag.put("allowed", list(allowed));
        tag.put("mineTargets", list(target));
        tag.put("plans", list(plan));
        tag.put("workplaces", list(work));
        return tag;
    }

    private static void check(GameTestHelper helper, boolean ok, String what) {
        if (!ok) helper.fail(what);
    }

    private static Set<Tag> entries(CompoundTag tag, String list) {
        return new HashSet<>(tag.getList(list, Tag.TAG_COMPOUND));
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20)
    public static void anOldSaveLoadsAndIsForgottenInOne(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        CompoundTag old = oldSave();
        ConcordData data = ConcordData.load(old, registries);

        check(helper, data.marks(DIM, AT).equals(List.of(new Box(0, 64, -9, 4, 66, -5))), "marks: " + data.marks(DIM, AT));
        check(helper, data.controllersIn(DIM).equals(List.of(AT)), "controllers: " + data.controllersIn(DIM));
        check(helper, data.structureName(DIM, AT).equals("Mill Lane"), "name");
        check(helper, data.cropMix(DIM, AT).equals(Map.of("minecraft:wheat_seeds", 70, "minecraft:carrot", 30)), "mix: " + data.cropMix(DIM, AT));
        check(helper, List.of(STORE).equals(data.links(DIM, AT, ConcordData.LINK_FROM)), "links from");
        check(helper, List.of(STORE).equals(data.links(DIM, AT, ConcordData.LINK_TO)), "links to");
        check(helper, Set.of("fuel").equals(data.draws(DIM, AT, STORE)), "draws");
        check(helper, List.of(new Distribution.Rule(String.valueOf(STORE.asLong()), Distribution.Kind.REST, 0))
                .equals(data.rules(DIM, AT, "minecraft:wheat")), "rules");
        check(helper, data.sentOn(DIM, AT, "minecraft:wheat", String.valueOf(STORE.asLong()), 12) == 9, "sent");
        check(helper, List.of("minecraft:coal", "minecraft:charcoal").equals(data.allowed(DIM, AT, "concord:fuel")), "allowed");
        check(helper, data.mineTarget(DIM, AT).orElse(-1.0) == 24, "mine target");
        check(helper, data.plans(DIM, AT).equals(Map.of("minecraft:wheat", 3.5)), "plans");
        check(helper, data.priority(DIM, AT) == 2 && data.cap(DIM, AT) == 4, "priority and cap");

        CompoundTag again = data.save(new CompoundTag(), registries);
        for (String list : LISTS) {
            check(helper, entries(again, list).equals(entries(old, list)), list + " written back differently: " + again.get(list));
        }

        data.forgetStructure(DIM, AT);
        check(helper, data.marks(DIM, AT).isEmpty() && data.controllersIn(DIM).isEmpty(), "marks kept");
        check(helper, data.structureName(DIM, AT).isEmpty() && data.cropMix(DIM, AT).isEmpty(), "name or mix kept");
        check(helper, data.links(DIM, AT, ConcordData.LINK_FROM) == null && data.draws(DIM, AT, STORE) == null
                && data.rulesOf(DIM, AT).isEmpty() && data.allowed(DIM, AT, "concord:fuel") == null, "links kept");
        check(helper, data.sentOn(DIM, AT, "minecraft:wheat", String.valueOf(STORE.asLong()), 12) == 0, "sent kept");
        check(helper, data.mineTarget(DIM, AT).isEmpty() && data.plans(DIM, AT).isEmpty(), "target or plan kept");
        check(helper, data.priority(DIM, AT) == dev.concord.sim.JobAllocation.NORMAL && data.cap(DIM, AT) == -1, "workplace kept");
        CompoundTag none = data.save(new CompoundTag(), registries);
        for (String list : LISTS) check(helper, none.getList(list, Tag.TAG_COMPOUND).isEmpty(), list + " still saved");
        helper.succeed();
    }
}
