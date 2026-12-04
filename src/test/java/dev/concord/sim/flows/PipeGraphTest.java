package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipeGraphTest {
    private static long c(int x, int y, int z) {
        return FlueGraph.pack(x, y, z);
    }

    private static void run(FluidNetwork n, double seconds) {
        for (int i = 0; i < seconds * 20; i++) n.step(0.05);
    }

    @Test
    void twoTanksJoinedLevelOut() {
        // Two 3-tall tanks at x 0 and x 4, a pipe along the floor between them; one starts with 2 m³, the other empty.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int x = 1; x <= 3; x++) pipes.put(c(x, 64, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(0, 64, 0), new PipeGraph.Tank(64, 3, 2000, 288, null),
                c(4, 64, 0), new PipeGraph.Tank(64, 3, 0, 288, null));
        Map<Long, Long> cells = new HashMap<>();
        for (int y = 64; y < 67; y++) {
            cells.put(c(0, y, 0), c(0, 64, 0));
            cells.put(c(4, y, 0), c(4, 64, 0));
        }
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, tanks, cells, Map.of(), p -> false, 288);
        int a = b.tank.get(c(0, 64, 0)), z = b.tank.get(c(4, 64, 0));
        run(b.net, 600);
        assertEquals(1000, b.net.mass(a), 20);
        assertEquals(2000, b.net.mass(a) + b.net.mass(z), 0.01); // the pipes hold a little too (always full: no air pockets)
    }

    @Test
    void anIntakeFillsATankWithWhatItsWaterCarries() {
        // Sea water 2 m deep over an intake, a pipe up into a tank whose floor is level with the intake.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int x = 1; x <= 4; x++) pipes.put(c(x, 64, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(5, 64, 0), new PipeGraph.Tank(64, 4, 0, 288, null));
        Map<Long, Long> cells = new HashMap<>();
        for (int y = 64; y < 68; y++) cells.put(c(5, y, 0), c(5, 64, 0));
        Map<Long, PipeGraph.Intake> intakes = Map.of(c(0, 64, 0), new PipeGraph.Intake(2 * 9806.65, new double[]{0.035}, 288));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, tanks, cells, intakes, p -> false, 288);
        int t = b.tank.get(c(5, 64, 0));
        run(b.net, 900);
        // It fills to about the sea's level over the intake (plus the half-block the intake sits above the floor).
        assertTrue(b.net.level(t) > 2.2 && b.net.level(t) < 2.8, "" + b.net.level(t));
        assertEquals(0.035, b.net.share(t, Fluid.WATER.share("salt")), 5e-4); // the pipes' first fresh water dilutes it a hair
    }

    @Test
    void aTankOfAnotherFluidIsAShutEnd() {
        // A water tank at x 0, a pipe along to x 4 where a tank of oil stands: the game leaves that one out
        // of the water's network (it's a network of its own), so the pipe just ends against it.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int x = 1; x <= 3; x++) pipes.put(c(x, 64, 0), new PipeGraph.Cell(0.05, 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(0, 64, 0), new PipeGraph.Tank(64, 1, 800, 288, null));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, tanks, Map.of(c(0, 64, 0), c(0, 64, 0)), Map.of(), p -> false, 288);
        assertTrue(b.spills.isEmpty());
        assertTrue(!b.tankAt.containsKey(c(4, 64, 0)));
        assertEquals(1, b.tank.size());
        int t = b.tank.get(c(0, 64, 0));
        run(b.net, 60);
        assertEquals(800, b.net.mass(t), 0.01); // nothing leaves by the shut end
        assertEquals(0, b.net.flow(b.at.get(c(3, 64, 0))[1]), 1e-6);
    }

    @Test
    void anOpenEndSpillsButNeverDraws() {
        // A full tank with a pipe out of its foot, ending in the air: it drains; an end above an empty tank draws nothing.
        Map<Long, PipeGraph.Cell> pipes = new HashMap<>();
        for (int x = 1; x <= 3; x++) pipes.put(c(x, 64, 0), new PipeGraph.Cell(0.025, 1));
        Map<Long, PipeGraph.Tank> tanks = Map.of(c(0, 64, 0), new PipeGraph.Tank(64, 2, 2000, 288, null));
        Map<Long, Long> cells = Map.of(c(0, 64, 0), c(0, 64, 0), c(0, 65, 0), c(0, 64, 0));
        PipeGraph.Built b = PipeGraph.build(Fluid.WATER, pipes, tanks, cells, Map.of(), p -> p == c(4, 64, 0), 288);
        assertEquals(1, b.spills.size());
        int t = b.tank.get(c(0, 64, 0));
        run(b.net, 120);
        assertTrue(b.net.mass(t) < 1900, "" + b.net.mass(t));
        PipeGraph.Built e = PipeGraph.build(Fluid.WATER, pipes, Map.of(c(0, 64, 0), new PipeGraph.Tank(64, 2, 0, 288, null)), cells,
                Map.of(), p -> p == c(4, 64, 0), 288);
        run(e.net, 60);
        assertEquals(0, e.net.mass(e.tank.get(c(0, 64, 0))), 0.05); // only what the pipes held when built runs in
    }
}
