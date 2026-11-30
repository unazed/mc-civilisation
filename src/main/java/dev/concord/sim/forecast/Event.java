package dev.concord.sim.forecast;

import java.util.List;

/**
 * Something that happens to a forecast at a set time: `day` is days from the start (2.25 is six
 * hours into day 2). Settlements, villagers and farms are named by id or name; a blank settlement
 * means the first. Kinds:
 * <ul>
 * <li>stock: add `amount` of `item` to the stockpiles (negative takes it away; room isn't checked)</li>
 * <li>growth: crops on farm `target` ("*" for every farm) grow at `amount` times the rate until day `until`</li>
 * <li>leave: villager `target` leaves</li>
 * <li>join: a newcomer called `name` arrives, working the hours villager `target` works</li>
 * <li>portion: a serving of `item` is `amount` items</li>
 * <li>wage: profession `target` gets `amount` of `item` a day (0 takes the line out)</li>
 * <li>mix: farm `target` sows `amount` percent of seed `item`</li>
 * <li>policy: settlement policy `target` ("portioning" or "food_order") is set to `name`</li>
 * </ul>
 */
public record Event(double day, String kind, String settlement, String target, String item, double amount, double until,
                    String name) {
    public static final List<String> KINDS = List.of("stock", "growth", "leave", "join", "portion", "wage", "mix", "policy");

    /** The game tick it happens on, for a forecast starting at `start`. */
    public long tick(long start) {
        return tickOf(start, day);
    }

    /** The game tick `day` days into a forecast starting at `start` (never the start itself). */
    public static long tickOf(long start, double day) {
        return start + Math.max(1, Math.round(day * 24000));
    }
}
