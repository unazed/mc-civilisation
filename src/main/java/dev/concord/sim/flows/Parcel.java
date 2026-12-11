package dev.concord.sim.flows;

/**
 * So much of a fluid, with everything that's true of it: which fluid, its mass (kg), how warm it is
 * (K), the pressure it's under (Pa, absolute), and what it carries (shares of its mass, in its
 * fluid's order). The one thing that passes between systems (the owner's rule, 2026-12-11): out of a
 * tank into a machine's slot or a pail, out of a machine into a tank. Whatever takes some takes all
 * of that with it, and whatever mixes two mixes all of it, so nothing a fluid has is lost by a
 * crossing that forgot it. A new property of a fluid is a field here.
 *
 * <p>And the one place the physics of a fluid is done (the owner's rule, the same day): warming and
 * cooling it, boiling and condensing it, letting it down to a lower pressure, each by its fluid's
 * own rules ({@link Fluid}, {@link Phase}), each giving back parcels that hold between them exactly
 * the mass, the carried things and the heat that went in ({@link #enthalpy}). A machine says what
 * it does to a parcel and takes what comes back; it never does the sums itself.
 *
 * <p>Never changed: every operation gives a new one. Plain Java, unit tested.
 */
public record Parcel(String fluid, double kg, double kelvin, double pascals, double[] shares) {
    /** 0 °C (K): heat is counted from liquid here. */
    public static final double ZERO = 273.15;

    public Parcel {
        kg = Math.max(0, kg);
        shares = shares == null ? new double[0] : shares.clone();
    }

    /** Under the outside's pressure. */
    public Parcel(String fluid, double kg, double kelvin, double[] shares) {
        this(fluid, kg, kelvin, Fluid.ATMOSPHERE, shares);
    }

    /** None of a fluid. */
    public static Parcel none(String fluid) {
        return new Parcel(fluid, 0, Fluid.AMBIENT, new double[0]);
    }

    /** So much of a fluid carrying nothing. */
    public static Parcel of(String fluid, double kg, double kelvin) {
        return new Parcel(fluid, kg, kelvin, new double[0]);
    }

    @Override
    public double[] shares() {
        return shares.clone();
    }

    public boolean empty() {
        return kg <= 1e-12;
    }

    /** The share of it that's the thing in this place of its fluid's list (0 past what it tracks). */
    public double share(int index) {
        return index >= 0 && index < shares.length ? shares[index] : 0;
    }

    /** Its volume (L) at a density (kg/m³). */
    public double litres(double density) {
        return kg * 1000 / density;
    }

    // ---- mixing and splitting

    /** The two mixed: the mass of both, each property by mass, under this one's pressure. The other must be the same fluid. */
    public Parcel plus(Parcel other) {
        if (!fluid.equals(other.fluid)) throw new IllegalArgumentException(fluid + " and " + other.fluid + " don't mix");
        double total = kg + other.kg;
        if (total <= 0) return this;
        double[] out = new double[Math.max(shares.length, other.shares.length)];
        for (int i = 0; i < out.length; i++) out[i] = (share(i) * kg + other.share(i) * other.kg) / total;
        return new Parcel(fluid, total, (kelvin * kg + other.kelvin * other.kg) / total, pascals, out);
    }

    /** So much of it (all of it, asked for more): alike in everything but mass. */
    public Parcel part(double kg) {
        return new Parcel(fluid, Math.min(this.kg, Math.max(0, kg)), kelvin, pascals, shares);
    }

    /** What's left with so much taken. */
    public Parcel less(double kg) {
        return new Parcel(fluid, this.kg - Math.min(this.kg, Math.max(0, kg)), kelvin, pascals, shares);
    }

    /** As much of it as weighs this: what a process gives off of what it took in (a batch's water, run off). */
    public Parcel weighing(double kg) {
        return new Parcel(fluid, kg, kelvin, pascals, shares);
    }

    /** With a share set (among so many tracked): what a process puts in it (silt in a washing table's water). */
    public Parcel carrying(int index, double share, int tracked) {
        double[] out = java.util.Arrays.copyOf(shares, Math.max(Math.max(shares.length, tracked), index + 1));
        if (index >= 0) out[index] = share;
        return new Parcel(fluid, kg, kelvin, pascals, out);
    }

    /** As numbers to keep (its mass, its temperature, then each share), and back from them. */
    public double[] kept() {
        double[] out = new double[2 + shares.length];
        out[0] = kg;
        out[1] = kelvin;
        System.arraycopy(shares, 0, out, 2, shares.length);
        return out;
    }

    public static Parcel kept(String fluid, double[] kept) {
        if (kept == null || kept.length < 2) return none(fluid);
        return new Parcel(fluid, Math.max(0, kept[0]), kept[1], java.util.Arrays.copyOfRange(kept, 2, kept.length));
    }

