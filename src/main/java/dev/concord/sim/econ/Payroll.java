package dev.concord.sim.econ;

import java.util.List;

/** A settlement at payday: its villagers, the day's meal draws, the wage baskets and the stockpiles they come from. */
public interface Payroll<V> {
    /** Labour-hours and standard meals of today's meal draws. */
    double drawnValue();

    double drawnMeals();

    /** A standard meal's value judged from the food in store (only asked for when too little was drawn today). */
    double storeMealValue();

    List<V> villagers();

    String id(V v);

    long arrived(V v);

    PayState pay(V v);

    /** Recent meals, each 0..1. */
    double[] meals(V v);

    /** The part of what they've eaten today that they were given (0 to 1); the rest they bought. */
    default double given(V v) {
        return 1;
    }

    /** Their profession from where they work, or null without work. */
    String profession(V v);

    /** Hours a day their timetable has them farming and studying. */
    double[] workHours(V v);

    /** Ticks they've worked farming and studying (their skill). */
    long farmWorked(V v);

    long studyWorked(V v);

    /** A profession's wage basket. */
    List<PayModule.Line> wages(String profession);

    /** The same for one villager, by what they're owed (a wage that tops their meals up). */
    default List<PayModule.Line> wages(V v, String profession, PayModule.Owed owed) {
        return wages(profession);
    }

    /** Whether an item's shared out by what each is owed when there isn't enough (else it's first come, first served). */
    default boolean shared(String item) {
        return false;
    }

    /** How many there are of an item that's shared out. */
    default long available(String item) {
        return 0;
    }

    /** Takes up to count of an item from the stockpiles for a wage: how many came out, or -1 for an item that doesn't exist. */
    int take(String item, int count);

    /** The same for one villager, who's handed it (coins go in their own purse). */
    default int take(V v, String item, int count) {
        return take(item, count);
    }

    /** An item's value now (labour-hours each). */
    double value(String item);

    /** Whether the profession wants the item (unwanted items count for less). */
    boolean wanted(String profession, String item);
}
