package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.block.ControllerBlock;
import dev.concord.block.TownHallBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.MarksPayload;
import dev.concord.room.Box;
import dev.concord.room.MarkRules;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Server-side marking. A working controller's structural room (enclosed, found by flood fill)
 * bounds its working space: the room cells covered by its saved boxes. By default that's the
 * whole room. The tool carries a draft of boxes; adding and removing only edits the draft,
 * which can be invalid in between. Saving checks it against the room and stores it.
 * <p>
 * Farms are open-air: instead of a room they have a range boundary, their "room" is every
 * plot (tilled farmland) within it, they start with no working boundary, and saving also needs
 * every marked plot to be walkable-to from the top of the controller.
 */
public final class Marking {
    /** How far around a controller other controllers' boxes are checked for overlap. */
    private static final int OVERLAP_SEARCH = 160;

    /**
     * A new structure's working boundary: its whole room, minus any part already used by another
     * structure's working boundary and any accessory of another kind. Can be empty if the room is
     * fully taken.
     */
    public static List<Box> defaultWorking(ServerLevel level, BlockPos controller, Set<Long> room) {
        ConcordData data = ConcordData.get(level.getServer());
        List<Box> others = data.otherMarksNear(SettlementService.dimensionId(level), controller, OVERLAP_SEARCH);
        Set<Long> free = new java.util.HashSet<>(RoomBoxes.unclaimed(room, others));
        free.removeIf(p -> foreign(level, controller, p));
        return RoomBoxes.decompose(free);
    }

    /** Whether a cell holds an accessory that can't stand in this controller's working space. */
    private static boolean foreign(ServerLevel level, BlockPos controller, long p) {
        BlockPos pos = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
        return !Accessories.belongs(level.getBlockState(pos).getBlock(), level.getBlockState(controller).getBlock());
    }

    private Marking() {
    }

