package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.Heat;
import dev.concord.heat.HeatBody;
import dev.concord.heat.Readings;
import dev.concord.settlement.Fuels;
import dev.concord.settlement.Planting;
import dev.concord.sim.flows.Fuel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A firebox (slice 2): fuel goes on its grate an item at a time and burns as fast as air reaches it,
 * heating the firebox's own mass; Heat carries that into whatever touches it and into the room. The
 * exhaust goes into the room until there are flues. Ash builds up on the grate and chokes the air
 * until it's raked (a shovel, or a workshop's worker) into the ash slot. Volatile fuels kindle from
 * cold; the rest need the fire hot (start anthracite on wood). Numbers are placeholders.
 * <p>
 * Fireboxes side by side in a layer are one grate (Grates): its lead keeps the bed of fuel, the ash,
 * the fuel and ash slots and whether it's lit, and each block burns its share of the bed with the
 * air it gets, heating what it touches; a flue off any of them draws for the whole grate.
 */
public class FireboxBlockEntity extends MachineBlockEntity implements dev.concord.heat.FlueFire, dev.concord.structure.Machine {
    public static final int FUEL = 0, ASH = 1;
    /**
     * Hot inside, cooler outside: the fire and its lining's inner face (J/K), and the brick shell
     * (J/K), joined through the lining (W/K); only the shell loses heat to the room, by convection and
     * radiation off its open faces (Heat). Lighter than a real ~100 kg box, which would take over an
     * hour to come up to heat. Its grate is a square metre (the owner's call, 2026-12-06), burning as one
     * did: see heat.md's "where the numbers sit".
     */
    private static final double CAPACITY = 1.5e4, SHELL = 3e4, LINING = 40;
    /**
     * What it's made of, and the most it takes (°C); past it, it cracks, whole to broken in a minute.
     * Firebrick, softened from its real 1500 or so to what a fire here can reach: one burning as fast as
     * it can runs towards what its gas carries off (coal about 1390 °C in a temperate biome, planks
     * 1370, anthracite 1430), and only a coal fire drawn or blown very hard gets past 1300.
     */
    public static final String MATERIAL = "firebrick";
    public static final double MAX_C = 1300, CRACK_SECONDS = 60, BRICK_MENDS = 0.25;
    /**
     * What an open grate's push is worth (Pa): a blower without a flue adds air as the root of 1 + its
     * push over it. The pressure AIR takes through the grate's loss (FlueGraph), so blowing an open grate
     * gives what the same grate passes in a flue network.
     */
    private static final double OPEN_PA = dev.concord.sim.flows.FlueGraph.GRATE_LOSS * 0.5 * 1.2
            * Math.pow(0.06 / (1.2 * Math.PI * dev.concord.sim.flows.FlueGraph.GRATE_BORE * dev.concord.sim.flows.FlueGraph.GRATE_BORE / 4), 2);
    /**
     * Air an open grate draws by itself (kg/s; half over what the burning takes, Fuel.EXCESS_AIR): about
     * 15 kg of coal an hour, a fifth of what a good chimney draws through it.
     */
    public static final double AIR = 0.06;
    /** With a flue, the least air a fire gets: from the room, its smoke going back out the same way. */
    private static final double START = 0.3;
    /**
     * Ash on a block's square metre of grate that chokes it (kg; at most 90% choked: a quarter of it
     * after some 1.5 hours of coal under a good chimney, half a day bare), and an ash item (kg).
     */
    private static final double GRATE = 25, ASH_ITEM = 0.5, LOAD_BELOW = 0.05;
    /** Fuel it keeps on hand for workers to top up (items). */
    private static final int STOCK = 16;

