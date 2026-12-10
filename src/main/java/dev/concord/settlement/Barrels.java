package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.List;
import java.util.Optional;

/**
 * Liquids by the barrel (the owner's design, 2026-12-10): a 150 L barrel, empty or full of one
 * liquid, each its own good ("concord:creosote_barrel"), so stockpiles, logistics and the market take
 * them as they take anything. A full barrel's value is its liquid's (by the kg) and the empty
 * barrel's. Barrels are filled and emptied at a barrel stand (block/BarrelStandBlockEntity).
 */
public final class Barrels {
    /** What a barrel holds (L). */
    public static final double LITRES = 150;
    public static final String EMPTY = "concord:barrel";
    /** The liquids that go in barrels (gases don't). */
    public static final List<String> LIQUIDS = List.of("water", "tar", "light_oil", "carbolic_oil", "creosote", "anthracene_oil");

    private Barrels() {
    }

    /** A full barrel's item id. */
    public static String id(String fluid) {
        return "concord:" + fluid + "_barrel";
    }

    /** What a full barrel holds, or null if it isn't one. */
    public static String fluidOf(String item) {
        if (!item.startsWith("concord:") || !item.endsWith("_barrel")) return null;
        String f = item.substring(8, item.length() - 7);
        return LIQUIDS.contains(f) ? f : null;
    }

    /**
     * What's in a barrel stack (kg): a part-filled one (off a stand broken mid-barrel) says so in its
     * data, else full. A part-filled barrel has data of its own, so it doesn't stack with full ones.
     */
    public static double kgIn(ItemStack stack, String fluid) {
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return data != null && data.contains("kg") ? data.copyTag().getDouble("kg") : kg(fluid);
    }

    /** A barrel of a liquid holding so much (kg): full, or part-filled with its amount in its data. */
    public static ItemStack stack(String fluid, double held) {
        ItemStack out = new ItemStack(item(id(fluid)));
        if (held < kg(fluid) - 0.01) {
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putDouble("kg", held);
            out.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(t));
        }
        return out;
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    /** A full barrel's liquid (kg). */
    public static double kg(String fluid) {
        var f = dev.concord.liquid.Fluids.get(fluid);
        return LITRES / 1000 * (f == null ? 1000 : f.density());
    }

    /** Where a barrel stand takes barrels from and puts them: a stockpile, or a plain container. */
    public interface Store {
        /** One of an item taken, or empty. */
        ItemStack take(String item);

        /** Puts a stack; returns what didn't fit. */
        ItemStack put(ItemStack stack);
    }

    /**
     * The controller of the stockpile a container lines, or null: every stockpile of its settlement
     * opened to find it (a room scan each), so a stand asks once in a while and remembers.
     */
    public static BlockPos stockpileOf(ServerLevel level, BlockPos container) {
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> owner = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(container));
        if (owner.isEmpty()) return null;
        for (BlockPos c : Stockpile.places(level, data, owner.get())) {
            if (Stockpile.open(level, c).filter(sp -> sp.contains(container)).isPresent()) return c.immutable();
        }
        return null;
    }

    /**
     * The store a container belongs to: the stockpile it lines (its controller, from stockpileOf; only
     * that one opened), else the container on its own; null if there's no container.
     */
    public static Store store(ServerLevel level, BlockPos container, BlockPos stockpile) {
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> owner = stockpile == null ? Optional.empty()
                : data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(container));
        if (owner.isPresent()) {
            Settlement s = owner.get();
            for (Stockpile sp : Stockpile.open(level, stockpile).stream().toList()) {
                if (!sp.contains(container)) continue;
                return new Store() {
                    @Override
                    public ItemStack take(String item) {
                        ItemStack got = sp.extract(new ItemStack(item(item)), 1);
                        if (!got.isEmpty()) Economy.drew(level.getServer(), s, got, got.getCount(), dev.concord.data.EconomyData.USE);
                        return got;
                    }

                    @Override
                    public ItemStack put(ItemStack stack) {
                        ItemStack left = sp.insert(stack);
                        Economy.stored(s, stack, stack.getCount() - left.getCount());
                        return left;
                    }
                };
            }
        }
        IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, container, null);
        if (h == null) return null;
        return new Store() {
            @Override
            public ItemStack take(String item) {
                Item want = item(item);
                for (int i = h.getSlots() - 1; i >= 0; i--) {
                    if (h.getStackInSlot(i).is(want)) {
                        ItemStack got = h.extractItem(i, 1, false);
                        if (!got.isEmpty()) return got;
                    }
                }
                return ItemStack.EMPTY;
            }

            @Override
            public ItemStack put(ItemStack stack) {
                return ItemHandlerHelper.insertItem(h, stack, false);
            }
        };
    }
}
