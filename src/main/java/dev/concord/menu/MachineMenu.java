package dev.concord.menu;

import dev.concord.ConcordRegistry;
import dev.concord.block.MachineBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * A Quern's or an Oven's menu, laid out like a furnace's. On its own the machine is its user's:
 * the slots take and give, with the inventory below. As a workshop's machine it can be locked (MachineBlockEntity.LOCKED_IN_WORKSHOP): the
 * same slots to look at, nothing to move, and no inventory.
 */
public class MachineMenu extends AbstractContainerMenu {
    /** A quern, an oven or a stamp battery (one in, one out), or a firebox (fuel in, ash out, beside its readings). */
    public enum Kind { QUERN, TROUGH, OVEN, STAMPS, FIREBOX, WASHING, FORGE, ANVIL, COINING, TAILOR }

    /**
     * Where a machine's middle row sits (an oven's flour and fuel either side of it), and the
     * lowest edge of its slots: laid out so the gap under the title and the gap under the slots match.
     */
    public static int middle(Kind kind) {
        // An anvil's two things in sit one over the other, its arrow and its piece between them.
        return kind == Kind.FIREBOX ? 40 : kind == Kind.ANVIL ? 33 : 24;
    }

    public static int bottom(Kind kind) {
        if (kind == Kind.FIREBOX) return chartY() + CHART_H;
        if (kind == Kind.ANVIL) return middle(kind) + 31;
        return kind == Kind.OVEN || kind == Kind.FORGE ? middle(kind) + 38 : middle(kind) + 22;
    }

    /** A firebox's chart, under its ash: its top and height. */
    public static final int CHART_H = 140;

    public static int chartY() {
        return middle(Kind.FIREBOX) + 50;
    }

    /** A firebox's screen is wider, for its chart; the inventory sits in the middle of it. */
    public static int width(Kind kind) {
        return kind == Kind.FIREBOX ? 236 : 176;
    }

    private static int invX(Kind kind) {
        return (width(kind) - 176) / 2 + 8;
    }

    /** The inventory's first row: its label the same gap below the machine. */
    public static int invY(Kind kind) {
        return bottom(kind) + 16;
    }

    private final Kind kind;
    private final BlockPos pos;
    private final boolean locked;
    private final ContainerData data;
    private final MachineBlockEntity machine;
    private final int machineSlots;
    private final Player viewer;

    private class MachineSlot extends Slot {
        private final Predicate<ItemStack> takes;

        MachineSlot(Container container, int slot, int x, int y, Predicate<ItemStack> takes) {
            super(container, slot, x, y);
            this.takes = takes;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return !locked && takes.test(stack);
        }

        @Override
        public boolean mayPickup(Player player) {
            return !locked;
        }
    }

    private static MenuType<?> type(Kind kind) {
        return switch (kind) {
            case QUERN -> ConcordRegistry.QUERN_MENU.get();
            case TROUGH -> ConcordRegistry.TROUGH_MENU.get();
            case OVEN -> ConcordRegistry.OVEN_MENU.get();
            case STAMPS -> ConcordRegistry.STAMPS_MENU.get();
            case WASHING -> ConcordRegistry.WASHING_MENU.get();
            case FIREBOX -> ConcordRegistry.FIREBOX_MENU.get();
            case FORGE -> ConcordRegistry.FORGE_MENU.get();
            case ANVIL -> ConcordRegistry.ANVIL_MENU.get();
            case COINING -> ConcordRegistry.COINING_MENU.get();
            case TAILOR -> ConcordRegistry.TAILOR_MENU.get();
        };
    }

    /** The client's side: opened from what {@link #open} wrote. */
    public MachineMenu(Kind kind, int id, Inventory inventory, RegistryFriendlyByteBuf extra) {
        this(kind, id, inventory, extra.readBlockPos(), extra.readBoolean(), new SimpleContainer(kind == Kind.ANVIL ? 4 : kind == Kind.WASHING ? 3 : 2),
                new SimpleContainerData(kind == Kind.FIREBOX ? 12 : kind == Kind.WASHING ? 8 : kind == Kind.TROUGH ? 5 : kind == Kind.OVEN || kind == Kind.FORGE ? 3
                        : picks(kind) ? 2 : 1), null,
                listed(kind) ? extra.readCollection(java.util.ArrayList::new, b -> b.readUtf()) : List.of());
    }

    /** Whether a kind's screen, on its own, picks what it makes: an anvil's tools, a tailor's bench's clothes. */
    public static boolean picks(Kind kind) {
        return kind == Kind.ANVIL || kind == Kind.TAILOR;
    }

