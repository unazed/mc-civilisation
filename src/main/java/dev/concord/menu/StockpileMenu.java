package dev.concord.menu;

import dev.concord.ConcordRegistry;
import dev.concord.block.StockpileBlock;
import dev.concord.network.StockpileActionPayload;
import dev.concord.settlement.Stockpile;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Optional;

/**
 * The stockpile screen's menu. Its only real slots are the player's inventory; the stockpile
 * grid is virtual, filled by StockpileViewPayload and changed through StockpileActionPayload.
 */
public class StockpileMenu extends AbstractContainerMenu {
    public static final int INV_X = 8;
    public static final int INV_Y = 150;
    /** How often (ticks) an open stockpile is re-scanned, to catch hoppers and other players. */
    private static final int REFRESH_TICKS = 20;

    private final BlockPos controller;
    private final Player player;
    private int ticks;

    public StockpileMenu(int id, Inventory inventory, RegistryFriendlyByteBuf extra) {
        this(id, inventory, extra.readBlockPos());
    }

    public StockpileMenu(int id, Inventory inventory, BlockPos controller) {
        super(ConcordRegistry.STOCKPILE_MENU.get(), id);
        this.controller = controller;
        this.player = inventory.player;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, INV_X + col * 18, INV_Y + 58));
        }
    }

    public BlockPos controller() {
        return controller;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(controller).getBlock() instanceof StockpileBlock
                && player.distanceToSqr(controller.getX() + 0.5, controller.getY() + 0.5, controller.getZ() + 0.5) <= 64;
    }

    private Optional<Stockpile> stockpile() {
        return player.level() instanceof ServerLevel sl ? Stockpile.open(sl, controller) : Optional.empty();
    }

    /** Shift-clicking an inventory slot stores that stack. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        stockpile().ifPresent(sp -> {
            slot.set(sp.insert(slot.getItem()));
            sendView(sp);
        });
        return ItemStack.EMPTY;
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (player instanceof ServerPlayer && ++ticks >= REFRESH_TICKS) {
            ticks = 0;
            stockpile().ifPresent(this::sendView);
        }
    }

    public void sendView(Stockpile sp) {
        if (player instanceof ServerPlayer sp2) {
            PacketDistributor.sendToPlayer(sp2, sp.view().at(dev.concord.settlement.Naming.place(sp2.serverLevel(), controller())));
        }
    }

    /** Runs a grid click on the server. */
    public void handle(StockpileActionPayload.Action action, ItemStack item) {
        Optional<Stockpile> opt = stockpile();
        if (opt.isEmpty()) {
            return;
        }
        Stockpile sp = opt.get();
        ItemStack carried = getCarried();
        switch (action) {
            case TAKE_STACK, TAKE_HALF -> {
                if (!carried.isEmpty() || item.isEmpty()) break;
                int want = item.getMaxStackSize();
                if (action == StockpileActionPayload.Action.TAKE_HALF) want = Math.max(1, want / 2);
                setCarried(sp.extract(item, want));
            }
            case TAKE_TO_INVENTORY -> {
                if (item.isEmpty()) break;
                ItemStack got = sp.extract(item, item.getMaxStackSize());
                if (!got.isEmpty() && !player.getInventory().add(got)) {
                    // No room: put the rest back.
                    ItemStack back = sp.insert(got);
                    if (!back.isEmpty()) player.drop(back, false);
                }
            }
            case UNASSIGN -> sp.unassign(item);
            case INSERT_ALL -> setCarried(sp.insert(carried));
            case INSERT_ONE -> {
                if (carried.isEmpty()) break;
                ItemStack left = sp.insert(carried.copyWithCount(1));
                if (left.isEmpty()) carried.shrink(1);
                setCarried(carried);
            }
            case ASSIGN_INSERT -> {
                if (carried.isEmpty()) break;
                sp.assignFree(carried);
                setCarried(sp.insert(carried));
            }
            case ASSIGN_GHOST -> {
                if (!item.isEmpty()) sp.assignFree(item);
            }
        }
        broadcastChanges();
        sendView(sp);
    }
}
