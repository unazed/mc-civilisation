package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.ConcordConfig;
import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.StockpileViewPayload;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Policies;
import dev.concord.sim.Portioning;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Settlements eat together, every meal interval: the meal's points are drawn from the
 * settlement's stockpiles in the chosen food order, then split by the portioning policy.
 * The cost depends on how many food types are stored, not on how many villagers there are.
 * A settlement whose Town Hall isn't loaded skips meals (its time stands still).
 */
public final class Meals {
    /** Whether an item smelts into another food, i.e. it's uncooked. Cleared when recipes reload. */
    private static final Map<Item, Boolean> UNCOOKED = new HashMap<>();

    private Meals() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel level) tick(level);
        });
        bus.addListener(net.neoforged.neoforge.event.AddReloadListenerEvent.class, e -> UNCOOKED.clear());
    }

    private static void tick(ServerLevel level) {
        if (level.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
            Research.tick(level.getServer(), level.getGameTime());
        }
        long meal = level.getGameTime() / ConcordConfig.MEAL_INTERVAL.get();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        boolean embodyTick = level.getGameTime() % 100 == 0;
        for (Settlement s : List.copyOf(data.allSettlements())) {
            if (embodyTick && s.dimension().equals(dim) && level.isLoaded(s.townHall())) {
                Villagers.embodyMissing(level, data, s);
                Homes.Result homes = Homes.refresh(level, data, s);
                checkReach(level, data, s, homes);
                Stranded.tick(level, data, s);
                Jobs.tick(level, data, s);
                Productivity.update(level, data, s, homes);
            }
            if (!s.dimension().equals(dim) || s.lastMeal() == meal) continue;
            if (s.lastMeal() < 0 || !level.isLoaded(s.townHall())) {
                data.setMealState(s, meal, s.foodBalance()); // first tick after founding, or frozen
                continue;
            }
            eat(level, data, s);
            data.setMealState(s, meal, s.foodBalance());
        }
    }

    /**
     * Re-checks (when stale) that each embodied villager can still walk to their bed from where
     * they are, and that the Town Hall can reach every usable bed (standing in for unloaded villagers).
     */
    private static void checkReach(ServerLevel level, ConcordData data, Settlement s, Homes.Result homes) {
        for (dev.concord.data.VillagerRecord v : data.villagersOf(s)) {
            Homes.Bed bed = Homes.homeOf(v.id());
            if (bed == null || v.entity() == null || Stranded.is(v.id())) continue;
            if (level.getEntity(v.entity()) instanceof net.minecraft.world.entity.PathfinderMob mob && !mob.isSleeping()) {
                Access.refresh(mob, bed.access());
            }
        }
        Homes.checkFromHall(level, data, s, homes.usable());
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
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

    private static boolean uncooked(ServerLevel level, ItemStack stack) {
        return UNCOOKED.computeIfAbsent(stack.getItem(), item -> level.getRecipeManager()
                .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(stack.copyWithCount(1)), level)
                .map(r -> r.value().getResultItem(level.registryAccess()).has(DataComponents.FOOD))
                .orElse(false));
    }

    /** Low saturation for its nutrition first, so plain food goes before rich food. */
    private static double quality(ItemStack stack) {
        FoodProperties f = stack.get(DataComponents.FOOD);
        return f == null || f.nutrition() == 0 ? 0 : f.saturation() / f.nutrition();
    }

    /** The settlement's working stockpiles (loaded, inside its claim). */
    public static List<Stockpile> stockpiles(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || !(level.getBlockState(c).getBlock() instanceof StockpileBlock)) continue;
            Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(c));
            if (owner.isEmpty() || !owner.get().id().equals(s.id())) continue;
            Stockpile.open(level, c).ifPresent(out::add);
        }
        return out;
    }

    /** Total food in a settlement's stockpiles, in points (plus the leftover balance). */
    public static double foodPoints(ServerLevel level, ConcordData data, Settlement s) {
        double total = s.foodBalance();
        for (Stockpile sp : stockpiles(level, data, s)) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                total += e.count() * points(level, e.item());
            }
        }
        return total;
    }

    // ---- eating ----

    private record Food(Stockpile from, ItemStack item, long count, double points) {
    }

    private static void eat(ServerLevel level, ConcordData data, Settlement s) {
        List<VillagerRecord> villagers = data.villagersOf(s);
        if (villagers.isEmpty()) return;
        double perMeal = ConcordConfig.MEAL_POINTS.get();
        double demand = villagers.size() * perMeal;

        List<Food> foods = new ArrayList<>();
        for (Stockpile sp : stockpiles(level, data, s)) {
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                double pts = points(level, e.item());
                if (e.count() > 0 && pts > 0) foods.add(new Food(sp, e.item(), e.count(), pts));
            }
        }
        boolean filling = Policies.get(s.policies(), Policies.FOOD_ORDER).equals("filling");
        foods.sort(filling
                ? Comparator.comparingDouble((Food f) -> -f.points())
                : Comparator.comparingDouble((Food f) -> quality(f.item())).thenComparingDouble(Food::points));

        double available = s.foodBalance();
        double carried = available;
        StringBuilder ate = new StringBuilder();
        for (Food f : foods) {
            if (available >= demand) break;
            int need = (int) Math.min(f.count(), Math.ceil((demand - available) / f.points()));
            ItemStack got = f.from().extract(f.item(), need);
            available += got.getCount() * f.points();
            if (!got.isEmpty()) {
                if (ate.length() > 0) ate.append(", ");
                ate.append(got.getCount()).append(" ").append(got.getHoverName().getString())
                        .append(" (").append(fmt(f.points())).append(" pts)");
            }
        }

        long now = level.getGameTime();
        long[] tenure = new long[villagers.size()];
        double[] fed = new double[villagers.size()];
        for (int i = 0; i < villagers.size(); i++) {
            tenure[i] = now - villagers.get(i).arrivedGameTime();
            fed[i] = Loyalty.foodFactor(villagers.get(i).meals());
        }
        double[] share = Portioning.split(Policies.get(s.policies(), Policies.PORTIONING), tenure, fed, available, perMeal);
        double eaten = 0, least = 1;
        for (int i = 0; i < villagers.size(); i++) {
            VillagerRecord v = villagers.get(i);
            data.setVillagerMeals(v, Loyalty.remember(v.meals(), share[i], ConcordConfig.MEAL_HISTORY.get()));
            eaten += share[i] * perMeal;
            least = Math.min(least, share[i]);
        }
        data.setMealState(s, s.lastMeal(), Math.max(0, available - eaten));
        if (DebugLog.ENABLED) {
            StringBuilder shares = new StringBuilder();
            for (int i = 0; i < villagers.size(); i++) {
                if (i > 0) shares.append(", ");
                shares.append(villagers.get(i).name()).append(" ").append(Math.round(share[i] * 100)).append("%");
            }
            DebugLog.log(level.getServer(), "meal", s.name() + ": needed " + fmt(demand) + " pts for " + villagers.size()
                    + ", had " + fmt(carried) + " carried + ate " + (ate.length() == 0 ? "nothing" : ate)
                    + "; " + Policies.get(s.policies(), Policies.PORTIONING) + " → " + shares
                    + "; " + fmt(Math.max(0, available - eaten)) + " pts carried over");
        }
        if (least < 1) {
            Villagers.tellOwner(level, data, s, Component.translatable("concord.meals.short", s.name(),
                    Math.round(Math.min(1, available / demand) * 100)).withStyle(ChatFormatting.GOLD));
        }
    }
}