    /** Whether a kind's input slot takes what its recipes say (sent with the menu) rather than one fixed item. */
    private static boolean listed(Kind kind) {
        return kind == Kind.STAMPS || kind == Kind.WASHING || kind == Kind.FORGE || picks(kind) || kind == Kind.COINING;
    }

    /** What came with the menu: the items its input takes (an anvil's or a tailor's bench's as "slot>item"), and for those two the kinds it can make ("r>kind|item", in the order its buttons pick them). */
    private final List<String> takes;

    /** The kinds of thing an anvil or a tailor's bench can make, each as "kind|item" (the kind's name and something of it to show), in the order {@link #PICK} counts them. */
    public List<String> makes() {
        List<String> out = new java.util.ArrayList<>();
        for (String t : takes) if (t.startsWith("r>")) out.add(t.substring(2));
        return out;
    }

    private static String id(ItemStack st) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    /** takes: the item ids a stamp battery's or a washing table's input slot takes (its recipes are the server's, so they come with the menu). */
    private MachineMenu(Kind kind, int id, Inventory inventory, BlockPos pos, boolean locked, Container slots, ContainerData data,
                        MachineBlockEntity machine, List<String> takes) {
        super(type(kind), id);
        this.kind = kind;
        this.pos = pos;
        this.locked = locked;
        this.data = data;
        this.machine = machine;
        this.viewer = inventory.player;
        this.takes = takes;
        switch (kind) {
            case FORGE, COINING -> addSlot(new MachineSlot(slots, 0, 56, middle(kind), st -> takes.contains(id(st))));
            case TAILOR -> addSlot(new MachineSlot(slots, 0, 56, middle(kind), st -> takes.contains("0>" + id(st))));
            case ANVIL -> {
                addSlot(new MachineSlot(slots, 0, 56, middle(kind) - 9, st -> takes.contains("0>" + id(st))));
                addSlot(new MachineSlot(slots, 1, 56, middle(kind) + 9, st -> takes.contains("1>" + id(st))));
            }
            default -> {
            }
        }
        switch (kind) {
            case FORGE, ANVIL, COINING, TAILOR -> {
            }
            case QUERN -> addSlot(new MachineSlot(slots, 0, 56, middle(kind), st -> st.is(Items.WHEAT)));
            case STAMPS, WASHING -> addSlot(new MachineSlot(slots, 0, 56, middle(kind),
                    st -> takes.contains(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).toString())));
            case TROUGH -> addSlot(new MachineSlot(slots, 0, 56, middle(kind), st -> st.is(ConcordRegistry.FLOUR.get())));
            case OVEN -> addSlot(new MachineSlot(slots, 0, 56, middle(kind), st -> st.is(ConcordRegistry.DOUGH.get())));
            case FIREBOX -> addSlot(new MachineSlot(slots, 0, 17, middle(kind) - 22, st -> dev.concord.settlement.Fuels.burn(st.getItem()) > 0));
        }
        if (kind == Kind.FIREBOX) addSlot(new MachineSlot(slots, 1, 17, middle(kind) + 20, st -> false));
        else if (kind == Kind.WASHING) {
            // Its product and its by-product, side by side.
            addSlot(new MachineSlot(slots, 1, 112, middle(kind), st -> false));
            addSlot(new MachineSlot(slots, 2, 134, middle(kind), st -> false));
        }
        else if (kind == Kind.ANVIL) {
            // The piece, and beside it what's beaten out of a bloom (the owner's yes, 2026-12-22).
            addSlot(new MachineSlot(slots, 2, 116, middle(kind), st -> false));
            addSlot(new MachineSlot(slots, 3, 146, middle(kind), st -> false));
        }
        else addSlot(new MachineSlot(slots, 1, 116, middle(kind), st -> false));
        machineSlots = this.slots.size();
        if (!locked) {
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9 + 9, invX(kind) + col * 18, invY(kind) + row * 18));
            }
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, invX(kind) + col * 18, invY(kind) + 58));
        }
        addDataSlots(data);
    }

    /**
     * Opens a machine's screen for a player. One that's locked (a workshop's machine) opens so, for
     * anyone; on its own, inside a settlement, only for those who may build there.
     */
    public static void open(ServerPlayer player, MachineBlockEntity machine, Kind kind) {
        open(player, machine, kind, machine.getBlockPos());
    }

    /**
     * Opened at a place (the block used: the claim's asked there, and the player must stay near it)
     * on a machine whose slots may be another block's: a firebox in a grate opens its lead's.
     */
    public static void open(ServerPlayer player, MachineBlockEntity machine, Kind kind, BlockPos pos) {
        boolean locked = machine.attached();
        if (!locked) {
            ConcordData data = ConcordData.get(player.server);
            Optional<Settlement> owner = data.claimOwner(SettlementService.dimensionId(player.serverLevel()), ChunkPos.asLong(pos));
            if (owner.isPresent() && !SettlementService.canBuild(player, data, owner.get())) {
                player.displayClientMessage(Component.translatable("concord.claim.protected", owner.get().name()), true);
                return;
            }
        }
        List<String> takes = kind == Kind.STAMPS ? dev.concord.block.ShaftMachineBlockEntity.takes(dev.concord.block.StampBatteryBlock.MACHINE)
                : kind == Kind.WASHING ? dev.concord.block.WashingTableBlockEntity.takes()
                : kind == Kind.FORGE ? dev.concord.block.ForgeBlockEntity.takes()
                : kind == Kind.ANVIL ? dev.concord.block.SmithsAnvilBlockEntity.listed()
                : kind == Kind.COINING ? dev.concord.block.CoiningBenchBlockEntity.takes()
                : kind == Kind.TAILOR ? dev.concord.block.TailorsBenchBlockEntity.listed() : List.of();
        player.openMenu(new SimpleMenuProvider(
                        (id, inventory, p) -> new MachineMenu(kind, id, inventory, pos, locked, machine.slots(), machine.data(), machine, takes),
                        machine.getBlockState().getBlock().getName()),
                buf -> {
                    buf.writeBlockPos(pos);
                    buf.writeBoolean(locked);
                    if (listed(kind)) buf.writeCollection(takes, (o, item) -> o.writeUtf(item));
                });
    }

    public Kind kind() {
        return kind;
    }

    public BlockPos pos() {
        return pos;
    }

    /** A workshop's machine, locked: to look at only. */
    public boolean locked() {
        return locked;
    }

    /** The slot the machine's product comes out of (drawn large), or null where its outputs are plain slots (a washing table's two). */
    public Slot output() {
        return kind == Kind.WASHING ? null : slots.get(machineSlots - (kind == Kind.ANVIL ? 2 : 1));
    }

    public int machineSlots() {
        return machineSlots;
    }

    /** How far the thing being worked is along, 0 to 1. */
    public float progress() {
        return Math.clamp(data.get(0) / 1000f, 0f, 1f);
    }

    /** A firebox's flame, 0 to 1 (how hot it is); an oven's, 1 once it's hot enough to bake. */
    public float flame() {
        if (kind == Kind.FIREBOX) return Math.clamp(data.get(0) / 1000f, 0f, 1f);
        if (kind == Kind.OVEN || kind == Kind.FORGE) return data.get(1) >= data.get(2) ? 1f : Math.clamp(data.get(1) / (float) Math.max(1, data.get(2)), 0f, 1f);
        return 0f;
    }

    /** A reading from the machine's data (a trough or a washing table: 1 its water in mL, 2 a batch's, 3 the most it holds; an oven: 1 °C, 2 its least °C; a firebox: 1 °C, 2 g/h, 3 air in 0.1 g/s, 4 choke %, 5 the direction it heats, 6 lit, 7 what it heats in °C). */
    public int reading(int i) {
        return data.get(i);
    }

    /** A firebox's Rake button. */
    public static final int RAKE = 0;
    /** An anvil's or a tailor's bench's choice of what to make: this and the place of it in {@link #makes}. */
    public static final int PICK = 10;

    /** The screen's buttons: raking a firebox's grate into its ash slot (its own machine only: a workshop's is its workers' to rake). */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id == RAKE && kind == Kind.FIREBOX && !locked && machine instanceof dev.concord.block.FireboxBlockEntity f) {
            f.rake(Double.MAX_VALUE);
            return true;
        }
        if (id >= PICK && kind == Kind.ANVIL && !locked && machine instanceof dev.concord.block.SmithsAnvilBlockEntity anvil) {
            anvil.pick(id - PICK);
            return true;
        }
        if (id >= PICK && kind == Kind.TAILOR && !locked && machine instanceof dev.concord.block.TailorsBenchBlockEntity bench) {
            bench.pick(id - PICK);
            return true;
        }
        return super.clickMenuButton(player, id);
    }

    /** Each tick it's open on the server: the player's stood at the machine, which is what works a hand machine on its own. */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (machine != null && !locked && viewer != null) machine.tend(viewer.getName().getString());
    }

    @Override
    public boolean stillValid(Player player) {
        if (machine == null) return true;
        return !machine.isRemoved() && machine.attached() == locked
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
    }

    /** Shift-click: out of the machine into the inventory, or into the slot that takes it. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (locked || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (index < machineSlots) {
            if (!moveItemStackTo(stack, machineSlots, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            for (int i = 0; i < machineSlots && !stack.isEmpty(); i++) {
                if (slots.get(i).mayPlace(stack)) moveItemStackTo(stack, i, i + 1, false);
            }
        }
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return before;
    }
}