    /** The settlement a controller belongs to, if the player is allowed to edit it. */
    private static Optional<Settlement> editable(ServerPlayer player, ServerLevel level, BlockPos controller) {
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(controller));
        if (s.isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.mark.not_in_settlement"), true);
            return Optional.empty();
        }
        if (!SettlementService.canBuild(player, data, s.get())) {
            player.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return Optional.empty();
        }
        return s;
    }

    /**
     * The space (room plus furniture) of a working (well-formed) controller, or empty after telling the player why it isn't one.
     * Working means its room is enclosed; a Town Hall must also have founded its settlement.
     */
    private static Optional<Set<Long>> room(ServerPlayer player, ServerLevel level, BlockPos controller) {
        if (!(level.getBlockState(controller).getBlock() instanceof ControllerBlock)) {
            player.displayClientMessage(Component.translatable("concord.mark.controller_gone"), true);
            return Optional.empty();
        }
        if (Farms.isFarm(level, controller)) {
            return Optional.of(Farms.space(level, controller));
        }
        if (Forests.isLodge(level, controller)) {
            return Optional.of(Forests.space(level, controller));
        }
        ConcordData data = ConcordData.get(level.getServer());
        if (level.getBlockState(controller).getBlock() instanceof TownHallBlock
                && data.settlementAtHall(SettlementService.dimensionId(level), controller).isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.mark.not_founded"), true);
            return Optional.empty();
        }
        RoomScanner.Result r = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!r.ok()) {
            player.displayClientMessage(Component.translatable("concord.mark.malformed",
                    Component.translatable("concord.integrity.reason." + r.outcome().name().toLowerCase())), true);
            return Optional.empty();
        }
        return Optional.of(RoomCheck.space(level, r));
    }

    private static List<Box> draft(ItemStack tool) {
        return tool.getOrDefault(ConcordRegistry.MARK_DRAFT.get(), List.of());
    }

    private static void unsaved(ServerPlayer player, List<Box> draft) {
        player.displayClientMessage(Component.translatable("concord.mark.draft", draft.size()), true);
    }

    /** Binding (or re-binding) loads the controller's saved boxes into the draft, dropping unsaved edits. */
    public static void bind(ServerPlayer player, ServerLevel level, BlockPos controller, ItemStack tool) {
        dev.concord.structure.StructureKind kind = dev.concord.structure.StructureKinds.at(level, controller);
        if (kind != null && KindRules.of(kind).marks() == KindRules.Marks.NONE) {
            // Nothing to mark: a mine is its shaft, a kiln or an oven its chamber, a clamp its stack, a still its pot and what's beside it.
            player.displayClientMessage(Component.translatable("concord.mark." + kind.id()), true);
            return;
        }
        if (editable(player, level, controller).isEmpty()) {
            return;
        }
        Optional<Set<Long>> room = room(player, level, controller);
        if (room.isEmpty()) {
            return;
        }
        String dim = SettlementService.dimensionId(level);
        List<Box> saved = ConcordData.get(level.getServer()).marks(dim, controller);
        // Nothing saved (e.g. founded before working spaces existed): start from the whole room.
        List<Box> start = !saved.isEmpty() ? saved
                : KindRules.at(level, controller).marks() == KindRules.Marks.GROUND ? List.of() // a farm's plots and a wood's ground are always chosen by hand
                : defaultWorking(level, controller, room.get());
        tool.set(ConcordRegistry.BOUND_CONTROLLER.get(), GlobalPos.of(level.dimension(), controller.immutable()));
        tool.set(ConcordRegistry.MARK_DRAFT.get(), List.copyOf(start));
        tool.remove(ConcordRegistry.MARK_CORNER.get());
        player.displayClientMessage(Component.translatable("concord.mark.bound", controller.toShortString(), start.size()), true);
        sync(player, level, controller, room.get());
    }

    /**
     * The bound tool on a container: for a kind that can have stores, it becomes the structure's out
     * store, or stops being one, at once (stores aren't part of the draft). False if that's not what
     * the click was (the kind has none, or it's no container): then it's a box's corner as ever. A
     * workshop has every one in its room to begin with (WorkshopStores), and the click leaves one out.
     */
    public static boolean store(ServerPlayer player, ServerLevel level, BlockPos controller, BlockPos clicked) {
        if (!KindRules.at(level, controller).stores() || !Stores.container(level, clicked)) return false;
        if (editable(player, level, controller).isEmpty()) return true;
        Component what = level.getBlockState(clicked).getBlock().getName(), whose = level.getBlockState(controller).getBlock().getName();
        if (!Stores.within(level, controller, clicked)) {
            player.displayClientMessage(Component.translatable("concord.mark.store.outside", what, whose), true);
            return true;
        }
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        boolean was = data.stores(dim, controller).containsKey(clicked.asLong());
        if (Workshops.isWorkshop(level, controller)) {
            if (Workshops.machines(level, controller).contains(clicked)) return false; // an oven holds items too: it's one of its machines
            if (Barrels.stockpileOf(level, clicked) != null) {
                player.displayClientMessage(Component.translatable("concord.mark.store.stockpile", what), true);
                return true;
            }
            // Every storage block in a workshop is one of its stores: the tool leaves one out, or takes it back.
            boolean is = WorkshopStores.toggle(level, data, controller, clicked);
            player.displayClientMessage(Component.translatable(is ? "concord.mark.store.both" : "concord.mark.store.left_out", what, whose), true);
            return true;
        }
        data.setStore(dim, controller, clicked, was ? null : Stores.OUT);
        player.displayClientMessage(Component.translatable(was ? "concord.mark.store.none" : "concord.mark.store.out", what, whose), true);
        return true;
    }

    public static void addBox(ServerPlayer player, ItemStack tool, Box box) {
        if (MarkRules.checkBox(box, ConcordConfig.MAX_MARK_SIDE.get()) != MarkRules.Verdict.OK) {
            player.displayClientMessage(Component.translatable("concord.mark.box_too_long", ConcordConfig.MAX_MARK_SIDE.get()), true);
            return;
        }
        List<Box> draft = new ArrayList<>(draft(tool));
        draft.add(box);
        tool.set(ConcordRegistry.MARK_DRAFT.get(), List.copyOf(draft));
        unsaved(player, draft);
    }

    /** Removes the draft box the player is looking at. Doesn't check anything: that happens on save. */
    public static void removePointed(ServerPlayer player, ItemStack tool) {
        List<Box> draft = new ArrayList<>(draft(tool));
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        int i = Box.pointed(draft, eye.x, eye.y, eye.z, look.x, look.y, look.z, MarkRules.POINT_RANGE);
        if (i < 0) {
            player.displayClientMessage(Component.translatable("concord.mark.nothing_pointed"), true);
            return;
        }
        draft.remove(i);
        tool.set(ConcordRegistry.MARK_DRAFT.get(), List.copyOf(draft));
        unsaved(player, draft);
    }

    /** Shift + left-click: check the held tool's whole draft and store it if it's valid. */
    public static void save(ServerPlayer player) {
        ItemStack tool = player.getMainHandItem();
        if (!tool.is(ConcordRegistry.MARKING_TOOL.get())) {
            tool = player.getOffhandItem();
            if (!tool.is(ConcordRegistry.MARKING_TOOL.get())) {
                return;
            }
        }
        GlobalPos bound = tool.get(ConcordRegistry.BOUND_CONTROLLER.get());
        if (bound == null) {
            player.displayClientMessage(Component.translatable("concord.mark.unbound"), true);
            return;
        }
        if (!(player.level() instanceof ServerLevel level) || !bound.dimension().equals(level.dimension())) {
            player.displayClientMessage(Component.translatable("concord.mark.other_dimension"), true);
            return;
        }
        BlockPos controller = bound.pos();
        if (editable(player, level, controller).isEmpty()) {
            return;
        }
        Optional<Set<Long>> room = room(player, level, controller);
        if (room.isEmpty()) {
            return;
        }

        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        List<Box> draft = draft(tool);
        MarkRules.Result result = MarkRules.check(room.get(), draft,
                data.otherMarksNear(dim, controller, OVERLAP_SEARCH),
                ConcordConfig.MAX_MARK_SIDE.get(), ConcordConfig.MAX_MARKED_VOLUME.get());
        if (!result.ok()) {
            player.displayClientMessage(Component.translatable("concord.mark.rejected." + result.verdict().name().toLowerCase(),
                    ConcordConfig.MAX_MARK_SIDE.get(), ConcordConfig.MAX_MARKED_VOLUME.get(), result.box() + 1), true);
            return;
        }
        for (int i = 0; i < draft.size(); i++) {
            for (long p : RoomBoxes.clip(room.get(), List.of(draft.get(i)))) {
                if (!foreign(level, controller, p)) continue;
                BlockPos at = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
                player.displayClientMessage(Component.translatable("concord.mark.rejected.foreign", i + 1,
                        level.getBlockState(at).getBlock().getName(), level.getBlockState(controller).getBlock().getName()), true);
                return;
            }
        }
        boolean farm = Farms.isFarm(level, controller);
        List<Box> merged;
        if (Forests.isLodge(level, controller)) {
            // Saved as a farm's are; stands a tree has grown round can't always be got to, so
            // they're shown rather than refused.
            merged = farmBoxes(room.get(), draft, Farms.range(controller), Farms.claim(level, controller));
            data.setMarks(dim, controller, merged);
            Forests.forget(level, controller);
            java.util.Set<Long> unreachable = Forests.unreachable(level, data, controller);
            if (!unreachable.isEmpty()) {
                List<BlockPos> show = new ArrayList<>();
                for (long p : unreachable) show.add(Farms.unpack(p));
                PacketDistributor.sendToPlayer(player, new dev.concord.network.HighlightPayload(show, true));
                player.displayClientMessage(Component.translatable("concord.mark.lodge_unreachable", unreachable.size()), true);
            }
        } else if (farm) {
            // Every plot must be walkable-to from the top of the controller.
            java.util.Set<Long> unreachable = Farms.findUnreachable(level, controller, RoomBoxes.clip(room.get(), draft));
            if (!unreachable.isEmpty()) {
                List<BlockPos> show = new ArrayList<>();
                for (long p : unreachable) show.add(Farms.unpack(p));
                PacketDistributor.sendToPlayer(player, new dev.concord.network.HighlightPayload(show, true));
                player.displayClientMessage(Component.translatable("concord.mark.rejected.unreachable", unreachable.size()), true);
                return;
            }
            // Boxes keep their footprint (farmland tilled in it later counts) but are trimmed to
            // their plots' heights and the range, so they don't cover other structures' rooms.
            merged = farmBoxes(room.get(), draft, Farms.range(controller), Farms.claim(level, controller));
            Farms.forget(level, controller);
        } else {
            // Re-split the covered room cells into as few boxes as fit: adjacent boxes join, and
            // the parts poking into walls are trimmed off.
            merged = RoomBoxes.decompose(RoomBoxes.clip(room.get(), draft));
        }
        data.setMarks(dim, controller, merged);
        DebugLog.log(level.getServer(), "controller", "Working boundary of " + level.getBlockState(controller).getBlock().getName().getString()
                + " at " + controller.toShortString() + " saved: " + draft.size() + " box(es) merged to " + merged.size() + ", "
                + RoomBoxes.clip(room.get(), merged).size() + " of " + room.get().size() + " room cells");
        tool.set(ConcordRegistry.MARK_DRAFT.get(), List.copyOf(merged));
        if (farm) {
            player.displayClientMessage(Component.translatable("concord.mark.saved_farm",
                    RoomBoxes.clip(room.get(), merged).size(), room.get().size()), true);
        } else {
            report(player, room.get(), merged);
        }
        sync(player, level, controller, room.get());
    }

    private static List<Box> farmBoxes(Set<Long> plots, List<Box> draft, Box range, java.util.function.LongPredicate claimed) {
        List<Box> out = new ArrayList<>();
        for (Box b : onClaim(draft, claimed)) {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (long p : RoomBoxes.clip(plots, List.of(b))) {
                lo = Math.min(lo, RoomScanner.unpackY(p));
                hi = Math.max(hi, RoomScanner.unpackY(p));
            }
            if (lo > hi) continue;
            Box t = new Box(Math.max(b.minX(), range.minX()), lo, Math.max(b.minZ(), range.minZ()),
                    Math.min(b.maxX(), range.maxX()), hi, Math.min(b.maxZ(), range.maxZ()));
            if (t.minX() <= t.maxX() && t.minZ() <= t.maxZ()) out.add(t);
        }
        return out;
    }

    /** Boxes cut to the claim: each split along chunk lines, keeping runs of claimed chunks along x. */
    private static List<Box> onClaim(List<Box> boxes, java.util.function.LongPredicate claimed) {
        List<Box> out = new ArrayList<>();
        for (Box b : boxes) {
            boolean all = true;
            for (int cx = b.minX() >> 4; all && cx <= b.maxX() >> 4; cx++)
                for (int cz = b.minZ() >> 4; all && cz <= b.maxZ() >> 4; cz++) all = claimed.test(ChunkPos.asLong(cx, cz));
            if (all) {
                out.add(b);
                continue;
            }
            for (int cz = b.minZ() >> 4; cz <= b.maxZ() >> 4; cz++) {
                int z0 = Math.max(b.minZ(), cz << 4), z1 = Math.min(b.maxZ(), (cz << 4) + 15);
                int run = Integer.MIN_VALUE;
                for (int cx = b.minX() >> 4; cx <= (b.maxX() >> 4) + 1; cx++) {
                    boolean in = cx <= b.maxX() >> 4 && claimed.test(ChunkPos.asLong(cx, cz));
                    if (in && run == Integer.MIN_VALUE) run = Math.max(b.minX(), cx << 4);
                    if (!in && run != Integer.MIN_VALUE) {
                        out.add(new Box(run, b.minY(), z0, Math.min(b.maxX(), (cx << 4) - 1), b.maxY(), z1));
                        run = Integer.MIN_VALUE;
                    }
                }
            }
        }
        return out;
    }

    private static void report(ServerPlayer player, Set<Long> room, List<Box> boxes) {
        player.displayClientMessage(Component.translatable("concord.mark.saved", boxes.size(),
                RoomBoxes.clip(room, boxes).size(), room.size()), true);
    }

    private static void sync(ServerPlayer player, ServerLevel level, BlockPos controller, Set<Long> room) {
        String dim = SettlementService.dimensionId(level);
        List<Box> range = KindRules.at(level, controller).marks() == KindRules.Marks.GROUND ? List.of(Farms.range(controller)) : List.of();
        PacketDistributor.sendToPlayer(player, new MarksPayload(dim, controller,
                ConcordData.get(level.getServer()).marks(dim, controller), new ArrayList<>(room), range));
    }
}
