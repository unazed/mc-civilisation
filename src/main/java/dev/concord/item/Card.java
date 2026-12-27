package dev.concord.item;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * An item's card, its hover text (the owner's layout, 2026-12-27): what it is in a line, what it needs and
 * its limits as a label and a value each, then how it's used. A block or item only says its facts
 * ({@link Carded}); their order, names and units are {@link Fact}'s, so the same thing reads the same
 * everywhere. Drawn by client/CardTooltip. What wants explaining belongs in the journal, not here.
 */
public final class Card implements TooltipComponent {
    /** Everything a card can say, in the order it says it, and what it's measured in. */
    public enum Fact {
        // What it has to have, and how it's built.
        NEEDS, BY, MATERIAL, SIZE, BORE, STROKE, ROW, TUBES, PADDLES, ARMS, HOLDS, DEPTH("cm"), FILLS_TO("%"),
        // What it does.
        MESHES, PER_TURN("L"), CARRIES("L/s"), WATERS("blocks"), LIFTS("m"), SPAN("m"), HAND_PUSH("Pa"), SHAFT_PUSH("Pa"), EFFICIENCY("%"),
        MAKES, WORKING("N·m"), TENSION("N"), SPEED("rpm"), STALL("N·m"), PRESSURE("kPa"),
        // What it stands.
        LIFTS_AT("kPa"), RELIEF("kPa"), BURSTS("kPa"), FAILS("°C"), HOTTEST("°C"), MELTS("°C"), SHEARS("N·m"), SLIPS("N·m"), ROPE_WEARS("N"),
        // A tool.
        DIGS_AS, DIG_SPEED, USES, WORK_RATE, ATTACK, ATTACK_SPEED,
        // Its body.
        MASS("kg"), INERTIA("kg·m²"), FRICTION("N·m"), DRAG("N·m per rpm"),
        // This one's own.
        CONTENTS, STRUCK, BOUND, DRAFT;

        public final String unit;

        Fact() {
            this("");
        }

        Fact(String unit) {
            this.unit = unit;
        }

        public String key() {
            return "concord.card.fact." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** How something's used, in the order a card says it. */
    public enum Button {
        USE, SNEAK_USE, HIT, SNEAK_HIT, WRENCH, SNEAK_WRENCH;

        public String key() {
            return "concord.card.button." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record Row(Fact fact, Component value) {
    }

    public record Control(Button button, Component does) {
    }

    /** Better or bigger makes of a thing: the same words. */
    private static final Set<String> MAKES = Set.of("joinery_", "large_");

    private final String key;
    private final List<Row> rows = new ArrayList<>();
    private final List<Control> controls = new ArrayList<>();

    private Card(String key) {
        this.key = key;
    }

    /** An item's card; of anything not the mod's, null. */
    public static Card of(ItemStack stack) {
        Item item = stack.getItem();
        var id = BuiltInRegistries.ITEM.getKey(item);
        if (!id.getNamespace().equals(dev.concord.Concord.MODID)) return null;
        Object what = item instanceof BlockItem b ? b.getBlock() : item;
        Carded carded = what instanceof Carded c ? c : null;
        String own = carded == null ? null : carded.cardKey();
        Card card = new Card(own == null ? key(id.getPath()) : own);
        if (carded != null) carded.card(card, stack);
        else if (item instanceof TieredItem t) card.tool(t, stack);
        card.rows.sort(Comparator.comparing(Row::fact));
        card.controls.sort(Comparator.comparing(Control::button));
        return card;
    }

    /** A pickaxe, an axe, a hoe: all of it from its material and its own attributes. */
    private void tool(TieredItem item, ItemStack stack) {
        Tier tier = item.getTier();
        if (item instanceof PickaxeItem) {
            var not = tier.getIncorrectBlocksForDrops();
            if (not.equals(BlockTags.INCORRECT_FOR_STONE_TOOL)) words(Fact.DIGS_AS, "stone_pickaxe");
            else if (not.equals(BlockTags.INCORRECT_FOR_IRON_TOOL)) words(Fact.DIGS_AS, "iron_pickaxe");
        }
        num(Fact.DIG_SPEED, tier.getSpeed()).num(Fact.USES, stack.getMaxDamage());
        text(Fact.WORK_RATE, Component.literal("× " + String.format(java.util.Locale.ROOT, "%.2f", dev.concord.sim.Tools.speed(tier.getSpeed()))));
        // On top of what a bare hand has.
        double[] hand = {1, 4};
        stack.getAttributeModifiers().forEach(EquipmentSlot.MAINHAND, (attribute, m) -> {
            if (attribute.is(Attributes.ATTACK_DAMAGE)) hand[0] += m.amount();
            if (attribute.is(Attributes.ATTACK_SPEED)) hand[1] += m.amount();
        });
        num(Fact.ATTACK, hand[0]).num(Fact.ATTACK_SPEED, hand[1]);
    }

    /** The card for the item's own tooltip, where the game says how it hits already. */
    public Card inTooltip() {
        Card out = new Card(key);
        for (Row r : rows) if (r.fact() != Fact.ATTACK && r.fact() != Fact.ATTACK_SPEED) out.rows.add(r);
        out.controls.addAll(controls);
        return out;
    }

    /** What an item's words are kept under, by its name: a joinery or a large one's are the plain one's. */
    public static String key(String path) {
        for (String make : MAKES) if (path.startsWith(make)) return key(path.substring(make.length()));
        return path;
    }

    public String key() {
        return key;
    }

    /** What it is, a line (a lang key; an item with none has no line). */
    public String what() {
        return "concord.card." + key;
    }

    public List<Row> rows() {
        return rows;
    }

    public List<Control> controls() {
        return controls;
    }

    private static Component unit(Fact fact, String number) {
        return Component.literal(fact.unit.isEmpty() ? number : fact.unit.equals("%") ? number + "%" : number + " " + fact.unit);
    }

    public Card num(Fact fact, double value) {
        return text(fact, unit(fact, dev.concord.power.KineticBlock.num(value)));
    }

    public Card range(Fact fact, double least, double most) {
        return text(fact, unit(fact, dev.concord.power.KineticBlock.num(least) + "–" + dev.concord.power.KineticBlock.num(most)));
    }

    /** A fact in words: concord.card.value.&lt;key&gt;; numbers in it are written as everywhere. */
    public Card words(Fact fact, String key, Object... args) {
        Object[] a = args.clone();
        for (int i = 0; i < a.length; i++) if (a[i] instanceof Number n) a[i] = dev.concord.power.KineticBlock.num(n.doubleValue());
        return text(fact, Component.translatable("concord.card.value." + key, a));
    }

    public Card text(Fact fact, Component value) {
        rows.add(new Row(fact, value));
        return this;
    }

    /** What a button does: concord.card.does.&lt;key&gt;. */
    public Card does(Button button, String key) {
        controls.add(new Control(button, Component.translatable("concord.card.does." + key)));
        return this;
    }

    /** A part of a shaft's: what shears it, its inertia and its friction. */
    public Card body(double shears, double inertia, double friction) {
        return num(Fact.SHEARS, shears).num(Fact.INERTIA, inertia).num(Fact.FRICTION, friction);
    }
}
