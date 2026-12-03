package dev.concord.sim;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every settlement policy, its options and its default. The admin menu builds its Policies tab
 * from this list, so adding a policy means adding one entry here (plus its lang keys:
 * concord.policy.ID, concord.policy.ID.OPTION and concord.policy.ID.OPTION.desc).
 */
public final class Policies {

    public record Policy(String id, List<String> options, String defaultOption) {
        public boolean allows(String option) {
            return options.contains(option);
        }
    }

    /** Who eats first when there isn't enough food for everyone. */
    public static final Policy PORTIONING = new Policy("portioning", List.of("fair", "tenure", "hungriest"), "fair");
    /** Which foods are eaten first. */
    public static final Policy FOOD_ORDER = new Policy("food_order", List.of("cheapest", "filling", "varied"), "cheapest");

    public static final List<Policy> ALL = List.of(PORTIONING, FOOD_ORDER);

    private Policies() {
    }

    public static Optional<Policy> byId(String id) {
        return ALL.stream().filter(p -> p.id().equals(id)).findFirst();
    }

    /** A settlement's choice for a policy, falling back to the default for anything unset or invalid. */
    public static String get(Map<String, String> chosen, Policy policy) {
        String v = chosen.get(policy.id());
        return v != null && policy.allows(v) ? v : policy.defaultOption();
    }
}
