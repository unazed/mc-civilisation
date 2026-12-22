package dev.concord.sim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/** What someone does with their free time: of the errands they'd go on, the one that pulls hardest and can be made. */
public final class FreeTime {
    private FreeTime() {
    }

    /**
     * The first trip there is, the errand with the strongest pull asked first (as listed when they pull alike), or null. A
     * trip may take planning a walk, so none is asked for once one's been found, nor for an errand with no pull.
     */
    public static <E, T> T choose(List<E> errands, ToDoubleFunction<E> pull, Function<E, T> trip) {
        record Pulled<E>(E errand, double pull) {
        }
        List<Pulled<E>> by = new ArrayList<>();
        for (E e : errands) {
            double p = pull.applyAsDouble(e);
            if (p > 0) by.add(new Pulled<>(e, p));
        }
        by.sort(Comparator.comparingDouble((Pulled<E> p) -> p.pull()).reversed());
        for (Pulled<E> p : by) {
            T t = trip.apply(p.errand());
            if (t != null) return t;
        }
        return null;
    }
}
