package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.network.StockpileViewPayload;
import dev.concord.network.WorkbenchViewPayload;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The Workbench's menu: settlement blocks made from the stockpiles once their tech is researched.
 * Costs are the materials a block is made of; nothing for labour (the player builds it).
 */
public final class Construction {
    /** One material: an item ("minecraft:composter") or any item in a tag ("#minecraft:planks"). */
    public record Cost(String what, int count) {
        boolean matches(ItemStack stack) {
            if (what.startsWith("#")) {
                return stack.is(TagKey.create(Registries.ITEM, ResourceLocation.parse(what.substring(1))));
            }
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(what);
        }

        /** What to call it: the item's name, or "any …" for a tag. */
        String label() {
            if (what.startsWith("#")) return "concord.tag." + what.substring(1).replace(':', '.').replace('/', '.');
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(what));
            return item.getDescriptionId();
        }
    }

    /** What the Workbench makes: so many of a block or item (parts come several at a time) from its materials. */
    public record Recipe(String block, int count, List<Cost> costs) {
        public Recipe(String block, List<Cost> costs) {
            this(block, 1, costs);
        }
    }

    public static final List<Recipe> RECIPES = withPipes(List.of(
            new Recipe("concord:house", List.of(new Cost("#minecraft:planks", 7), new Cost("#minecraft:wooden_doors", 1),
                    new Cost("#minecraft:beds", 1))),
            new Recipe("concord:farm", List.of(new Cost("#minecraft:planks", 7), new Cost("#minecraft:hoes", 1),
                    new Cost("minecraft:composter", 1))),
            new Recipe("concord:forester_lodge", List.of(new Cost("#minecraft:logs", 6), new Cost("#minecraft:axes", 1),
                    new Cost("minecraft:oak_sapling", 4))),
            new Recipe("concord:pen", List.of(new Cost("#minecraft:planks", 4), new Cost("#minecraft:wooden_fences", 4),
                    new Cost("minecraft:hay_block", 1))),
            new Recipe("concord:clamp_stake", List.of(new Cost("#minecraft:logs", 2), new Cost("#minecraft:shovels", 1))),
            new Recipe("concord:kiln_crown", List.of(new Cost("minecraft:bricks", 6), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:kiln_vent", List.of(new Cost("minecraft:bricks", 1), new Cost("minecraft:iron_nugget", 3))),
            new Recipe("concord:shaft_furnace", List.of(new Cost("minecraft:bricks", 4), new Cost("minecraft:clay_ball", 4))),
            new Recipe("concord:tuyere", List.of(new Cost("minecraft:bricks", 1), new Cost("minecraft:clay_ball", 2))),
            new Recipe("concord:beehive_oven", List.of(new Cost("concord:firebricks", 8), new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:beehive_door", List.of(new Cost("concord:firebricks", 2), new Cost("minecraft:iron_ingot", 3))),
            new Recipe("concord:granary", List.of(new Cost("#minecraft:planks", 6), new Cost("minecraft:barrel", 2),
                    new Cost("minecraft:hay_block", 1))),
            new Recipe("concord:workshop", List.of(new Cost("#minecraft:planks", 7), new Cost("minecraft:bricks", 4))),
            new Recipe("concord:market", List.of(new Cost("#minecraft:planks", 6), new Cost("#minecraft:wool", 2), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:market_counter", List.of(new Cost("#minecraft:planks", 5), new Cost("#minecraft:logs", 1), new Cost("#minecraft:wool", 1))),
            new Recipe("concord:quern", List.of(new Cost("minecraft:cobblestone", 4), new Cost("minecraft:stick", 2))),
            new Recipe("concord:kneading_trough", List.of(new Cost("#minecraft:planks", 5), new Cost("#minecraft:logs", 1))),
            new Recipe("concord:oven", List.of(new Cost("minecraft:bricks", 4), new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:forge", List.of(new Cost("minecraft:bricks", 6), new Cost("minecraft:clay_ball", 4))),
            new Recipe("concord:smiths_anvil", List.of(new Cost("minecraft:iron_ingot", 4), new Cost("#minecraft:logs", 1))),
            new Recipe("concord:coining_bench", List.of(new Cost("#minecraft:logs", 2), new Cost("minecraft:iron_ingot", 3))),
            new Recipe("concord:tailors_bench", List.of(new Cost("#minecraft:planks", 5), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:firebox", List.of(new Cost("minecraft:bricks", 6), new Cost("minecraft:furnace", 1),
                    new Cost("minecraft:iron_bars", 2))),
            new Recipe("concord:mine", List.of(new Cost("#minecraft:logs", 4), new Cost("minecraft:ladder", 8),
                    new Cost("minecraft:stone_pickaxe", 1))),
            new Recipe("concord:stamp_battery", List.of(new Cost("#minecraft:logs", 4), new Cost("minecraft:iron_ingot", 6),
                    new Cost("minecraft:cobblestone", 8))),
            new Recipe("concord:washing_table", List.of(new Cost("#minecraft:planks", 6), new Cost("#minecraft:logs", 2), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:solar_still", List.of(new Cost("minecraft:glass", 3), new Cost("#minecraft:planks", 4), new Cost("minecraft:clay_ball", 2))),
            new Recipe("concord:thermometer", List.of(new Cost("minecraft:glass_pane", 1), new Cost("minecraft:copper_ingot", 1),
                    new Cost("minecraft:redstone", 1))),
            new Recipe("concord:pressure_gauge", List.of(new Cost("minecraft:copper_ingot", 2), new Cost("minecraft:glass_pane", 1))),
            new Recipe("concord:flue_small", List.of(new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:flue_medium", List.of(new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:flue_large", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:flue_port", List.of(new Cost("minecraft:bricks", 2))),
            new Recipe("concord:blower", List.of(new Cost("#minecraft:planks", 4), new Cost("minecraft:leather", 3), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:pipe_reducer", 2, List.of(new Cost("concord:wrought_iron", 1))),
            // Stand-ins until the works that make them exist (a blast furnace, puddling, lead smelting).
            new Recipe("concord:pig_iron", List.of(new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:lead_ingot", List.of(new Cost("concord:galena", 2))),
            new Recipe("concord:pipe_port", List.of(new Cost("minecraft:stone", 2), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:tank", List.of(new Cost("#minecraft:planks", 6), new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:intake", List.of(new Cost("minecraft:iron_bars", 2), new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:check_valve", List.of(new Cost("minecraft:iron_ingot", 3), new Cost("minecraft:leather", 1))),
            new Recipe("concord:barrel", 2, List.of(new Cost("#minecraft:planks", 12), new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:barrel_stand", 1, List.of(new Cost("#minecraft:planks", 4), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:stop_valve", List.of(new Cost("minecraft:iron_ingot", 3), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:pump", List.of(new Cost("minecraft:iron_ingot", 6), new Cost("minecraft:leather", 2), new Cost("minecraft:piston", 1))),
            // Steam: wrought-iron plate, brass fittings (copper stands in for brass).
            new Recipe("concord:boiler", List.of(new Cost("minecraft:iron_ingot", 6), new Cost("minecraft:copper_ingot", 2),
                    new Cost("minecraft:glass_pane", 1))),
            new Recipe("concord:boiler_shell", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:boiler_feed", List.of(new Cost("minecraft:iron_ingot", 4), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:steam_valve", List.of(new Cost("minecraft:iron_ingot", 4), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:blowdown_valve", List.of(new Cost("minecraft:iron_ingot", 4), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:safety_valve", List.of(new Cost("minecraft:iron_ingot", 5), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:fusible_plug", List.of(new Cost("minecraft:copper_ingot", 1))),
            // Engines: cast iron (iron stands in), brass fittings, a wooden-lagged cylinder.
            new Recipe("concord:engine_bed", List.of(new Cost("minecraft:iron_ingot", 8))),
            new Recipe("concord:small_cylinder", List.of(new Cost("minecraft:iron_ingot", 6), new Cost("minecraft:copper_ingot", 2),
                    new Cost("#minecraft:planks", 2))),
            new Recipe("concord:large_cylinder", List.of(new Cost("minecraft:iron_ingot", 10), new Cost("minecraft:copper_ingot", 3),
                    new Cost("#minecraft:planks", 3))),
            new Recipe("concord:crosshead_guide", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:governor", List.of(new Cost("minecraft:iron_ingot", 2), new Cost("minecraft:copper_ingot", 3))),
            new Recipe("concord:flywheel", List.of(new Cost("minecraft:iron_ingot", 16))),
            // Condensing: an iron shell round brass tubes (copper stands in), a cast cover, a tank, a small trap.
            new Recipe("concord:condenser", List.of(new Cost("minecraft:iron_ingot", 6), new Cost("minecraft:copper_ingot", 6))),
            new Recipe("concord:condenser_water_box", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:hotwell", List.of(new Cost("minecraft:iron_ingot", 5))),
            new Recipe("concord:steam_trap", List.of(new Cost("minecraft:iron_ingot", 2), new Cost("minecraft:copper_ingot", 1))),
            new Recipe("concord:gas_outlet", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:tar_tap", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:offtake", List.of(new Cost("concord:firebricks", 2), new Cost("minecraft:iron_ingot", 3))),
            new Recipe("concord:heating_wall", List.of(new Cost("concord:firebricks", 4), new Cost("minecraft:iron_ingot", 2))),
            new Recipe("concord:gas_burner", List.of(new Cost("concord:firebricks", 2), new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:gasholder", List.of(new Cost("minecraft:iron_ingot", 4))),
            // Tar distilling: a cast-iron pot and receivers, a copper worm in a wooden tub, a brick bay.
            new Recipe("concord:tar_still", List.of(new Cost("minecraft:iron_ingot", 10), new Cost("minecraft:copper_ingot", 2))),
            new Recipe("concord:still_worm", List.of(new Cost("minecraft:copper_ingot", 6), new Cost("#minecraft:planks", 6))),
            new Recipe("concord:still_receiver", List.of(new Cost("minecraft:iron_ingot", 4))),
            new Recipe("concord:pitch_bay", List.of(new Cost("minecraft:brick", 8), new Cost("minecraft:iron_ingot", 1))),
            new Recipe("concord:channel", List.of(new Cost("minecraft:brick", 2), new Cost("minecraft:clay_ball", 1))),
            new Recipe("concord:soil_probe", List.of(new Cost("minecraft:iron_ingot", 1), new Cost("minecraft:copper_ingot", 1),
                    new Cost("minecraft:glass_pane", 1))),
            new Recipe("concord:well", List.of(new Cost("minecraft:cobblestone", 8), new Cost("#minecraft:planks", 2))),
            new Recipe("concord:prospectors_pick", List.of(new Cost("minecraft:stick", 2), new Cost("minecraft:flint", 2),
                    new Cost("minecraft:cobblestone", 1))),
            // Kinetic parts, from what they're made of (a cog's shaft as half a log).
            new Recipe("concord:shaft", 4, List.of(new Cost("#minecraft:logs", 2))),
            new Recipe("concord:cogwheel", List.of(new Cost("#minecraft:planks", 4), new Cost("#minecraft:logs", 1))),
            new Recipe("concord:large_cogwheel", List.of(new Cost("#minecraft:planks", 12), new Cost("#minecraft:logs", 1))),
            new Recipe("concord:water_wheel", List.of(new Cost("#minecraft:logs", 3))),
            new Recipe("concord:paddle", 2, List.of(new Cost("#minecraft:planks", 2), new Cost("minecraft:stick", 1))),
            new Recipe("concord:wall_bearing", 2, List.of(new Cost("minecraft:stone_bricks", 6), new Cost("minecraft:iron_nugget", 2),
                    new Cost("#minecraft:logs", 1))),
            new Recipe("concord:tachometer", List.of(new Cost("minecraft:iron_ingot", 3), new Cost("#minecraft:planks", 4),
                    new Cost("minecraft:stick", 1))),
            new Recipe("concord:windmill", List.of(new Cost("#minecraft:planks", 8), new Cost("#minecraft:logs", 3))),
            new Recipe("concord:sail", 2, List.of(new Cost("minecraft:stick", 2), new Cost("#minecraft:wool", 2))),
            new Recipe("concord:fantail", List.of(new Cost("minecraft:stick", 4), new Cost("#minecraft:wool", 4),
                    new Cost("#minecraft:planks", 4), new Cost("#minecraft:logs", 2))),
            new Recipe("concord:baffle", 4, List.of(new Cost("#minecraft:planks", 8), new Cost("minecraft:clay_ball", 1))),
            new Recipe("concord:rope_pulley", List.of(new Cost("#minecraft:planks", 6), new Cost("#minecraft:logs", 1))),
            new Recipe("concord:drive_rope", List.of(new Cost("minecraft:string", 12))),
            new Recipe("concord:take_up", List.of(new Cost("minecraft:iron_ingot", 3), new Cost("#minecraft:planks", 2))),
            new Recipe("concord:gearbox", List.of(new Cost("#minecraft:planks", 12), new Cost("#minecraft:logs", 2))),
            new Recipe("concord:step_up_gearbox", List.of(new Cost("#minecraft:planks", 14), new Cost("#minecraft:logs", 2))),
            new Recipe("concord:large_rope_pulley", List.of(new Cost("#minecraft:planks", 14), new Cost("#minecraft:logs", 2))),
            // Joinery: dark oak bodies and shafts, cherry (a fruitwood) teeth, iron hoops and straps.
            new Recipe("concord:joinery_shaft", 4, List.of(new Cost("minecraft:dark_oak_log", 2), new Cost("minecraft:iron_nugget", 4))),
            new Recipe("concord:joinery_cogwheel", List.of(new Cost("minecraft:dark_oak_planks", 4), new Cost("minecraft:cherry_planks", 2),
                    new Cost("minecraft:iron_nugget", 2))),
            new Recipe("concord:joinery_large_cogwheel", List.of(new Cost("minecraft:dark_oak_planks", 10), new Cost("minecraft:cherry_planks", 6),
                    new Cost("minecraft:iron_nugget", 4))),
            new Recipe("concord:joinery_gearbox", List.of(new Cost("minecraft:dark_oak_planks", 10), new Cost("minecraft:cherry_planks", 4),
                    new Cost("minecraft:dark_oak_log", 2), new Cost("minecraft:iron_nugget", 4))),
            new Recipe("concord:joinery_rope_pulley", List.of(new Cost("minecraft:dark_oak_planks", 6), new Cost("minecraft:dark_oak_log", 1),
                    new Cost("minecraft:iron_nugget", 4))),
            new Recipe("concord:joinery_step_up_gearbox", List.of(new Cost("minecraft:dark_oak_planks", 10), new Cost("minecraft:cherry_planks", 6),
                    new Cost("minecraft:dark_oak_log", 2), new Cost("minecraft:iron_nugget", 4))),
            new Recipe("concord:joinery_large_rope_pulley", List.of(new Cost("minecraft:dark_oak_planks", 14), new Cost("minecraft:dark_oak_log", 2),
                    new Cost("minecraft:iron_nugget", 8))),
            new Recipe("concord:clutch", List.of(new Cost("#minecraft:planks", 10), new Cost("#minecraft:logs", 2),
                    new Cost("minecraft:lever", 1))),
            new Recipe("concord:freewheel", List.of(new Cost("#minecraft:planks", 10), new Cost("#minecraft:logs", 2),
                    new Cost("minecraft:iron_ingot", 1)))));

    /** The Workbench's groups, in the order it lists them: by the system a thing belongs to, instruments with theirs. */
    public static final List<String> GROUPS = List.of("buildings", "machines", "power", "heat", "water", "steam", "metals", "tools");

    /** Every pipe's recipe, by the metal in it (PipeMaterial.made), after the rest. */
    private static List<Recipe> withPipes(List<Recipe> rest) {
        List<Recipe> out = new java.util.ArrayList<>(rest);
        for (var s : dev.concord.sim.flows.PipeMaterial.sizes()) {
            int[] made = s.material().made(s.bore());
            out.add(new Recipe("concord:" + s.id(), made[1], List.of(new Cost(s.material().metal(), made[0]))));
        }
        return List.copyOf(out);
    }

    private static final Map<String, List<String>> IN_GROUP = Map.of(
            "buildings", List.of("concord:house", "concord:farm", "concord:forester_lodge", "concord:pen", "concord:clamp_stake", "concord:kiln_crown", "concord:kiln_vent", "concord:shaft_furnace", "concord:tuyere", "concord:beehive_oven", "concord:beehive_door", "concord:offtake", "concord:heating_wall", "concord:tar_still", "concord:still_worm", "concord:still_receiver", "concord:pitch_bay", "concord:granary", "concord:workshop", "concord:market", "concord:market_counter", "concord:mine"),
            "machines", List.of("concord:quern", "concord:kneading_trough", "concord:oven", "concord:stamp_battery", "concord:washing_table", "concord:forge", "concord:smiths_anvil", "concord:coining_bench", "concord:tailors_bench"),
            "heat", List.of("concord:firebox", "concord:gas_burner", "concord:flue_small", "concord:flue_medium", "concord:flue_large", "concord:flue_port",
                    "concord:blower", "concord:thermometer"),
            "metals", List.of("concord:pig_iron", "concord:lead_ingot"),
            "water", List.of("concord:pipe_port", "concord:tank",
                    "concord:intake", "concord:pump", "concord:check_valve", "concord:stop_valve", "concord:barrel", "concord:barrel_stand", "concord:solar_still", "concord:gasholder", "concord:well", "concord:channel", "concord:pressure_gauge"),
            "steam", List.of("concord:boiler", "concord:boiler_shell", "concord:boiler_feed", "concord:steam_valve", "concord:safety_valve", "concord:blowdown_valve",
                    "concord:fusible_plug", "concord:engine_bed", "concord:small_cylinder", "concord:large_cylinder", "concord:crosshead_guide", "concord:governor", "concord:flywheel",
                    "concord:condenser", "concord:condenser_water_box", "concord:hotwell", "concord:steam_trap", "concord:gas_outlet", "concord:tar_tap"),
            "tools", List.of("concord:prospectors_pick", "concord:soil_probe"));

    /** The group a recipe is listed under: kinetic parts, and anything not named, under power. */
    public static String group(String block) {
        if (block.equals("concord:pipe_reducer") || dev.concord.sim.flows.PipeMaterial.blocks().contains(block)) return "water";
        for (var e : IN_GROUP.entrySet()) if (e.getValue().contains(block)) return e.getKey();
        return "power";
    }

    private Construction() {
    }

    /** Right-clicking a Workbench: checks it's usable and opens its menu. */
    public static void open(ServerPlayer player, ServerLevel level, BlockPos bench) {
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = usable(player, level, data, bench);
        s.ifPresent(st -> PacketDistributor.sendToPlayer(player, view(level, data, st, bench)));
    }

    /** Sends a fresh view to an open Workbench screen, if it's still usable (no messages if not). */
    public static void refresh(ServerPlayer player, ServerLevel level, BlockPos bench) {
        ConcordData data = ConcordData.get(level.getServer());
        if (!(level.getBlockState(bench).getBlock() instanceof dev.concord.block.WorkbenchBlock)) return;
        Optional<Settlement> s = Accessories.hallOf(level, data, bench);
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get()) || !researched(data, s.get(), Techs.WORKBENCH.id())) return;
        PacketDistributor.sendToPlayer(player, view(level, data, s.get(), bench));
    }

    private static Optional<Settlement> usable(ServerPlayer player, ServerLevel level, ConcordData data, BlockPos bench) {
        Optional<Settlement> s = Accessories.hallOf(level, data, bench);
        if (s.isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.accessory.outside_hall",
                    Component.translatable("block.concord.workbench")), true);
            return Optional.empty();
        }
        if (!SettlementService.canBuild(player, data, s.get())) {
            player.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return Optional.empty();
        }
        if (!researched(data, s.get(), Techs.WORKBENCH.id())) {
            player.displayClientMessage(Component.translatable("concord.workbench.not_researched", net.minecraft.network.chat.Component.keybind("key.concord.admin")), true);
            return Optional.empty();
        }
        return s;
    }

    static boolean researched(ConcordData data, Settlement s, String tech) {
        return data.colony(s.colonyId()).map(c -> c.research().isDone(tech)).orElse(false);
    }

    public static WorkbenchViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos bench) {
        List<StockpileViewPayload.Entry> stock = stock(level, data, s);
        Colony colony = data.colony(s.colonyId()).orElse(null);
        List<WorkbenchViewPayload.Option> options = new ArrayList<>();
        for (Recipe r : RECIPES) {
            String tech = Techs.unlocking(r.block()).map(Techs.Tech::id).orElse("");
            boolean unlocked = tech.isEmpty() || (colony != null && colony.research().isDone(tech));
            List<WorkbenchViewPayload.Need> needs = new ArrayList<>();
            for (Cost c : r.costs()) needs.add(new WorkbenchViewPayload.Need(c.label(), c.count(), have(stock, c)));
            ItemStack icon = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(r.block())), r.count());
            options.add(new WorkbenchViewPayload.Option(r.block(), icon, unlocked, tech, group(r.block()), needs));
        }
        return new WorkbenchViewPayload(bench, s.name(), options);
    }

    private static List<StockpileViewPayload.Entry> stock(ServerLevel level, ConcordData data, Settlement s) {
        List<StockpileViewPayload.Entry> out = new ArrayList<>();
        for (Stockpile sp : Logistics.sources(level, data, s, s.townHall())) out.addAll(sp.view().entries());
        return out;
    }

    private static long have(List<StockpileViewPayload.Entry> stock, Cost c) {
        long n = 0;
        for (StockpileViewPayload.Entry e : stock) {
            if (c.matches(e.item())) n += e.count();
        }
        return n;
    }

    /** Makes one of a recipe: checks everything again, takes the materials from the stockpiles, gives what it makes. */
    public static void build(ServerPlayer player, BlockPos bench, String block) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(bench.getCenter()) > 64) return;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = usable(player, level, data, bench);
        if (s.isEmpty()) return;
        Optional<Recipe> recipe = RECIPES.stream().filter(r -> r.block().equals(block)).findFirst();
        if (recipe.isEmpty()) return;
        String tech = Techs.unlocking(block).map(Techs.Tech::id).orElse("");
        if (!tech.isEmpty() && !researched(data, s.get(), tech)) {
            player.displayClientMessage(Component.translatable("concord.workbench.locked",
                    Component.translatable("concord.tech." + tech)), true);
            return;
        }
        List<StockpileViewPayload.Entry> stock = stock(level, data, s.get());
        for (Cost c : recipe.get().costs()) {
            if (have(stock, c) < c.count()) {
                player.displayClientMessage(Component.translatable("concord.workbench.missing",
                        c.count(), Component.translatable(c.label())), true);
                return;
            }
        }
        List<Stockpile> stockpiles = Logistics.sources(level, data, s.get(), s.get().townHall());
        for (Cost c : recipe.get().costs()) {
            int left = c.count();
            for (StockpileViewPayload.Entry e : stock) {
                if (left <= 0) break;
                if (!c.matches(e.item())) continue;
                for (Stockpile sp : stockpiles) {
                    if (left <= 0) break;
                    int got = sp.extract(e.item(), left).getCount();
                    left -= got;
                    Economy.drew(level.getServer(), s.get(), e.item(), got, dev.concord.data.EconomyData.USE);
                }
            }
        }
        ItemStack made = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(block)), recipe.get().count());
        if (!player.getInventory().add(made)) player.drop(made, false);
        Journals.made(player, block);
        DebugLog.log(level.getServer(), "build", player.getName().getString() + " made " + block + " at the Workbench in " + s.get().name());
        PacketDistributor.sendToPlayer(player, view(level, data, s.get(), bench));
    }
}
