package dev.concord.sim.flows;

import java.util.List;
import java.util.Map;
import java.util.function.IntToDoubleFunction;

/**
 * What a network built again keeps of the one before it, by place rather than by number: a pipe is
 * the same pipe if it runs between the same two cells, either way round (its flow then the other way),
 * and a probe (a node and the pipe it reads) is the same if it sits at the same cell in the same run.
 * Liquids and flues both carry their flows and their gauges' charts over this way. Pure.
 */
public final class Carry {
    private Carry() {
    }

    private static String run(List<Long> path) {
        return path.get(0) + ">" + path.get(path.size() - 1);
    }

    /** Each pipe's flow by where it runs, into flows. */
    public static void flows(Map<Integer, List<Long>> paths, IntToDoubleFunction flow, Map<String, Double> into) {
        paths.forEach((pipe, path) -> into.put(run(path), flow.applyAsDouble(pipe)));
    }

    /** Sets each pipe that ran before to its flow then (found from its other end: the other way). */
    public static void flows(Map<Integer, List<Long>> paths, Map<String, Double> flows, Setter set) {
        paths.forEach((pipe, path) -> {
            long a = path.get(0), z = path.get(path.size() - 1);
            Double q = flows.get(a + ">" + z);
            if (q != null) set.flow(pipe, q);
            else if ((q = flows.get(z + ">" + a)) != null) set.flow(pipe, -q);
        });
    }

    public interface Setter {
        void flow(int pipe, double kgPerSecond);
    }

    /** A probe's place: its node's cell and its pipe's run (none: "-"), the same however the network's numbered. */
    public static String probe(Map<Integer, Long> cellOf, Map<Integer, List<Long>> paths, int node, int pipe) {
        Long c = cellOf.get(node);
        List<Long> path = pipe < 0 ? null : paths.get(pipe);
        return c + "@" + (path == null ? "-" : run(path));
    }
}
