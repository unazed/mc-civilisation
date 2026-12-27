package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.item.Card;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Set;
import java.util.TreeSet;

/** Every item's card (item/Card): each block says what it is, nothing a card says is a bare key, and the journal's index (sim/Index) has them all. */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class CardTests {
    private CardTests() {
    }

    private static void words(Component text, Set<String> missing) {
        if (text.getContents() instanceof TranslatableContents t && !Language.getInstance().has(t.getKey())) missing.add(t.getKey());
    }

    @GameTest(template = Yard.TEMPLATE, batch = "cards")
    public static void everyCardHasItsWords(GameTestHelper helper) {
        Set<String> missing = new TreeSet<>();
        Set<String> found = new TreeSet<>();
        int cards = 0;
        for (Item item : BuiltInRegistries.ITEM) {
            Card card = Card.of(new ItemStack(item));
            if (card == null) continue;
            cards++;
            boolean says = Language.getInstance().has(card.what());
            if (!says && (item instanceof BlockItem || !(item instanceof net.minecraft.world.item.TieredItem) && (!card.rows().isEmpty() || !card.controls().isEmpty()))) missing.add(card.what());
            for (Card.Row r : card.rows()) {
                if (!Language.getInstance().has(r.fact().key())) missing.add(r.fact().key());
                words(r.value(), missing);
            }
            for (Card.Control c : card.controls()) {
                if (!Language.getInstance().has(c.button().key())) missing.add(c.button().key());
                words(c.does(), missing);
            }
            // The journal's rule for its longer words: no number that could run out of date.
            String problem = dev.concord.sim.JournalFigures.problem(Language.getInstance().getOrDefault(card.what() + ".more", ""));
            if (problem != null) missing.add(card.what() + ".more: " + problem);
            // Whatever has a card's in the journal's index (more words only where the card leaves something out).
            String section = dev.concord.sim.Index.section(dev.concord.sim.Index.key(card.key()));
            if ((says || !card.rows().isEmpty()) && section == null) missing.add(card.key() + " is under no heading of the index");
            if (section != null) found.add(dev.concord.sim.Index.key(card.key()));
            StringBuilder line = new StringBuilder(new ItemStack(item).getHoverName().getString()).append(" | ").append(says ? Language.getInstance().getOrDefault(card.what()) : "-");
            card.rows().forEach(r -> line.append(" | ").append(Language.getInstance().getOrDefault(r.fact().key())).append(": ").append(r.value().getString()));
            card.controls().forEach(c -> line.append(" | [").append(Language.getInstance().getOrDefault(c.button().key())).append("] ").append(c.does().getString()));
            com.mojang.logging.LogUtils.getLogger().debug("card: {}", line);
        }
        for (var e : dev.concord.sim.Index.SECTIONS.entrySet()) {
            if (!Language.getInstance().has("concord.journal.index." + e.getKey())) missing.add("concord.journal.index." + e.getKey());
            for (String key : e.getValue()) {
                if (e.getKey().equals(dev.concord.sim.Index.FLUIDS)) {
                    if (!Language.getInstance().has("concord.fluid." + key) && !Language.getInstance().has("concord.carried." + key)) missing.add("the index's " + key + " has no name");
                } else if (!found.contains(key)) missing.add("the index's " + key + " is no item's");
                for (String o : dev.concord.sim.Index.alongside(key)) if (dev.concord.sim.Index.section(o) == null) missing.add(key + " goes with " + o + ", which isn't in the index");
            }
        }
        // A tool hits as the game's own tooltip says it does.
        String pick = Card.of(new ItemStack(dev.concord.ConcordRegistry.COPPER_PICK.get())).rows().stream()
                .filter(r -> r.fact() == Card.Fact.ATTACK || r.fact() == Card.Fact.ATTACK_SPEED).map(r -> r.value().getString()).toList().toString();
        helper.assertTrue(pick.equals("[3.5, 1.2]"), "a copper pickaxe's attack: " + pick);
        helper.assertTrue(cards > 100, "only " + cards + " cards");
        helper.assertTrue(missing.isEmpty(), "without words: " + missing);
        helper.succeed();
    }
}
