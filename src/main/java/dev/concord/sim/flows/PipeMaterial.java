package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.List;

/**
 * What a liquid pipe is made of, and the bores it's made in (the owner's ask, 2026-12-11: a ladder of
 * sizes for each material, the numbers by a rule and not picked a pipe at a time). A material is a
 * working stress, a wall (so thick, and thicker with the bore), a density, a roughness and the heat it
 * stands; a pipe's burst rating, its friction and the metal in a metre of it follow from those and
 * its bore. Pure.
 *
 * <p>The stresses are working figures far under what the metal breaks at (seams, threads, joints and
 * rust are in them), set so the three pipes there were before keep the ratings they had: wrought iron
 * 25 mm 1.6 MPa and 50 mm 1 MPa, cast iron 100 mm 0.6 MPa.
 */
public enum PipeMaterial {
    /** A log bored through: thick-walled and weak, for cold water at a low head. It chars and splits on steam. */
    WOOD("log", "log_pipe", "#minecraft:logs", 1.0e5, 0.060, 0, 600, 5e-4, 373.15, 50, 75, 100, 150),
    /** Lead, drawn or cast round a core: soft, smooth, easily worked; low pressures, and nothing hot. */
    LEAD("lead", "lead_pipe", "concord:lead_ingot", 1.0e6, 0.003, 0.06, 11340, 1.5e-6, 523.15, 15, 25, 40, 50),
    /** Wrought-iron tube, lap-welded: the pressure and steam pipe. */
    WROUGHT_IRON("wrought_iron", "wrought_iron_pipe", "concord:wrought_iron", 6.2e6, 0.0025, 0.03, 7700, 4.5e-5, Double.POSITIVE_INFINITY, 15, 25, 40, 50, 80, 100),
    /** Cast iron, poured in lengths: wide, cheap for its size, rough, brittle; mains for water and gas. */
    CAST_IRON("cast_iron", "cast_iron_pipe", "concord:pig_iron", 3.0e6, 0.006, 0.04, 7200, 2.6e-4, Double.POSITIVE_INFINITY, 80, 100, 150, 200, 300),
    /** Copper tube, drawn: thin, smooth and dear; its joints are soldered, which is what the heat finds first. */
    COPPER("copper", "copper_pipe", "minecraft:copper_ingot", 1.2e7, 0.001, 0.02, 8940, 1.5e-6, 673.15, 15, 25, 40, 50);

    /** An ingot's metal (kg): about a litre of iron. */
    public static final double INGOT = 8;

    private final String key, stem, metal;
    private final double stress, wall, wallPerBore, density, roughness, limit;
    private final int[] bores;

    PipeMaterial(String key, String stem, String metal, double stress, double wall, double wallPerBore, double density, double roughness, double limit, int... bores) {
        this.key = key;
        this.stem = stem;
        this.metal = metal;
        this.stress = stress;
        this.wall = wall;
        this.wallPerBore = wallPerBore;
        this.density = density;
        this.roughness = roughness;
        this.limit = limit;
        this.bores = bores;
    }

    /** Its name in keys and texture names. */
    public String key() {
        return key;
    }

    /** The item it's made of (a tag for wood). */
    public String metal() {
        return metal;
    }

    /** The bores it's made in (mm), narrowest first. */
    public int[] bores() {
        return bores.clone();
    }

    /** Its wall's roughness (m). */
    public double roughness() {
        return roughness;
    }

    /** The heat it stands (K); past it, it fails. Infinite for iron. */
    public double limit() {
        return limit;
    }

    /** Its wall at a bore (m): thicker as it widens, but not in step. */
    public double wall(double bore) {
        return wall + wallPerBore * bore;
    }

    /** What it bursts at (Pa above outside): the hoop stress of a thin tube, 2 σ t / D. So the wider, the weaker. */
    public double rating(double bore) {
        return 2 * stress * wall(bore) / bore;
    }

    /** The metal in a metre of it (kg): its wall's ring by its density. */
    public double kilograms(double bore) {
        double t = wall(bore);
        return Math.PI * (bore + t) * t * density;
    }

    /** What a block of it costs: so many of its metal for so many pipes (a log bores one; thin tube comes several to the ingot, eight at most). */
    public int[] made(double bore) {
        if (this == WOOD) return new int[]{1, 1};
        double kg = kilograms(bore);
        if (kg >= INGOT) return new int[]{(int) Math.round(kg / INGOT), 1};
        return new int[]{1, (int) Math.max(1, Math.min(8, Math.round(INGOT / kg)))};
    }

    /** A pipe's block, by its bore (mm). The three there were before keep their names. */
    public String id(int mm) {
        if (this == WROUGHT_IRON && mm == 25) return "pipe_small";
        if (this == WROUGHT_IRON && mm == 50) return "pipe_medium";
        if (this == CAST_IRON && mm == 100) return "pipe_large";
        return stem + "_" + mm;
    }

    /** One pipe: its material, its bore (mm) and its block's name. */
    public record Size(PipeMaterial material, int mm, String id) {
        public double bore() {
            return mm / 1000.0;
        }
    }

    /** Every pipe there is, a material's together, narrowest first. */
    public static List<Size> sizes() {
        List<Size> out = new ArrayList<>();
        for (PipeMaterial m : values()) for (int mm : m.bores) out.add(new Size(m, mm, m.id(mm)));
        return out;
    }

    /** Every pipe's block as the Workbench and the research web name it ("concord:..."). */
    public static List<String> blocks() {
        List<String> out = new ArrayList<>();
        for (Size s : sizes()) out.add("concord:" + s.id());
        return out;
    }
}