    /** Stood so many seconds in surroundings this warm, coming to within 1/e of them over `settles` seconds. */
    public Parcel stood(double ambientKelvin, double seconds, double settles) {
        return new Parcel(fluid, kg, ambientKelvin + (kelvin - ambientKelvin) * Math.exp(-Math.max(0, seconds) / settles), pascals, shares);
    }

    // ---- the physics: each gives back what holds all that went in

    /** What a change of state gave: the liquid there is now and the vapour (either may be none). */
    public record Change(Parcel liquid, Parcel vapour) {
        public double kg() {
            return liquid.kg() + vapour.kg();
        }

        public double enthalpy() {
            return liquid.enthalpy() + vapour.enthalpy();
        }
    }

    /** What a gas let down through an engine gave: the gas as it left, and the work it did (J). */
    public record Worked(Parcel left, double joules) {
    }

    private Fluid known() {
        Fluid f = Fluid.of(fluid);
        if (f == null) throw new IllegalStateException("no fluid " + fluid);
        return f;
    }

    /**
     * The heat it holds (J), counted from its liquid at 0 °C: a liquid's is its warmth; a vapour's is
     * its liquid's warmed to its boiling point under one atmosphere, boiled there, and the vapour
     * warmed on from that. It doesn't depend on the pressure (its vapour is an ideal gas), so letting
     * a parcel down through a valve keeps it.
     */
    public double enthalpy() {
        Fluid f = known();
        Phase ph = f.phase();
        if (ph == null || !f.gas()) return kg * f.specificHeat() * (kelvin - ZERO);
        Fluid l = Fluid.of(ph.liquid());
        return kg * (l.specificHeat() * (l.boilsK() - ZERO) + ph.latent() + f.specificHeat() * (kelvin - l.boilsK()));
    }

    /** Where it boils or condenses (K) under its pressure; NaN if its fluid does neither. */
    public double boiling() {
        Fluid f = known();
        Phase ph = f.phase();
        return ph == null ? Double.NaN : ph.boiling(pascals, Fluid.of(ph.liquid()));
    }

    /** It under another pressure, let there through a valve: nothing done, nothing lost (a liquid now over its boiling point boils by {@link #heated} with no heat). */
    public Parcel at(double pascals) {
        return new Parcel(fluid, kg, kelvin, pascals, shares);
    }

    /**
     * It under the pressure at which it boils or condenses as warm as it is: a liquid drying off
     * under the boil (a pan in the sun: heat put in then all goes to vapour, at its own
     * temperature), a vapour on a surface as cold as itself.
     */
    public Parcel saturated() {
        Phase ph = known().phase();
        return ph == null ? this : at(ph.saturation(kelvin));
    }

    /** The heat (J) that boils a kilogram of it as warm as it is (a vapour: that condenses it); 0 if its fluid does neither. */
    public double latent() {
        Fluid f = known();
        Phase ph = f.phase();
        return ph == null ? 0 : ph.latent(kelvin, Fluid.of(ph.liquid()), Fluid.of(ph.vapour()));
    }

    /** The heat (J) to take out of a vapour to bring all of it down as liquid where it condenses under its pressure; 0 for anything else. */
    public double toCondense() {
        Fluid f = known();
        Phase ph = f.phase();
        if (ph == null || !f.gas()) return 0;
        Fluid l = Fluid.of(ph.liquid());
        double condenses = ph.boiling(pascals, l);
        return kg * (f.specificHeat() * (kelvin - condenses) + ph.latent(condenses, l, f));
    }