    private double temperature = Double.NaN, onGrate, grateAsh, burning;
    private String fuel = "";
    private boolean lit;
    /** Seconds its grate stays too wet to light (a boiler's fusible plug let its steam onto it). */
    private int doused;
    private Fuel.Burn pending = Fuel.Burn.NONE;
    private final Readings readings = new Readings(3);
    /**
     * With a flue (Flues sets these each second): the air its draught draws (kg/s), the draught (Pa), the flue gas over it (K),
     * and what heating the gas that leaves by the flue takes (W/K above the outside air). NaN: no flue.
     */
    private double flueAir = Double.NaN, draught, flueT, flueLoss;
    /** How sound it is, 1 whole to 0 broken. */
    private double integrity = 1;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int i) {
            return switch (i) {
                case 0 -> (int) Math.round(1000 * Math.min(1, Math.max(0, (temperature() - 373.15) / 1000)));
                case 1 -> (int) Math.round(temperature() - 273.15);
                case 2 -> (int) Math.min(Integer.MAX_VALUE, Math.round(grateBurning() * 3.6e6)); // g/h
                case 3 -> (int) Math.round(grateAir() * 1e4); // 0.1 g/s
                case 4 -> (int) Math.round(choke() * 100);
                case 5 -> heated();
                case 6 -> { // burning, too cold to light, or out
                    FireboxBlockEntity l = lead();
                    yield l.lit ? 1 : l.onGrate > 0 || !l.stack(FUEL).isEmpty() ? 2 : 0;
                }
                case 8 -> flued() ? (int) Math.round(draught()) : -1000;
                case 9 -> flued() ? (int) Math.round(flueT() - 273.15) : -1000;
                case 10 -> (int) Math.round(integrity * 100);
                case 11 -> (int) MAX_C;
                case 7 -> {
                    int d = heated();
                    yield d < 0 || level == null || !(level.getBlockEntity(worldPosition.relative(net.minecraft.core.Direction.values()[d])) instanceof HeatBody b)
                            ? -1000 : (int) Math.round(b.temperature() - 273.15);
                }
                default -> 0;
            };
        }

        @Override
        public void set(int i, int value) {
        }

        @Override
        public int getCount() {
            return 12;
        }
    };

    public FireboxBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.FIREBOX_ENTITY.get(), pos, state, 2);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            Grates.changed(level);
            Heat.add(level, worldPosition);
            dev.concord.heat.Flues.changed(level, worldPosition); // its flue is found again, not left to the half-minute rebuild
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) {
            Heat.remove(level, worldPosition);
            Grates.changed(level);
        }
    }

    // ---- its grate ----

    /** Its grate: itself and the fireboxes beside it in its layer, lead first. */
    public java.util.List<FireboxBlockEntity> grate() {
        return Grates.of(this);
    }

    /** The firebox that keeps what its grate holds. */
    public FireboxBlockEntity lead() {
        return grate().get(0);
    }

    /** How many fireboxes its grate is (m² of grate). */
    public int blocks() {
        return grate().size();
    }

    /** What its whole grate burns (kg/s). */
    public double grateBurning() {
        double sum = 0;
        for (FireboxBlockEntity m : grate()) sum += m.burning;
        return sum;
    }

    /** The air through its whole grate (kg/s). */
    public double grateAir() {
        double sum = 0;
        for (FireboxBlockEntity m : grate()) sum += m.air();
        return sum;
    }

    /** What a joined firebox kept of its own goes to the lead: its slots, its bed and its ash. */
    private void handOver(FireboxBlockEntity lead) {
        boolean moved = false;
        for (int slot : new int[]{FUEL, ASH}) {
            ItemStack s = stack(slot);
            if (s.isEmpty()) continue;
            int went = lead.put(slot, s);
            if (went > 0) {
                take(slot, went);
                moved = true;
            }
        }
        if (onGrate > 0 && (lead.onGrate <= 0 || lead.fuel.equals(fuel))) {
            if (lead.onGrate <= 0) lead.fuel = fuel;
            lead.onGrate += onGrate;
            onGrate = 0;
            moved = true;
        }
        if (grateAsh > 0) {
            lead.grateAsh += grateAsh;
            grateAsh = 0;
            moved = true;
        }
        if (moved) {
            lead.setChanged();
            setChanged();
        }
    }

    // ---- heat ----

    @Override
    public double temperature() {
        if (Double.isNaN(temperature) && level != null) temperature = Heat.ambient(level, worldPosition);
        return Double.isNaN(temperature) ? 288.15 : temperature;
    }

    @Override
    public void temperature(double kelvin) {
        temperature = kelvin;
    }

    @Override
    public double capacity() {
        return CAPACITY;
    }

    /**
     * Its exhaust goes into the room, but for what its grate's flue takes (its walls lose through its
     * shell): the air with the fuel burnt in it, at flue gas's heat.
     */
    @Override
    public double loss() {
        Fuel f = lead().spec();
        double perAir = 1 + 1 / ((f != null ? f.airPerKg() : 10) * (1 + Fuel.EXCESS_AIR)); // gas a kg of air makes
        return (air() - (flued() ? flueShare() : 0)) * perAir * dev.concord.sim.flows.Fluid.FLUE.specificHeat();
    }

    private double shellT = Double.NaN;

    private final Shell shell = new Shell() {
        @Override
        public double capacity() {
            return SHELL;
        }

        @Override
        public double temperature() {
            if (Double.isNaN(shellT)) shellT = FireboxBlockEntity.this.temperature();
            return shellT;
        }

        @Override
        public void temperature(double kelvin) {
            shellT = kelvin;
        }

        @Override
        public double lining() {
            return LINING;
        }

        /** Its faces not against a full block, a square metre each. */
        @Override
        public double surface() {
            if (level == null) return 4;
            int open = 0;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                var q = worldPosition.relative(d);
                if (!level.getBlockState(q).isCollisionShapeFullBlock(level, q)) open++;
            }
            return open;
        }
    };

    @Override
    public Shell shell() {
        return shell;
    }

    /** Its outside's temperature (K). */
    public double shellTemperature() {
        return shell.temperature();
    }

    /**
     * Up its flue, the exhaust carries heat off to the outside air: all the gas its fire heats (the
     * grate's air, what its door's gaps let in, the burnt fuel), as Flues counted it.
     */
    @Override
    public double exhaust() {
        if (!flued()) return 0;
        double sum = 0;
        for (FireboxBlockEntity m : grate()) if (m.ownFlue()) sum += m.flueLoss;
        return sum / blocks();
    }

    /** What an open grate draws by itself (kg/s), choked as it is, and with a blower blowing more. */
    private double natural() {
        return AIR * (1 - choke()) * Math.sqrt(1 + (flued() ? 0 : blown()) / OPEN_PA);
    }

    /** What a blower at its mouth pushes now (Pa). */
    public double blown() {
        if (level == null) return 0;
        BlockState s = getBlockState();
        if (!s.hasProperty(FireboxBlock.FACING)) return 0;
        var at = worldPosition.relative(s.getValue(FireboxBlock.FACING));
        return level.getBlockEntity(at) instanceof BlowerBlockEntity b && b.firebox() == this ? b.pascals() : 0;
    }

    /** Steam from a melted fusible plug puts it out, and its grate is too wet to light for a while. */
    public void douse() {
        FireboxBlockEntity l = lead();
        l.lit = false;
        l.doused = 300;
        l.setChanged();
        for (FireboxBlockEntity m : grate()) m.showLit(false);
    }

    /** Its grate's alight. */
    public boolean lit() {
        return lead().lit;
    }

    public double integrity() {
        return integrity;
    }

    /** Mends it with so many bricks (a quarter each, as far as it's cracked); how many it took. */
    public int mend(int bricks) {
        int used = Math.min(bricks, (int) Math.ceil((1 - integrity) / BRICK_MENDS - 1e-9));
        if (used <= 0) return 0;
        integrity = Math.min(1, integrity + used * BRICK_MENDS);
        setChanged();
        return used;
    }

    /** What it heats: the first heated body touching it, or null. */
    public HeatBody heatedBody() {
        int d = heated();
        return d < 0 || level == null ? null : level.getBlockEntity(worldPosition.relative(net.minecraft.core.Direction.values()[d])) instanceof HeatBody b ? b : null;
    }

    /**
     * The share of its exhaust that comes out into the room: all of it without a flue; with one, as
     * far as the flue draws less than the fire's own pull (a cold chimney smokes the room until it
     * warms).
     */
    public double spill() {
        if (!flued()) return 1;
        double a = air();
        return a <= 0 ? 0 : Math.max(0, a - flueShare()) / a;
    }

    /** A flue joins it itself. */
    public boolean ownFlue() {
        return !Double.isNaN(flueAir);
    }

    /** A flue joins its grate: this firebox or another. */
    public boolean flued() {
        for (FireboxBlockEntity m : grate()) if (m.ownFlue()) return true;
        return false;
    }

    /** Its share of the air its grate's flues draw (kg/s): spread over the grate, as one fire's. */
    private double flueShare() {
        double sum = 0;
        for (FireboxBlockEntity m : grate()) if (m.ownFlue()) sum += m.flueAir;
        return sum / blocks();
    }

    /** The first of its grate's fireboxes a flue joins (itself first), or null. */
    private FireboxBlockEntity fluedOne() {
        if (ownFlue()) return this;
        for (FireboxBlockEntity m : grate()) if (m.ownFlue()) return m;
        return null;
    }

    /** For a flue joining it: the smoke of the whole grate its flues take, its share of it (kg of fuel a second). */
    public double flueFuel() {
        int flued = 0;
        double sum = 0;
        for (FireboxBlockEntity m : grate()) {
            if (m.ownFlue()) flued++;
            sum += m.burning * (1 - m.spill());
        }
        return sum / Math.max(1, flued);
    }

    /** For a flue joining it: the grate it draws through (m², its share of the grate's). */
    public double flueGrate() {
        int flued = 0;
        for (FireboxBlockEntity m : grate()) if (m.ownFlue()) flued++;
        return (double) blocks() / Math.max(1, flued);
    }

    /** Its share of its grate, choked by its ash (a loss coefficient goes as the opening's area squared). */
    @Override
    public double inletLoss() {
        double open = Math.max(0.1, 1 - choke()) * flueGrate();
        return dev.concord.sim.flows.FlueGraph.GRATE_LOSS / (open * open);
    }

    @Override
    public double inletBlown() {
        return grateBlown();
    }

    /**
     * For a flue joining it: the push of the blowers at its grate's mouths (Pa), spread over the grate
     * (a mouth with none is open to the room at nothing): blowers on any of its doors help.
     */
    public double grateBlown() {
        double sum = 0;
        for (FireboxBlockEntity m : grate()) sum += m.blown();
        return sum / blocks();
    }

    /** The flue gas over its grate (K). */
    public double flueT() {
        FireboxBlockEntity f = fluedOne();
        return f == null ? Double.NaN : f.flueT;
    }

    /**
     * Flues' reading for the second to come: the air through the grate (kg/s), the draught (Pa), the flue gas's
     * temperature (K), and what heating its gas takes (W/K above the outside air).
     */
    @Override
    public void flue(double air, double pascals, double kelvin, double exhaust) {
        flueAir = Math.max(0, air);
        draught = pascals;
        flueT = kelvin;
        flueLoss = Math.max(0, exhaust);
    }

    @Override
    public void noFlue() {
        flueAir = Double.NaN;
    }

    public double draught() {
        FireboxBlockEntity f = fluedOne();
        return f == null ? Double.NaN : f.draught;
    }

    /** Fuel burnt over the last second (kg/s). */
    public double burning() {
        return burning;
    }

    @Override
    public boolean fire() {
        return true;
    }

    public double choke() {
        return Math.min(0.9, lead().grateAsh / (GRATE * blocks()));
    }

    /** Air reaching its fire (kg/s): its share of what its grate's flue draws (the grate's choke is in that), else what an open grate draws by itself. */
    public double air() {
        return flued() ? Math.max(flueShare(), START * natural()) : natural();
    }

    private Fuel spec() {
        return fuel.isEmpty() ? null : Fuels.spec(Planting.item(fuel));
    }

    /** Out, with fuel on its grate (or, with none there, in its slot) that won't catch from cold: it wants kindling under it. */
    public boolean wantsKindling() {
        FireboxBlockEntity lead = lead();
        if (lead.lit) return false;
        Fuel f = lead.onGrate > 0 ? lead.spec() : null;
        if (f == null) {
            ItemStack in = lead.stack(FUEL);
            if (in.isEmpty()) return false;
            f = Fuels.spec(in.getItem());
        }
        return f != null && !f.kindles();
    }

    /** Kindling laid on its grate under what's there (out only): the bed burns as it until it's caught. True if it took it. */
    public boolean kindle(ItemStack kindling) {
        FireboxBlockEntity lead = lead();
        Fuel f = kindling.isEmpty() ? null : Fuels.spec(kindling.getItem());
        if (lead.lit || f == null || !f.kindles()) return false;
        lead.fuel = Planting.id(kindling.getItem());
        lead.onGrate += f.mass() * kindling.getCount();
        lead.setChanged();
        return true;
    }

    @Override
    public double heatIn() {
        java.util.List<FireboxBlockEntity> grate = grate();
        FireboxBlockEntity lead = grate.get(0);
        if (lead != this) handOver(lead);
        lead.load();
        Fuel f = lead.spec();
        if (lead == this) {
            // The grate lights when any of it's hot enough, and goes out when all of it's cooled well below.
            if (f == null || onGrate <= 0) {
                lit = false;
            } else if (doused > 0) {
                doused--;
                lit = false;
            } else {
                boolean hot = f.kindles(), cold = true;
                for (FireboxBlockEntity m : grate) {
                    double t = m.temperature() - 273.15;
                    if (t >= f.ignitionC()) hot = true;
                    if (t >= f.ignitionC() - 100) cold = false;
                }
                if (hot) lit = true;
                else if (cold) lit = false;
            }
        }
        pending = lead.lit && f != null ? f.burn(lead.onGrate / grate.size(), air(), 1) : Fuel.Burn.NONE;
        return pending.heat();
    }

    /** Puts the next item on the grate when what's there has nearly burnt. */
    private void load() {
        if (onGrate >= LOAD_BELOW * blocks() || stack(FUEL).isEmpty()) return;
        ItemStack next = take(FUEL, 1);
        Fuel f = Fuels.spec(next.getItem());
        if (f == null) return;
        fuel = Planting.id(next.getItem());
        onGrate += f.mass();
        if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, dev.concord.settlement.Workshops.FUEL, true, 1);
    }

    @Override
    public void heated(double seconds) {
        FireboxBlockEntity lead = lead();
        lead.onGrate = Math.max(0, lead.onGrate - pending.burnt());
        lead.grateAsh += pending.ash();
        burning = pending.burnt() / seconds;
        if (lead.onGrate <= 0 && lead.stack(FUEL).isEmpty()) lead.lit = false;
        if (lead != this) lead.setChanged();
        // Past what it's made for, it cracks; at nothing left it falls apart, dropping what it held.
        if (temperature() - 273.15 > MAX_C && level != null && !level.isClientSide) {
            boolean was = integrity >= 0.999;
            integrity = Math.max(0, integrity - seconds / CRACK_SECONDS);
            if (was) say("concord.firebox.cracking");
            if (integrity <= 0) {
                say("concord.firebox.broke");
                level.destroyBlock(worldPosition, false);
                return;
            }
        }
        showLit(lead.lit);
        if (level != null) readings.add(level.getGameTime() / 1000.0, temperature() - 273.15, grateBurning() * 3600, flued() ? draught() : 0);
        sync();
        setChanged();
    }

    /** Tells players nearby. */
    private void say(String key) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl)) return;
        for (var p : sl.players()) {
            if (p.blockPosition().closerThan(worldPosition, 24)) p.displayClientMessage(net.minecraft.network.chat.Component.translatable(key), true);
        }
    }

    /** Shows it lit or not, and its sides joined as the fireboxes beside it are (a world from before joining catches up here). */
    private void showLit(boolean on) {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(FireboxBlock.LIT)) return;
        BlockState now = FireboxBlock.joined(level, worldPosition, state.setValue(FireboxBlock.LIT, on));
        if (now != state) level.setBlock(worldPosition, now, 3);
    }

    /** What it heats: the direction of the first heated body touching it (0–5), or −1. */
    private int heated() {
        if (level == null) return -1;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (level.getBlockEntity(worldPosition.relative(d)) instanceof HeatBody b && !b.fire()) return d.ordinal();
        }
        return -1;
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    /** The temperature clients last heard (K): a block update is sent when it moves a degree. */
    private double synced = Double.NaN;

    private void sync() {
        if (level == null || level.isClientSide) return;
        double t = temperature();
        if (!Double.isNaN(synced) && Math.abs(t - synced) < 1) return;
        synced = t;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    /** All a client needs of it outside its screen: how hot it is (the thermometer reads it). */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("temperature", temperature());
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket pkt,
                             HolderLookup.Provider registries) {
        handleUpdateTag(pkt.getTag(), registries);
    }

    /** Rakes so much ash (kg) off the grate into the ash slot, as far as it has room; how much went. */
    public double rake(double kg) {
        if (lead() != this) return lead().rake(kg);
        int items = (int) Math.min(Math.floor(Math.min(kg, grateAsh) / ASH_ITEM), room(ASH, new ItemStack(ConcordRegistry.ASH.get())));
        if (items <= 0) return 0;
        put(ASH, new ItemStack(ConcordRegistry.ASH.get(), items));
        grateAsh -= items * ASH_ITEM;
        if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, "concord:ash", false, items);
        setChanged();
        return items * ASH_ITEM;
    }

    public double grateAsh() {
        return lead().grateAsh;
    }

    // ---- as a workshop machine: the grate, through its lead ----

    @Override
    public java.util.Map<String, Integer> holds() {
        if (lead() != this) return lead().holds();
        java.util.Map<String, Integer> out = new java.util.HashMap<>();
        if (!stack(FUEL).isEmpty()) out.put(Planting.id(stack(FUEL).getItem()), count(FUEL));
        if (!stack(ASH).isEmpty()) out.put("concord:ash", count(ASH));
        return out;
    }

    @Override
    public int room(String item) {
        if (lead() != this) return lead().room(item);
        var it = Planting.item(item);
        if (Fuels.spec(it) == null) return 0;
        return Math.min(room(FUEL, new ItemStack(it)), Math.max(0, Math.min(HOLDS, STOCK * blocks()) - count(FUEL)));
    }

    @Override
    public int put(ItemStack stack) {
        if (lead() != this) return lead().put(stack);
        return Fuels.spec(stack.getItem()) == null ? 0 : put(FUEL, stack);
    }

    @Override
    public ItemStack take(String item, int n) {
        if (lead() != this) return lead().take(item, n);
        return item.equals("concord:ash") ? take(ASH, n) : ItemStack.EMPTY;
    }

    @Override
    public int size() {
        return HOLDS;
    }

    /** Raking is its hand work: wanted once the grate's a quarter choked. */
    @Override
    public boolean hand() {
        return choke() >= 0.25;
    }

    @Override
    public boolean ready() {
        if (lead() != this) return lead().ready();
        return hand() && room(ASH, new ItemStack(ConcordRegistry.ASH.get())) > 0;
    }

    /** A kg raked for every 40 ticks of work. */
    @Override
    public void work(double ticks, String who) {
        rake(ticks / 40);
    }

    /** What its grate burns a second (kg/s): now, or as it would draw if it were lit. */
    @Override
    public double drive() {
        FireboxBlockEntity l = lead();
        Fuel f = l.spec();
        return l.lit ? grateBurning() : grateAir() / ((f != null ? f.airPerKg() : 10) * (1 + Fuel.EXCESS_AIR));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!Double.isNaN(temperature)) tag.putDouble("temperature", temperature);
        tag.putDouble("grate", onGrate);
        tag.putDouble("ash", grateAsh);
        tag.putString("fuel", fuel);
        tag.putBoolean("lit", lit);
        tag.putDouble("integrity", integrity);
        if (!Double.isNaN(shellT)) tag.putDouble("shell", shellT);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        onGrate = tag.getDouble("grate");
        grateAsh = tag.getDouble("ash");
        fuel = tag.getString("fuel");
        lit = tag.getBoolean("lit");
        integrity = tag.contains("integrity") ? tag.getDouble("integrity") : 1;
        if (tag.contains("shell")) shellT = tag.getDouble("shell");
    }
}
