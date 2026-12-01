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
 * The periodic pass for loaded settlements (bodies, homes, jobs, productivity every 100 ticks)
 * and food values. Eating itself is in Economy: villagers sit down to meals by their timetables.
 * A settlement whose Town Hall isn't loaded stands still.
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
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        boolean embodyTick = level.getGameTime() % 100 == 0;
        for (Settlement s : List.copyOf(data.allSettlements())) {
            if (!s.dimension().equals(dim) || !level.isLoaded(s.townHall())) continue; // its time stands still
            if (embodyTick) {
                Births.tick(level, data, s);
                Sleep.tick(level, data, s);
                Villagers.embodyMissing(level, data, s);
                Homes.takeTouched(s.id());
                Homes.Result homes = Homes.refresh(level, data, s);
                checkReach(level, data, s, homes);
                Stranded.tick(level, data, s);
                Jobs.tick(level, data, s);
                Walking.tick(level, data, s);
                Productivity.update(level, data, s, homes);
            }
            if (!embodyTick && Homes.takeTouched(s.id())) Homes.refresh(level, data, s); // a bed was placed or broken
            Economy.tick(level, data, s, embodyTick);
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

    /** Food in a settlement's stockpiles (plus leftovers), in servings at their portions. */
    public static double foodServings(ServerLevel level, ConcordData data, Settlement s) {
        return Economy.servingsInStore(level, data, s);
    }
}
