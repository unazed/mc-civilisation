package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Villagers;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Optional;
import java.util.UUID;

/**
 * The body of a settlement villager. The villager itself (name, food history, tenure) is a
 * VillagerRecord in the settlement's data; this entity just points at it. Idle, it wanders
 * around its Town Hall, or around its farm while working there.
 */
public class ConcordVillager extends PathfinderMob implements dev.concord.settlement.Planting.Hand, dev.concord.settlement.Carrier {
    /** How far from the Town Hall a villager wanders, in blocks. */
    public static final int HOME_RANGE = 24;

    private UUID recordId;
    /** Their Town Hall: where they idle when they aren't at work. */
    private net.minecraft.core.BlockPos hall;
    /** What a farmer is carrying to the stockpile. */
    private final java.util.List<net.minecraft.world.item.ItemStack> carried = new java.util.ArrayList<>();

    public ConcordVillager(EntityType<? extends ConcordVillager> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            // Vanilla allows 16 search nodes per block of follow range: too few for walks round a settlement's walls and doors.
            nav.setMaxVisitedNodesMultiplier(2.5f);
        }
    }

    /**
     * Their navigation: vanilla's, except that a wooden door opening or shutting doesn't make it plan
     * its path again. Vanilla plans again for any change of a block's collision near the path, and they
     * plan through wooden doors either way, so a door changes nothing; but with a settlement walking
     * through a few doors, each one opened re-planned everyone near it (77% of the slow ticks in the
     * works load test).
     */
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new Navigation(this, level);
    }

    /**
     * A villager's navigation: wooden doors opening and shutting don't re-plan it (they're walked
     * through either way), and it can be given a path planned by someone else (Access's stand-in)
     * with that path's end as what it re-plans to.
     */
    public static final class Navigation extends GroundPathNavigation {
        Navigation(ConcordVillager mob, Level level) {
            super(mob, level);
        }

        @Override
        protected net.minecraft.world.level.pathfinder.PathFinder createPathFinder(int maxVisitedNodes) {
            nodeEvaluator = new Headroom();
            nodeEvaluator.setCanPassDoors(true);
            return new net.minecraft.world.level.pathfinder.PathFinder(nodeEvaluator, maxVisitedNodes);
        }

        @Override
        public boolean shouldRecomputePath(net.minecraft.core.BlockPos pos) {
            if (net.minecraft.world.level.block.DoorBlock.isWoodenDoor(level, pos)) return false;
            if (level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) return false; // walked through either way, as a door
            return super.shouldRecomputePath(pos);
        }

        /** How far a wander's walk is planned (blocks): it goes ten at most (StrollGoal). */
        static final float STROLL_RANGE = 14;
        /** Set while a wander's walk is planned. */
        boolean strolling;

        @Override
        protected net.minecraft.world.level.pathfinder.Path createPath(java.util.Set<net.minecraft.core.BlockPos> targets, int regionOffset, boolean offsetUpward, int accuracy, float followRange) {
            long t = System.nanoTime();
            try {
                return super.createPath(targets, regionOffset, offsetUpward, accuracy, strolling ? Math.min(followRange, STROLL_RANGE) : followRange);
            } finally {
                dev.concord.settlement.Access.searched(level, System.nanoTime() - t);
            }
        }

        /** The end of a path planned elsewhere that it's following (null: one it planned itself). */
        private net.minecraft.core.BlockPos followed;

        /** Follows a path planned elsewhere from where the mob stands, re-planning (when blocks change) to its end. */
        public boolean follow(net.minecraft.world.level.pathfinder.Path path, double speed) {
            if (!moveTo(path, speed)) return false;
            followed = path.getTarget();
            return true;
        }

        @Override
        public boolean moveTo(net.minecraft.world.level.pathfinder.Path path, double speed) {
            followed = null;
            return super.moveTo(path, speed);
        }

        /**
         * Vanilla re-plans to the target of its own last search, which for a path planned elsewhere is
         * some other walk's: so that one is re-planned to its own end, and kept as it is if this mob's
         * shorter search can't get there.
         */
        @Override
        public void recomputePath() {
            if (!dev.concord.settlement.Access.spare(mob)) { // the tick's searches are spent: vanilla asks again next tick
                hasDelayedRecomputation = true;
                return;
            }
            if (followed == null) {
                super.recomputePath();
                return;
            }
            if (level.getGameTime() - timeLastRecompute <= 20L) {
                hasDelayedRecomputation = true;
                return;
            }
            timeLastRecompute = level.getGameTime();
            hasDelayedRecomputation = false;
            net.minecraft.world.level.pathfinder.Path again = createPath(followed, 0);
            if (again != null && again.canReach()) path = again;
        }
    }

    /**
     * Vanilla's walking rules, and one it lacks: a cell with something low to step up onto (a carpet,
     * a slab, a cutting board) is no way through when the ceiling leaves no room to stand on it.
     * Vanilla asks only whether the two cells are free, so a mob 1.95 tall planned a path over a
     * board on a counter under a ceiling two blocks up, and pushed at the board for good.
     */
    private static final class Headroom extends net.minecraft.world.level.pathfinder.WalkNodeEvaluator {
        /** The most that's stepped up onto: taller things (fences, doors) are vanilla's to judge. */
        private static final double STEP = 0.6;

        @Override
        public net.minecraft.world.level.pathfinder.PathType getPathType(net.minecraft.world.level.pathfinder.PathfindingContext context, int x, int y, int z) {
            net.minecraft.world.level.pathfinder.PathType type = super.getPathType(context, x, y, z);
            if (type == net.minecraft.world.level.pathfinder.PathType.BLOCKED || mob == null) return type;
            net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos(x, y, z);
            net.minecraft.world.level.block.state.BlockState state = context.getBlockState(pos);
            if (state.isAir()) return type;
            // A shut fence gate is a door to them (vanilla calls it a fence: no way through): they open it and shut it behind them (gates()).
            if (type == net.minecraft.world.level.pathfinder.PathType.FENCE && state.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) {
                return net.minecraft.world.level.pathfinder.PathType.DOOR_WOOD_CLOSED;
            }
            net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(context.level(), pos);
            if (shape.isEmpty()) return type;
            double top = shape.max(net.minecraft.core.Direction.Axis.Y);
            if (top > STEP) return type;
            double needed = top + mob.getBbHeight(); // above the cell's floor
            for (int up = 1; up < needed; up++) {
                pos.set(x, y + up, z);
                net.minecraft.world.level.block.state.BlockState over = context.getBlockState(pos);
                if (over.isAir()) continue;
                net.minecraft.world.phys.shapes.VoxelShape s = over.getCollisionShape(context.level(), pos);
                if (!s.isEmpty() && up + s.min(net.minecraft.core.Direction.Axis.Y) < needed) return net.minecraft.world.level.pathfinder.PathType.BLOCKED;
            }
            return type;
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, 0.5)
                .add(Attributes.FOLLOW_RANGE, 48); // how far paths are planned: across a settlement, not just a room
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new OpenDoorGoal(this, true));
        goalSelector.addGoal(1, new SleepAtHomeGoal(this));
        goalSelector.addGoal(1, new EatGoal(this));
        goalSelector.addGoal(2, new WorkGoal(this));
        goalSelector.addGoal(2, new StudyGoal(this));
        goalSelector.addGoal(3, new MoveTowardsRestrictionGoal(this, 0.6));
        goalSelector.addGoal(4, new StrollGoal(this, 0.5));
        goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(6, new RandomLookAroundGoal(this));
    }

    public void bind(VillagerRecord record, Settlement settlement) {
        this.recordId = record.id();
        setCustomName(Component.literal(record.name()));
        hall = settlement.townHall();
        restrictTo(hall, HOME_RANGE);
    }

    /**
     * Where idling pulls them: their farm while they're on duty there (so a farmer with nothing to
     * harvest waits in the fields rather than walking back to the hall), otherwise the Town Hall.
     */
    private void anchor(ServerLevel sl) {
        if (hall == null) return;
        net.minecraft.core.BlockPos centre = hall;
        int range = HOME_RANGE;
        if (recordId != null) {
            net.minecraft.core.BlockPos w = ConcordData.get(sl.getServer()).villager(recordId)
                    .map(v -> dev.concord.settlement.Shifts.workingAt(sl, v)).orElse(null);
            if (w != null && (dev.concord.settlement.Farms.isFarm(sl, w) || dev.concord.settlement.Forests.isLodge(sl, w))) {
                centre = w;
                range = dev.concord.ConcordConfig.FARM_RANGE.get();
            }
        }
        if (!centre.equals(getRestrictCenter()) || range != (int) getRestrictRadius()) restrictTo(centre, range);
    }

    public Optional<UUID> recordId() {
        return Optional.ofNullable(recordId);
    }

    /** The fence gate they opened to walk through, shut again behind them (null: none). */
    private net.minecraft.core.BlockPos gate;

    private double gateDistSqr(net.minecraft.core.BlockPos at) {
        double dx = getX() - (at.getX() + 0.5), dz = getZ() - (at.getZ() + 0.5);
        return dx * dx + dz * dz;
    }

    private void swing(net.minecraft.core.BlockPos at, boolean open) {
        net.minecraft.world.level.block.state.BlockState st = level().getBlockState(at);
        if (!(st.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) || st.getValue(net.minecraft.world.level.block.FenceGateBlock.OPEN) == open) return;
        level().setBlock(at, st.setValue(net.minecraft.world.level.block.FenceGateBlock.OPEN, open), 10);
        level().playSound(null, at, open ? net.minecraft.sounds.SoundEvents.FENCE_GATE_OPEN : net.minecraft.sounds.SoundEvents.FENCE_GATE_CLOSE,
                net.minecraft.sounds.SoundSource.BLOCKS, 1f, 1f);
    }

    /**
     * Fence gates on their way: a shut one is opened as they come to it, and the one they opened is
     * shut once they're past it or have stopped, so a pen's animals don't follow them out. They
     * don't stop in a gate (one who has walks on to the ground beside it), and while they hold one
     * open they shoo animals back from it: none near it walks anywhere, and one at it is pushed off.
     * Vanilla's door goal only knows doors. A gate a player left open is left.
     */
    private void gates() {
        net.minecraft.world.level.pathfinder.Path path = getNavigation().getPath();
        boolean walking = path != null && !path.isDone();
        if (!walking && tickCount % 10 == 0 && level().getBlockState(blockPosition()).getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) {
            stepOff();
            path = getNavigation().getPath(); // the walk off it, if there was somewhere to go
            walking = path != null && !path.isDone();
        }
        if (gate != null && (gateDistSqr(gate) > 2.25 || !walking && !blockPosition().equals(gate))) {
            swing(gate, false);
            gate = null;
            sides.clear();
        }
        if (gate != null) shoo(gate);
        if (!walking) return;
        for (int i = Math.max(0, path.getNextNodeIndex() - 1); i < Math.min(path.getNodeCount(), path.getNextNodeIndex() + 2); i++) {
            net.minecraft.core.BlockPos at = path.getNodePos(i);
            net.minecraft.world.level.block.state.BlockState st = level().getBlockState(at);
            if (!(st.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) || st.getValue(net.minecraft.world.level.block.FenceGateBlock.OPEN)) continue;
            if (gateDistSqr(at) > 2.25) continue;
            if (gate != null && !gate.equals(at)) {
                swing(gate, false);
                sides.clear();
            }
            swing(at, true);
            gate = at.immutable();
            return;
        }
    }

    /** Stopped in a gate: on to the ground beside it, the side they're facing first. */
    private boolean stepOff() {
        net.minecraft.core.BlockPos here = blockPosition();
        net.minecraft.core.Direction facing = getDirection();
        for (net.minecraft.core.Direction d : new net.minecraft.core.Direction[]{facing, facing.getOpposite(), facing.getClockWise(), facing.getCounterClockWise()}) {
            net.minecraft.core.BlockPos to = here.relative(d);
            if (!dev.concord.settlement.Access.standable(level(), to)) continue;
            // Accuracy 0: vanilla's moveTo(x, y, z) plans to within a block, which a step to the next cell already is.
            net.minecraft.world.level.pathfinder.Path off = getNavigation().createPath(to, 0);
            if (off != null && off.canReach() && getNavigation().moveTo(off, 0.6)) return true;
        }
        return false;
    }

    /** How near an open gate an animal is kept still. */
    private static final double SHOO = 3.0;
    /** Which side of the gate they hold open each animal near it was on when first seen there (-1 or 1 along the way through it). */
    private final java.util.Map<java.util.UUID, Integer> sides = new java.util.HashMap<>();

    /**
     * While they hold a gate open no animal gets through it: those near it walk nowhere, and one
     * that comes into the gate or through it (pushed by the herd, mostly) is set back just clear
     * of it on the side it was on. Pushing them off wasn't enough: a pig in a crowded pen was shoved through.
     */
    private void shoo(net.minecraft.core.BlockPos at) {
        net.minecraft.world.level.block.state.BlockState st = level().getBlockState(at);
        if (!(st.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock)) return;
        boolean alongX = st.getValue(net.minecraft.world.level.block.FenceGateBlock.FACING).getAxis() == net.minecraft.core.Direction.Axis.X;
        double cx = at.getX() + 0.5, cz = at.getZ() + 0.5;
        for (net.minecraft.world.entity.animal.Animal a : level().getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,
                new net.minecraft.world.phys.AABB(at).inflate(SHOO, 1, SHOO))) {
            a.getNavigation().stop();
            double d = alongX ? a.getX() - cx : a.getZ() - cz; // how far through the gate's line
            int side = sides.computeIfAbsent(a.getUUID(), id -> d < 0 ? -1 : 1);
            double clear = 0.5 + a.getBbWidth() / 2; // its body just out of the gate's block
            if (d * side >= clear) continue;
            double to = side * (clear + 0.05);
            a.setDeltaMovement(0, a.getDeltaMovement().y, 0);
            a.setPos(alongX ? cx + to : cx, a.getY(), alongX ? cz : cz + to);
        }
    }

    /** A body whose villager no longer exists, or that's been replaced, goes away. */
    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        gates();
        // Asleep villagers (in a bed or lying rough) stay put, and wake once they've no reason to rest
        // even if the sleep goal somehow didn't end. (Not via isImmobile(): that skips the whole AI
        // step, so the goal could never wake them.)
        if (isSleeping() || hasPose(net.minecraft.world.entity.Pose.SLEEPING)) {
            getNavigation().stop();
            if (tickCount % 20 == 0 && level() instanceof ServerLevel sl && !restingNow(sl)) {
                if (isSleeping()) stopSleeping();
                setPose(net.minecraft.world.entity.Pose.STANDING);
            }
        }
        if (tickCount % 40 == 0 && level() instanceof ServerLevel sl) anchor(sl);
        if (tickCount % 20 == 0 && recordId != null && level() instanceof ServerLevel sl && !isSleeping()) {
            // Tending: at their farm on shift, their patch grows faster.
            ConcordData.get(sl.getServer()).villager(recordId).ifPresent(v -> {
                net.minecraft.core.BlockPos w = dev.concord.settlement.Shifts.workingAt(sl, v);
                int range = dev.concord.ConcordConfig.FARM_RANGE.get();
                if (w != null && !dev.concord.settlement.Stranded.is(v.id()) && blockPosition().distSqr(w) <= (double) range * range) {
                    if (dev.concord.settlement.Farms.isFarm(sl, w)) dev.concord.settlement.Labour.tend(sl, v);
                    else if (dev.concord.settlement.Forests.isLodge(sl, w)) dev.concord.settlement.Forests.tend(sl, v);
                }
            });
        }
        if (tickCount % 100 == 0 && recordId != null && level() instanceof ServerLevel sl) {
            // Gone if the villager no longer exists, or now has a different body (it moved settlement while this one was unloaded).
            Optional<VillagerRecord> v = ConcordData.get(sl.getServer()).villager(recordId);
            if (v.isEmpty() || !getUUID().equals(v.get().entity())) {
                discard();
            } else if (getCustomName() == null || !getCustomName().getString().equals(v.get().name())) {
                setCustomName(Component.literal(v.get().name())); // renamed, or given a surname
            }
        }
    }


    /** Whether they've a reason to be resting now (Sleep). */
    private boolean restingNow(ServerLevel sl) {
        if (recordId == null) return sl.isNight();
        ConcordData data = ConcordData.get(sl.getServer());
        return data.villager(recordId).map(v -> dev.concord.settlement.Sleep.wantsRest(sl, data, v)).orElse(false);
    }

    /** A body that's taken away for good gets out of bed first, or the bed stays marked occupied. */
    @Override
    public void remove(RemovalReason reason) {
        if (gate != null && !level().isClientSide) swing(gate, false); // not left open behind a body that's gone
        gate = null;
        if (reason.shouldDestroy() && isSleeping() && !level().isClientSide) stopSleeping();
        super.remove(reason);
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    /** Players and villagers pass through villagers, so two of them in a doorway don't shove each other off their paths. */
    private static boolean passes(net.minecraft.world.entity.Entity other) {
        return other instanceof Player || other instanceof ConcordVillager;
    }

    /** Being pushed: anything else still pushes (and is pushed by) a villager. */
    @Override
    public void push(net.minecraft.world.entity.Entity other) {
        if (!passes(other)) super.push(other);
    }

    /** Pushing: the villager's own push on what it overlaps. */
    @Override
    protected void doPush(net.minecraft.world.entity.Entity other) {
        if (!passes(other)) super.doPush(other);
    }

    /**
     * Never hurt by a crowd (vanilla's entity cramming: over 24 in one place). Villagers pass through
     * each other, so a full Town Hall can stack them on one stand spot: with the body cap over 24
     * they died of it (the rough ground load test lost half of 64 that way).
     *
     * <p>Never hurt by a player either (the owner's rule: a villager can't be killed by hand; a blow,
     * an arrow, a potion thrown, in any game mode), nor by the crops they work among (a berry bush,
     * a cactus: a farmer was pricked to death picking). Taking one away is the debug tool's.
     */
    @Override
    public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)
                || source.is(net.minecraft.world.damagesource.DamageTypes.SWEET_BERRY_BUSH)
                || source.is(net.minecraft.world.damagesource.DamageTypes.CACTUS)
                || source.getEntity() instanceof Player
                || super.isInvulnerableTo(source);
    }

    /** Right-click for a quick status line. */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp && level() instanceof ServerLevel sl && recordId != null) {
            ConcordData data = ConcordData.get(sl.getServer());
            data.villager(recordId).ifPresent(v -> {
                // Their chief gets their profile in the admin menu; anyone else a line about them.
                boolean chief = data.settlement(v.settlementId()).flatMap(s -> data.colony(s.colonyId()))
                        .map(c -> c.owner().equals(sp.getUUID())).orElse(false);
                if (!chief) {
                    sp.displayClientMessage(Villagers.statusLine(sl, data, v), true);
                    return;
                }
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, new dev.concord.network.AdminFocusPayload(v.settlementId(), v.id()));
                // The menu opens on their People page: build the snapshot for it.
                dev.concord.network.AdminSnapshotPayload.viewing(sp, v.settlementId() + "/people");
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, dev.concord.network.AdminSnapshotPayload.forPlayer(sp));
            });
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public UUID who() {
        return recordId != null ? recordId : getUUID();
    }

    @Override
    public void gesture() {
        swing(InteractionHand.MAIN_HAND);
    }

    @Override
    public int carriedCount() {
        int n = 0;
        for (net.minecraft.world.item.ItemStack s : carried) n += s.getCount();
        return n;
    }

    /** Into their hands, no limit asked (Carrier.hold; picking up is Carrier.carry). */
    @Override
    public void hold(java.util.List<net.minecraft.world.item.ItemStack> items) {
        for (net.minecraft.world.item.ItemStack s : items) if (!s.isEmpty()) carried.add(s.copy());
    }

    /** What they're carrying (copies), without putting it down. */
    @Override
    public java.util.List<net.minecraft.world.item.ItemStack> carried() {
        return carried.stream().map(net.minecraft.world.item.ItemStack::copy).toList();
    }

    public void dropCarried() {
        carried.clear();
    }

    /** Takes up to n of an item out of what they carry. */
    @Override
    public java.util.List<net.minecraft.world.item.ItemStack> uncarry(net.minecraft.world.item.Item item, int n) {
        java.util.List<net.minecraft.world.item.ItemStack> out = new java.util.ArrayList<>();
        for (java.util.Iterator<net.minecraft.world.item.ItemStack> it = carried.iterator(); it.hasNext() && n > 0; ) {
            net.minecraft.world.item.ItemStack s = it.next();
            if (!s.is(item)) continue;
            net.minecraft.world.item.ItemStack part = s.split(n);
            n -= part.getCount();
            out.add(part);
            if (s.isEmpty()) it.remove();
        }
        return out;
    }

    @Override
    public java.util.List<net.minecraft.world.item.ItemStack> holding() {
        return carried();
    }

    @Override
    public boolean useUp(net.minecraft.world.item.Item seed) {
        return !uncarry(seed, 1).isEmpty();
    }

    /** Death ends the villager, not just the body. */
    @Override
    public void die(DamageSource source) {
        if (level() instanceof ServerLevel && !carried.isEmpty()) {
            for (net.minecraft.world.item.ItemStack s : carried) spawnAtLocation(s);
            carried.clear();
        }
        if (level() instanceof ServerLevel sl && recordId != null) {
            Villagers.onDeath(sl, recordId, this, source);
        }
        super.die(source);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (recordId != null) tag.putUUID("concordVillager", recordId);
        if (hall != null) tag.putLong("home", hall.asLong());
        if (!carried.isEmpty()) {
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            for (net.minecraft.world.item.ItemStack s : carried) list.add(s.save(registryAccess()));
            tag.put("carried", list);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("concordVillager")) recordId = tag.getUUID("concordVillager");
        if (tag.contains("home")) {
            hall = net.minecraft.core.BlockPos.of(tag.getLong("home"));
            restrictTo(hall, HOME_RANGE);
        }
        carried.clear();
        for (net.minecraft.nbt.Tag t : tag.getList("carried", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            net.minecraft.world.item.ItemStack.parse(registryAccess(), t).ifPresent(carried::add);
        }
        setInvisible(false); // a body saved while down a mine comes back up: out of sight is only for the dig under way
    }
}