    /**
     * It with so much heat put in (J; less than none: taken out, {@link #cooled}). A liquid warms to
     * where it boils under its pressure, and the rest boils it: the vapour takes with it what boils
     * off (stronger in that than the liquid was, by its phase's volatility), and what doesn't stays
     * in the liquid left. Boiled dry, what stayed is all that's left of the liquid, and the heat
     * over warms the vapour. A liquid already over its boiling point (let down from a higher
     * pressure) boils by its own heat with none put in: it flashes.
     */
    public Change heated(double joules) {
        if (joules < 0) return cooled(-joules);
        Fluid f = known();
        Phase ph = f.phase();
        if (kg <= 0) return f.gas() ? new Change(none(ph == null ? fluid : ph.liquid()), this) : new Change(this, none(ph == null ? fluid : ph.vapour()));
        if (f.gas()) {
            Parcel warmed = new Parcel(fluid, kg, kelvin + joules / (kg * f.specificHeat()), pascals, shares);
            return new Change(none(ph == null ? fluid : ph.liquid()), warmed);
        }
        if (ph == null) return new Change(new Parcel(fluid, kg, kelvin + joules / (kg * f.specificHeat()), pascals, shares), none(fluid));
        Fluid v = Fluid.of(ph.vapour());
        double boils = ph.boiling(pascals, f), c = f.specificHeat(), toBoil = kg * c * (boils - kelvin);
        if (joules <= toBoil) return new Change(new Parcel(fluid, kg, kelvin + joules / (kg * c), pascals, shares), none(ph.vapour()));
        double spare = joules - toBoil, latent = ph.latent(boils, f, v);
        // What it's made of (kg): the liquid itself, and each thing it carries.
        int n = f.carries().size();
        double[] carried = new double[n];
        double pure = kg, volatile_ = 0;
        for (int i = 0; i < n; i++) {
            carried[i] = kg * share(i);
            pure -= carried[i];
            if (f.boilsOff(f.carries().get(i))) volatile_ += carried[i];
        }
        pure = Math.max(0, pure);
        // Each kilogram of the liquid boiled takes so much of each thing that boils off with it.
        double[] with = new double[n];
        double all = 0, base = pure + volatile_;
        for (int i = 0; i < n; i++) {
            if (!f.boilsOff(f.carries().get(i)) || base <= 0) continue;
            with[i] = ph.vapourShare(carried[i] / base);
            all += with[i];
        }
        double scale = all > 0.9 ? 0.9 / all : 1; // never all of the vapour
        double rate = 0;
        for (int i = 0; i < n; i++) {
            with[i] = with[i] * scale / (1 - Math.min(0.9, all));
            rate += with[i];
        }
        double boiled = Math.min(pure, spare / (latent * (1 + rate)));
        boolean dry = boiled >= pure - 1e-12;
        double[] went = new double[n];
        double vapourKg = boiled;
        for (int i = 0; i < n; i++) {
            if (!f.boilsOff(f.carries().get(i))) continue;
            went[i] = dry ? carried[i] : Math.min(carried[i], with[i] * boiled);
            vapourKg += went[i];
        }
        double over = Math.max(0, spare - vapourKg * latent), liquidKg = kg - vapourKg;
        double[] left = new double[n], gone = new double[v.shares()];
        for (int i = 0; i < n; i++) {
            if (liquidKg > 1e-12) left[i] = (carried[i] - went[i]) / liquidKg;
            int to = v.share(f.carries().get(i));
            if (to >= 0 && vapourKg > 1e-12) gone[to] = went[i] / vapourKg;
        }
        // The heat over warms the vapour (all boiled away), or what little a carried thing ran out and left.
        double vapourK = vapourKg > 1e-12 ? boils + over / (vapourKg * v.specificHeat()) : boils;
        return new Change(new Parcel(fluid, liquidKg, boils, pascals, left), new Parcel(ph.vapour(), vapourKg, vapourK, pascals, gone));
    }

    /**
     * It with so much heat taken out (J; less than none: put in, {@link #heated}). A vapour cools to
     * where it condenses under its pressure, and the rest condenses it: the liquid comes down there
     * carrying what that vapour carried. All condensed, the heat still to go cools the liquid.
     * A liquid only cools.
     */
    public Change cooled(double joules) {
        if (joules < 0) return heated(-joules);
        Fluid f = known();
        Phase ph = f.phase();
        if (kg <= 0) return heated(0);
        if (!f.gas()) {
            Parcel cool = new Parcel(fluid, kg, Math.max(1, kelvin - joules / (kg * f.specificHeat())), pascals, shares);
            return new Change(cool, none(ph == null ? fluid : ph.vapour()));
        }
        if (ph == null) return new Change(none(fluid), new Parcel(fluid, kg, Math.max(1, kelvin - joules / (kg * f.specificHeat())), pascals, shares));
        Fluid l = Fluid.of(ph.liquid());
        double condenses = ph.boiling(pascals, l), c = f.specificHeat(), toCondense = kg * c * (kelvin - condenses);
        if (joules <= toCondense) return new Change(none(ph.liquid()), new Parcel(fluid, kg, kelvin - joules / (kg * c), pascals, shares));
        double spare = joules - toCondense, latent = ph.latent(condenses, l, f);
        double came = Math.min(kg, spare / latent), over = Math.max(0, spare - came * latent);
        double[] carried = new double[l.shares()];
        for (int i = 0; i < f.carries().size(); i++) {
            int to = l.share(f.carries().get(i));
            if (to >= 0) carried[to] = share(i);
        }
        double liquidK = came > 1e-12 ? Math.max(1, condenses - over / (came * l.specificHeat())) : condenses;
        return new Change(new Parcel(ph.liquid(), came, liquidK, pascals, carried), new Parcel(fluid, kg - came, condenses, pascals, shares));
    }

