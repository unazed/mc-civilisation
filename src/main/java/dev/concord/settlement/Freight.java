package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.structure.StructureKind;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a kind of structure takes in and gives out: the questions hauling asks of a structure,
 * answered by its kind. Logistics asked them as a chain a question ("a workshop? a clamp? a kiln?
 * ..."), five chains with eight kinds in each, and a new kind had to be written into every one.
 * Now a kind has one of these (its system's own: {@code Kilns.FREIGHT}), listed once in
 * {@link #of}, and Logistics asks whichever stands there. Everything has an answer for a kind
 * that carries nothing.
 */
public interface Freight {
    /** A kind that takes and gives nothing. */
    Freight NONE = new Freight() {
    };

    /** The imports a draw link can be given or not (item ids, or a name standing for several: Logistics.FUEL, FOOD). */
    default List<String> imports(ServerLevel level, ConcordData data, BlockPos at) {
        return List.of();
    }

    /** The import an item is drawn as, or null: not one of its imports. */
    default String importOf(ServerLevel level, ConcordData data, BlockPos at, String item) {
        return imports(level, data, at).contains(item) ? item : null;
    }

    /** The goods it gives (item ids), and anything it has rules for. */
    default List<String> goods(ServerLevel level, ConcordData data, BlockPos at) {
        return List.of();
    }

    /** How much of each import it's short of now (an import not named: none). */
    default Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
        return Map.of();
    }

    /** What an import's amount is counted in. */
    default String unit(String good) {
        return "items";
    }

    // ---- goods put into the structure itself (a workshop's machines) ----

    /** Whether goods can be put into it; one that holds isn't a place of its own to send to. */
    default boolean holds() {
        return false;
    }

    default long roomFor(ServerLevel level, BlockPos at, String item) {
        return 0;
    }

    /** Puts goods in; what didn't fit. */
    default ItemStack putIn(ServerLevel level, BlockPos at, ItemStack stack) {
        return stack;
    }

    /** Where they're handed in, or null: nowhere reached. */
    default Access.Destination dropAt(ServerLevel level, BlockPos at) {
        return null;
    }

    // ---- what it plants, kept for itself where structures supply themselves (a farm's seed, a lodge's sapling) ----

    default boolean sows() {
        return false;
    }

    default boolean plants(String good) {
        return false;
    }

    /** What of a load it could plant (id to count). */
    default Map<String, Long> planted(List<ItemStack> load) {
        return Map.of();
    }

    /** How much of each it wants for planting, of those it has. */
    default Map<String, Long> seeds(ServerLevel level, ConcordData data, BlockPos at, Set<String> have) {
        return Map.of();
    }

    // ---- the one list ----

    /** The Town Hall: food for its meals. Its wages, samples and building materials aren't imports (any link gives them). */
    Freight HALL = new Freight() {
        @Override
        public List<String> imports(ServerLevel level, ConcordData data, BlockPos at) {
            return List.of(Logistics.FOOD);
        }

        @Override
        public String importOf(ServerLevel level, ConcordData data, BlockPos at, String item) {
            return Meals.points(level, new ItemStack(Planting.item(item))) > 0 ? Logistics.FOOD : null;
        }

        @Override
        public Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
            return Map.of(Logistics.FOOD, Economy.mealsPerDay(level, data, s));
        }

        @Override
        public String unit(String good) {
            return "servings";
        }
    };

    static Freight of(StructureKind kind) {
        if (kind == StructureKinds.FARM) return Farms.FREIGHT;
        if (kind == StructureKinds.MINE) return Mines.FREIGHT;
        if (kind == StructureKinds.WORKSHOP) return Workshops.FREIGHT;
        if (kind == StructureKinds.LODGE) return Forests.FREIGHT;
        if (kind == StructureKinds.CLAMP) return Clamps.FREIGHT;
        if (kind == StructureKinds.KILN) return Kilns.FREIGHT;
        if (kind == StructureKinds.BEEHIVE) return Beehives.FREIGHT;
        if (kind == StructureKinds.STILL) return TarStills.FREIGHT;
        if (kind == StructureKinds.HALL) return HALL;
        return NONE;
    }

    /** That of the structure whose controller stands at a place (none, or not loaded: NONE). */
    static Freight at(ServerLevel level, BlockPos pos) {
        return of(StructureKinds.at(level, pos));
    }
}
