package dev.concord.liquid;

import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.SteamWall;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A steam network's pipe walls (steam slice 3, sim/flows/SteamWall): each tick, before the step, each
 * node is told what its walls take (half of each pipe's outside at either end): cooling it while
 * it's superheated, else condensing it away. Once a second what they took warms the rooms they're in.
 */
final class SteamWalls {
    private SteamWalls() {
    }

    /** A network's wall area by node (m²), the air round each (K), and the heat each gave this second (J): kept with its build. */
    static final class Walls {
        final Object built;
        final Map<Integer, Double> area = new HashMap<>(), air = new HashMap<>(), given = new HashMap<>();

        Walls(Object built) {
            this.built = built;
        }
    }

    private static Walls walls(ServerLevel level, LiquidNet n) {
        if (n.walls != null && n.walls.built == n.b) return n.walls;
        Walls w = new Walls(n.b);
        var net = n.b.net;
        for (var e : n.b.bore.entrySet()) {
            int p = e.getKey();
            List<Long> path = n.b.path.get(p);
            double length = Math.max(0.5, path == null ? 0.5 : path.size() - 1);
            double half = SteamWall.area(length, e.getValue()) / 2;
            w.area.merge(net.from(p), half, Double::sum);
            w.area.merge(net.to(p), half, Double::sum);
        }
        for (int node : w.area.keySet()) {
            Long c = n.b.cellOf.get(node);
            w.air.put(node, c == null ? Fluid.AMBIENT : dev.concord.heat.Heat.ambient(level, BlockPos.of(c)));
        }
        n.walls = w;
        return w;
    }

    static void before(ServerLevel level, LiquidNet n) {
        if (!n.steam()) return;
        Walls w = walls(level, n);
        var net = n.b.net;
        double[] none = new double[1];
        n.condensing = 0;
        n.condensingAmmonia = 0;
        int ammonia = Math.max(0, Fluid.STEAM.share("ammonia"));
        w.area.forEach((node, area) -> {
            double t = net.temperature(node);
            double[] l = SteamWall.loss(t, net.gauge(node) + Fluid.ATMOSPHERE, w.air.get(node), area);
            // An engine's exhaust here: the heat its work took, and the water that came out of its steam.
            double[] ex = n.exhausts.get(node);
            double took = ex == null ? 0 : ex[0], came = ex == null ? 0 : ex[1];
            double wet = Math.max(0, l[1]) + came;
            n.condensing += wet;
            n.condensingAmmonia += wet * net.share(node, ammonia);
            net.heat(node, l[1] > 0 ? -took : -l[0] - took);
            net.source(node, -wet, t, none);
            if (l[0] > 0) w.given.merge(node, l[0] * LiquidSteps.DT, Double::sum);
        });
        // An exhaust with no pipe on it (straight out to the air): no wall, the same sums.
        n.exhausts.forEach((node, ex) -> {
            if (w.area.containsKey(node)) return;
            n.condensing += ex[1];
            net.heat(node, -ex[0]);
            net.source(node, -ex[1], net.temperature(node), none);
        });
    }

    /** Once a second: what the walls gave warms the rooms they're in. */
    static void second(ServerLevel level, LiquidNet n) {
        if (!n.steam() || n.walls == null) return;
        n.walls.given.forEach((node, joules) -> {
            Long c = n.b.cellOf.get(node);
            if (c != null && joules > 0) dev.concord.heat.Heat.vent(level, BlockPos.of(c), 0, joules);
        });
        n.walls.given.clear();
    }
}
