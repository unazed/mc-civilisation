package dev.concord.debug;

import dev.concord.network.DebugPathPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Mobs whose paths a player is watching with the debug tool. Sends each path a few times a second,
 * and says in chat whenever what the mob is doing (its running goals) changes.
 */
public final class PathTracker {
    private static final int SEND_EVERY = 4;
    private static final Map<UUID, Set<Integer>> WATCHING = new HashMap<>();
    private static int ticks;
    /** The last goals said for each watcher and mob ("player|mob id"). */
    private static final Map<String, String> GOALS = new HashMap<>();

    private PathTracker() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(ServerTickEvent.Post.class, e -> tick(e.getServer()));
        bus.addListener(PlayerEvent.PlayerLoggedOutEvent.class, e -> {
            WATCHING.remove(e.getEntity().getUUID());
            GOALS.keySet().removeIf(k -> k.startsWith(e.getEntity().getUUID() + "|"));
        });
    }

    /** Starts or stops watching a mob's path. */
    public static void toggle(ServerPlayer player, Mob mob) {
        Set<Integer> set = WATCHING.computeIfAbsent(player.getUUID(), k -> new HashSet<>());
        GOALS.remove(player.getUUID() + "|" + mob.getId());
        if (set.remove(mob.getId())) {
            PacketDistributor.sendToPlayer(player, DebugPathPayload.stop(mob.getId()));
            ControllerDebug.header(player, "Stopped tracking " + mob.getName().getString() + "'s path");
            return;
        }
        set.add(mob.getId());
        ControllerDebug.header(player, "Tracking " + mob.getName().getString() + "'s path (#" + mob.getId() + ")");
        ControllerDebug.line(player, "Position", mob.blockPosition().toShortString());
        ControllerDebug.line(player, "Navigation", mob.getNavigation().getClass().getSimpleName()
                + (mob.getNavigation().isInProgress() ? ", moving" : ", idle"));
        ControllerDebug.line(player, "Speed", String.format(java.util.Locale.ROOT, "%.3f", mob.getSpeed()));
        send(player, mob);
        goals(player, mob);
    }

    private static void tick(MinecraftServer server) {
        if (++ticks < SEND_EVERY || WATCHING.isEmpty()) {
            return;
        }
        ticks = 0;
        for (Map.Entry<UUID, Set<Integer>> e : WATCHING.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null) continue;
            Iterator<Integer> it = e.getValue().iterator();
            while (it.hasNext()) {
                int id = it.next();
                Entity entity = player.serverLevel().getEntity(id);
                if (!(entity instanceof Mob mob) || !mob.isAlive()) {
                    it.remove();
                    PacketDistributor.sendToPlayer(player, DebugPathPayload.stop(id));
                    continue;
                }
                send(player, mob);
                goals(player, mob);
            }
        }
    }

    /** Prints the mob's running goals if they've changed since last said. */
    private static void goals(ServerPlayer player, Mob mob) {
        List<String> running = new ArrayList<>();
        for (net.minecraft.world.entity.ai.goal.WrappedGoal w : mob.goalSelector.getAvailableGoals()) {
            if (!w.isRunning()) continue;
            String d = describe(w.getGoal());
            if (d != null) running.add(d);
        }
        String now = running.isEmpty() ? "idle" : String.join(" + ", running);
        String key = player.getUUID() + "|" + mob.getId();
        if (now.equals(GOALS.put(key, now))) return;
        ControllerDebug.line(player, mob.getName().getString(), now);
    }

    /** A goal in words, or null for ones that run all the time and say nothing (looking around, doors, floating). */
    private static String describe(net.minecraft.world.entity.ai.goal.Goal goal) {
        if (goal instanceof dev.concord.entity.Described d) return d.describe();
        if (goal instanceof net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal) return "back towards home area";
        if (goal instanceof net.minecraft.world.entity.ai.goal.RandomStrollGoal) return "wandering";
        if (goal instanceof net.minecraft.world.entity.ai.goal.LookAtPlayerGoal
                || goal instanceof net.minecraft.world.entity.ai.goal.RandomLookAroundGoal
                || goal instanceof net.minecraft.world.entity.ai.goal.OpenDoorGoal
                || goal instanceof net.minecraft.world.entity.ai.goal.FloatGoal) return null;
        return goal.getClass().getSimpleName();
    }

    private static void send(ServerPlayer player, Mob mob) {
        Path path = mob.getNavigation().getPath();
        List<BlockPos> nodes = new ArrayList<>();
        int next = 0;
        Optional<BlockPos> target = Optional.empty();
        if (path != null && !path.isDone()) {
            for (int i = 0; i < path.getNodeCount(); i++) {
                Node n = path.getNode(i);
                nodes.add(new BlockPos(n.x, n.y, n.z));
            }
            next = path.getNextNodeIndex();
            target = Optional.ofNullable(path.getTarget());
        }
        PacketDistributor.sendToPlayer(player, new DebugPathPayload(mob.getId(), true, nodes, next, target));
    }
}
