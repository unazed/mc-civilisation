package dev.concord.settlement;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.BinaryHeap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.Target;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A path search that can stop and carry on next tick: vanilla's (PathFinder.findPath, step for step,
 * with a stand-in's node evaluator settings, range and node budget, arriving on a spot exactly), but
 * its loop is ours, so it's done a millisecond at a time. A search that can't get where it's going
 * visits every node of its budget, 10 to 25 ms for a stand-in's, and nothing asked in the background
 * (is this body cut off, can these plots be walked to) needs its answer this tick.
 *
 * <p>It reads the world as it is on each tick it runs, so a block changed half-way is seen by the
 * half after: no worse than the answer going stale a tick later, which these checks already allow for.
 */
public final class SlicedSearch {
    private final WalkNodeEvaluator eval = new WalkNodeEvaluator();
    private final BinaryHeap open = new BinaryHeap();
    private final Node[] neighbors = new Node[32];
    private final Map<Target, BlockPos> targets = new LinkedHashMap<>();
    private final net.minecraft.world.level.Level level;
    private final float range;
    private final int budget;
    private Node start;
    private int visited;
    private boolean done;
    private Path path;

    /** A search from where the stand-in stands now to any of the spots; it needn't stay there after. */
    public SlicedSearch(PathfinderMob probe, Set<BlockPos> spots) {
        level = probe.level();
        range = (float) probe.getAttributeValue(Attributes.FOLLOW_RANGE);
        budget = Access.nodes(probe);
        NodeEvaluator from = probe.getNavigation().getNodeEvaluator();
        eval.setCanPassDoors(from.canPassDoors());
        eval.setCanOpenDoors(from.canOpenDoors());
        eval.setCanFloat(from.canFloat());
        eval.setCanWalkOverFences(from.canWalkOverFences());
        if (spots.isEmpty() || probe.getY() < level.getMinBuildHeight()) {
            done = true;
            return;
        }
        int r = (int) (range + 8);
        BlockPos at = probe.blockPosition();
        eval.prepare(new PathNavigationRegion(level, at.offset(-r, -r, -r), at.offset(r, r, r)), probe);
        start = eval.getStart();
        if (start == null) {
            finish();
            return;
        }
        for (BlockPos s : spots) targets.put(eval.getTarget(s.getX(), s.getY(), s.getZ()), s);
        start.g = 0;
        start.h = bestH(start);
        start.f = start.h;
        open.insert(start);
    }

    private float bestH(Node node) {
        float best = Float.MAX_VALUE;
        for (Target t : targets.keySet()) {
            float d = node.distanceTo(t);
            t.updateBest(d, node);
            best = Math.min(d, best);
        }
        return best;
    }

    /** Carries on for about this long (it's told to Access as searching done this tick); true once it's finished. */
    public boolean step(long nanos) {
        if (done) return true;
        long began = System.nanoTime();
        Target got = null;
        boolean out = false;
        for (int n = 0; ; n++) {
            if ((n & 15) == 15 && System.nanoTime() - began >= nanos) break;
            if (open.isEmpty() || ++visited >= budget) {
                out = true;
                break;
            }
            Node node = open.pop();
            node.closed = true;
            for (Target t : targets.keySet()) {
                if (node.distanceManhattan(t) <= 0) {
                    t.setReached();
                    if (got == null) got = t;
                }
            }
            if (got != null) break;
            if (node.distanceTo(start) >= range) continue;
            int k = eval.getNeighbors(neighbors, node);
            for (int i = 0; i < k; i++) {
                Node next = neighbors[i];
                float d = node.distanceTo(next);
                next.walkedDistance = node.walkedDistance + d;
                float g = node.g + d + next.costMalus;
                if (next.walkedDistance < range && (!next.inOpenSet() || g < next.g)) {
                    next.cameFrom = node;
                    next.g = g;
                    next.h = bestH(next) * 1.5F;
                    if (next.inOpenSet()) {
                        open.changeCost(next, next.g + next.h);
                    } else {
                        next.f = next.g + next.h;
                        open.insert(next);
                    }
                }
            }
        }
        if (got != null) {
            List<Node> nodes = new ArrayList<>();
            for (Node n = got.getBestNode(); n != null; n = n.cameFrom) nodes.add(n);
            java.util.Collections.reverse(nodes);
            path = new Path(nodes, targets.get(got), true);
        }
        if (got != null || out) finish();
        Access.searched(level, System.nanoTime() - began);
        return done;
    }

    private void finish() {
        done = true;
        eval.done();
        open.clear();
    }

    public boolean done() {
        return done;
    }

    /** The path to the spot it got to, once done; null when it got to none. */
    public Path path() {
        return path;
    }
}
