package dev.concord.structure;

import dev.concord.sim.Professions;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * What a kind of structure is, declared once: the controller block that makes one, the station
 * blocks (accessories) that belong to it, the room it needs, who works it, whether it's named and
 * whether it's a node on the Logistics page. Code asks the kind instead of checking block classes.
 */
public record StructureKind(String id, Class<? extends Block> controller, java.util.function.Predicate<Block> stations, Room room,
                            Professions.Profession profession, boolean nameable, boolean node) {

    /**
     * The room a controller needs: NONE (a farm, a mine: no room at all), ENCLOSED (shared with
     * other controllers if the working spaces keep their stations apart), EXCLUSIVE (its room is its own).
     */
    public enum Room { NONE, ENCLOSED, EXCLUSIVE }

    public boolean isController(Block b) {
        return controller.isInstance(b);
    }

    public boolean isStation(Block b) {
        return stations.test(b);
    }

    /** Stations given as block classes. */
    @SafeVarargs
    public static java.util.function.Predicate<Block> of(Class<? extends Block>... classes) {
        List<Class<? extends Block>> list = List.of(classes);
        return b -> {
            for (Class<? extends Block> c : list) if (c.isInstance(b)) return true;
            return false;
        };
    }

    /** Whether it's worked by a profession of its own (its workers carry, fetch and tend). */
    public boolean worked() {
        return profession != null;
    }
}
