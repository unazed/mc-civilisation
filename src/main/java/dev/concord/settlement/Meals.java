package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.bus.api.IEventBus;

import java.util.HashMap;
import java.util.Map;

/**
 * Food values: what an item is worth to eat. Eating itself is in Economy (villagers sit down to
 * meals by their timetables); the settlement pass is in TickSchedule.
 */
public final class Meals {
    /** Whether an item smelts into another food, i.e. it's uncooked. Cleared when recipes reload. */
    private static final Map<Item, Boolean> UNCOOKED = new HashMap<>();

    private Meals() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.AddReloadListenerEvent.class, e -> UNCOOKED.clear());
    }

    // ---- food values ----

    /** Nutrition points one item gives villagers, or 0 if it isn't food they'll eat (harmful effects). */
    public static double points(ServerLevel level, ItemStack stack) {
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null || food.nutrition() <= 0) return 0;
        for (FoodProperties.PossibleEffect e : food.effects()) {
            if (e.effect().getEffect().value().getCategory() == MobEffectCategory.HARMFUL) return 0;
        }
        double pts = food.nutrition();
        if (uncooked(level, stack)) pts *= ConcordConfig.UNCOOKED_FACTOR.get();
        return pts;
    }

    /** How good a food is, 0 to 1 (Fare.quality): what's in it, and whether it's been cooked. */
    public static double quality(ServerLevel level, ItemStack stack) {
        FoodProperties food = stack.get(DataComponents.FOOD);
        return food == null ? 0 : dev.concord.sim.Fare.quality(food.nutrition(), food.saturation(), uncooked(level, stack));
    }

    private static boolean uncooked(ServerLevel level, ItemStack stack) {
        return UNCOOKED.computeIfAbsent(stack.getItem(), item -> level.getRecipeManager()
                .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(stack.copyWithCount(1)), level)
                .map(r -> r.value().getResultItem(level.registryAccess()).has(DataComponents.FOOD))
                .orElse(false));
    }

    /**
     * What eating one of a food leaves behind (a stew's bowl, a honey bottle's bottle), or empty:
     * what the item says it leaves, or what its food says eating it turns it into (vanilla's stews).
     */
    public static ItemStack leaves(ItemStack food) {
        ItemStack left = food.getCraftingRemainingItem();
        if (!left.isEmpty()) return left;
        FoodProperties props = food.get(DataComponents.FOOD);
        return props == null ? ItemStack.EMPTY : props.usingConvertsTo().map(ItemStack::copy).orElse(ItemStack.EMPTY);
    }

    /** Food in a settlement (its stockpiles, leftovers, markets' shelves and people's own), in servings. */
    public static double foodServings(ServerLevel level, ConcordData data, Settlement s) {
        return Economy.servingsHeld(level, data, s);
    }
}