    /** What a gas cooled gave: the gas left, what fell out of it (each a liquid, as cold as the gas), and the heat it all gave up (J). */
    public record Shed(Parcel gas, java.util.List<Parcel> fell, double joules) {
    }

    /**
     * A gas brought down to a temperature (K) under its pressure, by its fluid's rules for what
     * falls out of it ({@link Falls}): a fog that settles by a range of temperature, a vapour down
     * to what the gas holds saturated, and what goes down dissolved in either. The heat given up is
     * the gas's own cooling and what each thing gave falling. Cooling in two steps sheds what one
     * does. Warmed, or with no such rules, nothing falls.
     */
    public Shed shed(double kelvin) {
        Fluid f = known();
        double to = Math.min(this.kelvin, kelvin);
        int n = f.carries().size();
        double[] had = new double[n];
        double dry = kg;
        for (int i = 0; i < n; i++) {
            had[i] = kg * share(i);
            dry -= had[i];
        }
        dry = Math.max(0, dry);
        double[] left = had.clone();
        double joules = kg * f.specificHeat() * (this.kelvin - to);
        java.util.List<Parcel> fell = new java.util.ArrayList<>();
        for (Falls r : f.sheds()) {
            int i = f.share(r.carried());
            Fluid into = Fluid.of(r.into());
            if (i < 0 || had[i] <= 0 || into == null) continue;
            double gone, latent;
            if (r.saturated()) {
                Phase ph = into.phase();
                if (ph == null) continue;
                Fluid v = Fluid.of(ph.vapour());
                // What the rest of the gas holds of it as vapour: by its vapour pressure's share of the pressure, and the two's weights.
                double y = Math.min(0.95, ph.saturation(to) / Math.max(1000, pascals)), taken = 0;
                for (String t : r.takes()) if (f.share(t) >= 0) taken += had[f.share(t)];
                // The rest is the gas and what it takes down still in it, which goes as this does: so cooled
                // again to where it is, no more falls.
                double holds = y / (1 - y) * f.gasConstant() / v.gasConstant(), over = had[i] - holds * (dry + taken);
                gone = over <= 0 ? 0 : Math.min(had[i], over / (1 - holds * taken / had[i]));
                latent = ph.latent(to, into, v);
            } else {
                double was = r.left(this.kelvin);
                gone = was <= 0 ? had[i] : had[i] * (1 - r.left(to) / was);
                latent = r.latent();
            }
            if (gone <= 1e-12 * kg) continue; // nothing, or a crumb of rounding
            double total = gone;
            double[] with = new double[into.shares()];
            for (String t : r.takes()) {
                int j = f.share(t), k = into.share(t);
                if (j < 0) continue;
                double went = had[j] * gone / had[i];
                left[j] -= went;
                total += went;
                if (k >= 0) with[k] = went;
            }
            left[i] -= gone;
            for (int k = 0; k < with.length; k++) with[k] /= total;
            fell.add(new Parcel(r.into(), total, to, pascals, with));
            joules += gone * latent;
        }
        double all = dry;
        for (double l : left) all += Math.max(0, l);
        double[] shares = new double[n];
        for (int i = 0; i < n; i++) shares[i] = all > 1e-12 ? Math.max(0, left[i]) / all : 0;
        return new Shed(new Parcel(fluid, all, to, pascals, shares), fell, joules);
    }

    /**
     * A gas let down to a lower pressure having done so much work on the way (J: an engine's
     * cylinder says what its strokes took): it cools by exactly that, and never by more than an ideal
     * expansion gives (what's asked past that isn't given: the work that came back is what it did).
     * With none it's {@link #at}. A liquid does no work to speak of. Steam left colder than it
     * condenses at is wet: {@link #cooled} with no heat taken says how much of it is water.
     */
    public Worked worked(double pascals, double joules) {
        double most = expanded(pascals, 1).joules(), work = Math.max(0, Math.min(most, joules));
        if (work <= 0) return new Worked(at(pascals), 0);
        return new Worked(new Parcel(fluid, kg, kelvin - work / (kg * known().specificHeat()), pascals, shares), work);
    }

    /**
     * A gas let down to a lower pressure doing work on the way, by how well it's done: so much (0 to
     * 1) of what an ideal expansion gives.
     */
    public Worked expanded(double pascals, double efficiency) {
        Fluid f = known();
        if (!f.gas() || kg <= 0 || pascals >= this.pascals) return new Worked(at(pascals), 0);
        double c = f.specificHeat(), gamma = c / (c - f.gasConstant());
        double ideal = kelvin * Math.pow(pascals / this.pascals, (gamma - 1) / gamma);
        double work = kg * c * (kelvin - ideal) * Math.max(0, Math.min(1, efficiency));
        return new Worked(new Parcel(fluid, kg, kelvin - work / (kg * c), pascals, shares), work);
    }
}
