package dev.concord.sim.forecast;

import java.util.ArrayList;
import java.util.List;

/** Where a run's rows go. */
public interface Output {
    void market(Rows.Market r);

    void villager(Rows.Villager r);

    void settlement(Rows.Settlement r);

    void colony(Rows.Colony r);

    /** Keeps every row, in the order they came. */
    final class Kept implements Output {
        public final List<Rows.Market> market = new ArrayList<>();
        public final List<Rows.Villager> villagers = new ArrayList<>();
        public final List<Rows.Settlement> settlements = new ArrayList<>();
        public final List<Rows.Colony> colonies = new ArrayList<>();

        public void market(Rows.Market r) {
            market.add(r);
        }

        public void villager(Rows.Villager r) {
            villagers.add(r);
        }

        public void settlement(Rows.Settlement r) {
            settlements.add(r);
        }

        public void colony(Rows.Colony r) {
            colonies.add(r);
        }

        /** Another run's rows after these. */
        public void addAll(Kept o) {
            market.addAll(o.market);
            villagers.addAll(o.villagers);
            settlements.addAll(o.settlements);
            colonies.addAll(o.colonies);
        }
    }
}
