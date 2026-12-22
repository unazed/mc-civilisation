package dev.concord.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Productivity;
import dev.concord.settlement.Shifts;
import dev.concord.sim.Timetables;
import dev.concord.settlement.Research;
import dev.concord.sim.Techs;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * /concord ... for operators: research add / remove / list, research mineral read / forget; timetable list / new / add / clear /
 * delete / assign; villagers reset (back to the starting villagers); villager info, fatigue and birth (a child born at once) for
 * testing; market clear (the Market page's history: all of it, or one item's); time set / query in clock time; trace
 * start / stop / status to record the economy's steps (see settlement.Traces); forecast export / run
 * (see settlement.Forecasts); deposit here / dig / survey / reset for the chunk you stand in (see settlement.Mines).
 */
public final class ConcordCommands {
    private ConcordCommands() {
    }

    public static void register(IEventBus bus) {
        bus.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private interface Change {
        boolean apply(CommandSourceStack src, Colony c, Techs.Tech tech);
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("concord").requires(s -> s.hasPermission(2))
                .then(Commands.literal("research")
                        .then(change("add", (src, c, t) -> Research.grant(src.getServer(), c, t),
                                "concord.command.research.added", "concord.command.research.already"))
                        .then(change("remove", (src, c, t) -> Research.revoke(src.getServer(), c, t),
                                "concord.command.research.removed", "concord.command.research.missing"))
                        .then(Commands.literal("mineral")
                                .then(mineral("read", true))
                                .then(mineral("forget", false)))
                        .then(Commands.literal("list")
                                .executes(ctx -> list(ctx, null))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> list(ctx, EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("timetable")
                        .then(Commands.literal("list").executes(ConcordCommands::timetables))
                        .then(Commands.literal("new").then(Commands.argument("name", StringArgumentType.string())
                                .executes(ConcordCommands::newTimetable)))
                        .then(Commands.literal("add").then(timetableArg()
                                .then(Commands.argument("kind", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Timetables.KINDS, b))
                                        .then(Commands.argument("start", IntegerArgumentType.integer(0, 23))
                                                .then(Commands.argument("end", IntegerArgumentType.integer(0, 24))
                                                        .executes(ConcordCommands::addBlock))))))
                        .then(Commands.literal("clear").then(timetableArg().executes(ConcordCommands::clearTimetable)))
                        .then(Commands.literal("delete").then(timetableArg().executes(ConcordCommands::deleteTimetable)))
                        .then(Commands.literal("assign").then(villagerArg()
                                .then(Commands.argument("timetable", StringArgumentType.string())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(quoted(timetableNames(ctx.getSource(), true)), b))
                                        .executes(ConcordCommands::assign)))))
                .then(Commands.literal("market").then(Commands.literal("clear")
                        .executes(ctx -> clearMarket(ctx, null))
                        .then(Commands.argument("item", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(marketItems(ctx.getSource()), b))
                                .executes(ctx -> clearMarket(ctx,
                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "item").toString())))))
                .then(Commands.literal("deposit")
                        .then(Commands.literal("here").executes(ConcordCommands::depositHere))
                        .then(Commands.literal("dig").then(Commands.argument("hours", DoubleArgumentType.doubleArg(0, 100000))
                                .executes(ConcordCommands::depositDig)))
                        .then(Commands.literal("survey").executes(ConcordCommands::depositSurvey))
                        .then(Commands.literal("reset").executes(ConcordCommands::depositReset)))
                .then(Commands.literal("time")
                        .then(Commands.literal("query").executes(ConcordCommands::queryTime))
                        .then(Commands.literal("set").then(Commands.argument("hour", IntegerArgumentType.integer(0, 23))
                                .executes(ctx -> setTime(ctx, IntegerArgumentType.getInteger(ctx, "hour"), 0))
                                .then(Commands.argument("minute", IntegerArgumentType.integer(0, 59))
                                        .executes(ctx -> setTime(ctx, IntegerArgumentType.getInteger(ctx, "hour"),
                                                IntegerArgumentType.getInteger(ctx, "minute")))))))
                .then(Commands.literal("claim").executes(ctx -> claim(ctx, true)))
                .then(Commands.literal("unclaim").executes(ctx -> claim(ctx, false)))
                .then(Commands.literal("deaths").executes(ctx -> deaths(ctx, null))
                        .then(Commands.literal("on").executes(ctx -> deaths(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> deaths(ctx, false))))
                .then(Commands.literal("villagers")
                        .then(Commands.literal("add").then(Commands.argument("count", IntegerArgumentType.integer(1, 1000))
                                .executes(ctx -> addVillagers(ctx, IntegerArgumentType.getInteger(ctx, "count")))))
                        .then(Commands.literal("reset")
                        .executes(ctx -> resetVillagers(ctx, null))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> resetVillagers(ctx, EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("villager").then(villagerArg()
                        .executes(ConcordCommands::villagerInfo)
                        .then(Commands.literal("birth").executes(ConcordCommands::forceBirth))
                        .then(Commands.literal("fatigue").then(Commands.argument("fatigue", DoubleArgumentType.doubleArg(0))
                                .executes(ctx -> setFatigue(ctx, 0))
                                .then(Commands.argument("strain", IntegerArgumentType.integer(0))
                                        .executes(ctx -> setFatigue(ctx, IntegerArgumentType.getInteger(ctx, "strain"))))))))
                .then(Commands.literal("trace")
                        .then(Commands.literal("start")
                                .executes(ctx -> startTrace(ctx, "trace"))
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> startTrace(ctx, StringArgumentType.getString(ctx, "name")))))
                        .then(Commands.literal("stop").executes(ConcordCommands::stopTrace))
                        .then(Commands.literal("status").executes(ConcordCommands::traceStatus)))
                .then(Commands.literal("forecast")
                        .then(Commands.literal("export")
                                .executes(ctx -> exportForecast(ctx, "forecast"))
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> exportForecast(ctx, StringArgumentType.getString(ctx, "name")))))
                        .then(Commands.literal("run").then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> runForecast(ctx, 30, 20, 1))
                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 3650))
                                        .executes(ctx -> runForecast(ctx, IntegerArgumentType.getInteger(ctx, "days"), 20, 1))
                                        .then(Commands.argument("runs", IntegerArgumentType.integer(1, 1000))
                                                .executes(ctx -> runForecast(ctx, IntegerArgumentType.getInteger(ctx, "days"),
                                                        IntegerArgumentType.getInteger(ctx, "runs"), 1))
                                                .then(Commands.argument("seed", IntegerArgumentType.integer())
                                                        .executes(ctx -> runForecast(ctx, IntegerArgumentType.getInteger(ctx, "days"),
                                                                IntegerArgumentType.getInteger(ctx, "runs"),
                                                                IntegerArgumentType.getInteger(ctx, "seed"))))))))));
    }

    // ---- villagers ----

    /** So many more villagers for the settlement the player stands in (their capital anywhere else): for trying things at size. */
    private static int addVillagers(CommandContext<CommandSourceStack> ctx, int count) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        ConcordData data = ConcordData.get(src.getServer());
        String dim = dev.concord.settlement.SettlementService.dimensionId(src.getLevel());
        long chunk = net.minecraft.world.level.ChunkPos.asLong(net.minecraft.core.BlockPos.containing(src.getPosition()));
        Settlement here = data.claimOwner(dim, chunk).filter(s -> s.colonyId().equals(c.get().id())).orElse(null);
        if (here == null) {
            for (Settlement s : data.settlementsOf(c.get())) if (s.capital()) here = s;
        }
        net.minecraft.server.level.ServerLevel level = here == null ? null
                : dev.concord.settlement.Villagers.levelOf(src.getServer(), here.dimension());
        if (level == null) {
            src.sendFailure(Component.translatable("concord.command.villagers.unloaded", c.get().name()));
            return 0;
        }
        Settlement to = here;
        dev.concord.settlement.Villagers.add(level, data, to, count);
        int now = data.villagersOf(to).size();
        src.sendSuccess(() -> Component.translatable("concord.command.villagers.added", to.name(), count, now), true);
        return count;
    }

    /** Every villager of the colony goes, and its capital starts again with the starting villagers. */
    private static int resetVillagers(CommandContext<CommandSourceStack> ctx, ServerPlayer target) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, target);
        if (c.isEmpty()) return 0;
        int gone = dev.concord.settlement.Villagers.reset(src.getServer(), ConcordData.get(src.getServer()), c.get());
        if (gone < 0) {
            src.sendFailure(Component.translatable("concord.command.villagers.unloaded", c.get().name()));
            return 0;
        }
        int start = dev.concord.ConcordConfig.STARTING_VILLAGERS.get();
        src.sendSuccess(() -> Component.translatable("concord.command.villagers.reset", c.get().name(), gone, start), true);
        return 1;
    }

    // ---- forecasts ----

    private static int exportForecast(CommandContext<CommandSourceStack> ctx, String name) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        String safe = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        try {
            java.nio.file.Path path = dev.concord.settlement.Forecasts.export(src.getLevel(), c.get(), safe);
            src.sendSuccess(() -> Component.translatable("concord.command.forecast.exported", path.toString()), true);
            return 1;
        } catch (java.io.IOException | RuntimeException e) {
            src.sendFailure(Component.translatable("concord.command.forecast.failed", String.valueOf(e.getMessage())));
            return 0;
        }
    }

    private static int runForecast(CommandContext<CommandSourceStack> ctx, int days, int runs, long seed) {
        CommandSourceStack src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name").replaceAll("[^A-Za-z0-9_.-]", "_");
        if (dev.concord.settlement.Forecasts.running()) {
            src.sendFailure(Component.translatable("concord.command.forecast.busy"));
            return 0;
        }
        if (!java.nio.file.Files.exists(dev.concord.settlement.Forecasts.scenario(src.getServer(), name))) {
            src.sendFailure(Component.translatable("concord.command.forecast.missing", name));
            return 0;
        }
        try {
            dev.concord.settlement.Forecasts.run(src.getServer(), name, new dev.concord.sim.forecast.Forecast.Options(days, runs, seed),
                    d -> src.sendSuccess(() -> d.events() > 0
                            ? Component.translatable("concord.command.forecast.done_events", name,
                            String.format(java.util.Locale.ROOT, "%.1f", d.seconds()), d.events(), d.folder().toString())
                            : Component.translatable("concord.command.forecast.done", name,
                            String.format(java.util.Locale.ROOT, "%.1f", d.seconds()), d.folder().toString()), true),
                    msg -> src.sendFailure(Component.translatable("concord.command.forecast.failed", msg)));
        } catch (java.io.IOException | RuntimeException e) {
            src.sendFailure(Component.translatable("concord.command.forecast.failed", String.valueOf(e.getMessage())));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("concord.command.forecast.started", name, days, runs), true);
        return 1;
    }

    // ---- economy traces ----

    private static int startTrace(CommandContext<CommandSourceStack> ctx, String name) {
        CommandSourceStack src = ctx.getSource();
        String safe = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        try {
            java.nio.file.Path path = dev.concord.settlement.Traces.start(src.getServer(), safe);
            src.sendSuccess(() -> Component.translatable("concord.command.trace.started", path.toString()), true);
            return 1;
        } catch (java.io.IOException e) {
            src.sendFailure(Component.translatable("concord.command.trace.failed", e.getMessage()));
            return 0;
        }
    }

    private static int stopTrace(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        java.nio.file.Path path = dev.concord.settlement.Traces.path();
        long n = dev.concord.settlement.Traces.stop();
        if (n < 0) {
            src.sendFailure(Component.translatable("concord.command.trace.none"));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("concord.command.trace.stopped", n, String.valueOf(path)), true);
        return (int) Math.min(Integer.MAX_VALUE, n);
    }

    private static int traceStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!dev.concord.settlement.Traces.recording()) {
            src.sendSuccess(() -> Component.translatable("concord.command.trace.none"), false);
            return 0;
        }
        long n = dev.concord.settlement.Traces.count();
        src.sendSuccess(() -> Component.translatable("concord.command.trace.status", n,
                String.valueOf(dev.concord.settlement.Traces.path())), false);
        return 1;
    }

    // ---- time ----

    /** Sets every level to hh:mm of the current day (a day runs 06:00 to 06:00), so day counts don't jump. */
    private static int setTime(CommandContext<CommandSourceStack> ctx, int hour, int minute) {
        CommandSourceStack src = ctx.getSource();
        long offset = Math.floorMod(hour - 6, 24) * 1000L + Math.round(minute * 1000 / 60.0);
        for (net.minecraft.server.level.ServerLevel level : src.getServer().getAllLevels()) {
            long day = Math.floorDiv(level.getDayTime(), 24000L);
            level.setDayTime(day * 24000L + offset);
        }
        String clock = Timetables.clock(offset);
        src.sendSuccess(() -> Component.translatable("concord.command.time.set", clock), true);
        return (int) offset;
    }

    private static int queryTime(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        long t = src.getLevel().getDayTime();
        src.sendSuccess(() -> Component.translatable("concord.command.time.query", Timetables.clock(t), Math.floorDiv(t, 24000L) + 1), false);
        return (int) Math.floorMod(t, 24000L);
    }

    // ---- deposits ----

    private static Component mineral(String id) {
        net.minecraft.world.item.Item item = dev.concord.settlement.Mines.item(id);
        return item == null ? Component.literal(id) : item.getDescription();
    }

    private static String units(double v) {
        return v < 10 ? String.format(java.util.Locale.ROOT, "%.1f", v) : String.format(java.util.Locale.ROOT, "%,.0f", v);
    }

    /** What the chunk the player stands in holds now. */
    private static int depositHere(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer p = src.getPlayerOrException();
        net.minecraft.world.level.ChunkPos chunk = p.chunkPosition();
        List<dev.concord.sim.mining.Geology.Lode> lodes = dev.concord.settlement.Mines.lodes(p.serverLevel(), chunk);
        src.sendSuccess(() -> Component.translatable("concord.command.deposit.here", chunk.x, chunk.z), false);
        for (dev.concord.sim.mining.Geology.Lode l : lodes) {
            src.sendSuccess(() -> Component.translatable("concord.command.deposit.line", mineral(l.mineral()),
                    Component.translatable("concord.reading." + dev.concord.sim.mining.Reading.of(l.now()).name().toLowerCase(java.util.Locale.ROOT)),
                    units(l.left()), String.format(java.util.Locale.ROOT, "%.2f", l.rate())), false);
        }
        return lodes.size();
    }

    /** Digs the player's chunk for that many miner-hours, everything by what's there. */
    private static int depositDig(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer p = src.getPlayerOrException();
        double hours = DoubleArgumentType.getDouble(ctx, "hours");
        java.util.Map<String, Double> dug = dev.concord.settlement.Mines.dig(p.serverLevel(), p.chunkPosition(), java.util.Map.of(), hours);
        src.sendSuccess(() -> Component.translatable("concord.command.deposit.dug", units(hours)), true);
        dug.forEach((m, u) -> src.sendSuccess(() -> Component.translatable("concord.command.deposit.dug_line", mineral(m), units(u)), false));
        return dug.size();
    }

    /** Has the player's colony look at the chunk, and says what it now knows. */
    private static int depositSurvey(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        ServerPlayer p = src.getPlayerOrException();
        net.minecraft.world.level.ChunkPos chunk = p.chunkPosition();
        dev.concord.sim.mining.Survey s = dev.concord.settlement.Mines.survey(p.serverLevel(), c.get(), chunk);
        src.sendSuccess(() -> Component.translatable("concord.command.deposit.surveyed", chunk.x, chunk.z), true);
        s.abundance().keySet().forEach(m -> src.sendSuccess(() -> Component.translatable("concord.command.deposit.survey_line", mineral(m),
                Component.translatable("concord.reading." + s.reading(m).name().toLowerCase(java.util.Locale.ROOT))), false));
        return s.abundance().size();
    }

    /** Puts back everything taken out of the player's chunk. */
    private static int depositReset(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer p = src.getPlayerOrException();
        ConcordData.get(src.getServer()).forgetTaken(dev.concord.settlement.SettlementService.dimensionId(p.serverLevel()), p.chunkPosition().toLong());
        src.sendSuccess(() -> Component.translatable("concord.command.deposit.reset"), true);
        return 1;
    }

    // ---- market ----

    /** Every commodity with market history in the player's colony. */
    private static List<String> marketItems(CommandSourceStack src) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        ServerPlayer p = src.getPlayer();
        if (p == null) return List.of();
        ConcordData data = ConcordData.get(src.getServer());
        dev.concord.data.EconomyData eco = dev.concord.data.EconomyData.get(src.getServer());
        data.colonyOf(p.getUUID()).ifPresent(c -> data.settlementsOf(c).forEach(s -> out.addAll(eco.settlement(s.id()).history.tracks.keySet())));
        return List.copyOf(out);
    }

    /** Clears the market history (the Market page's graphs) of every settlement in the colony: all of it, or one commodity's. */
    private static int clearMarket(CommandContext<CommandSourceStack> ctx, String item) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        ConcordData data = ConcordData.get(src.getServer());
        dev.concord.data.EconomyData eco = dev.concord.data.EconomyData.get(src.getServer());
        int cleared = 0;
        for (var s : data.settlementsOf(c.get())) {
            dev.concord.sim.History h = eco.settlement(s.id()).history;
            cleared += item == null ? h.clear() : h.clear(item) ? 1 : 0;
        }
        eco.setDirty();
        int n = cleared;
        if (item != null && n == 0) {
            src.sendFailure(Component.translatable("concord.command.market.none", item));
            return 0;
        }
        src.sendSuccess(() -> item == null ? Component.translatable("concord.command.market.cleared", n)
                : Component.translatable("concord.command.market.cleared_item", item), true);
        return n;
    }

    // ---- timetables ----

    private static final String STANDARD = "standard";

    private static RequiredArgumentBuilder<CommandSourceStack, String> timetableArg() {
        return Commands.argument("name", StringArgumentType.string())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(quoted(timetableNames(ctx.getSource(), false)), b));
    }

    /** Names as a command takes them: in quotes where they've a space or anything else a bare word can't hold. */
    private static List<String> quoted(List<String> names) {
        return names.stream().map(StringArgumentType::escapeIfRequired).toList();
    }

    private static List<String> timetableNames(CommandSourceStack src, boolean withStandard) {
        List<String> out = new ArrayList<>();
        if (withStandard) out.add(STANDARD);
        ServerPlayer p = src.getPlayer();
        if (p != null) ConcordData.get(src.getServer()).colonyOf(p.getUUID()).ifPresent(c -> c.timetables().forEach(t -> out.add(t.name())));
        return out;
    }

    /** The runner's colony, if it has Timekeeping. */
    private static Optional<Colony> keeping(CommandSourceStack src) throws CommandSyntaxException {
        Optional<Colony> c = colony(src, null);
        if (c.isPresent() && !Shifts.timekeeping(c.get())) {
            src.sendFailure(Component.translatable("concord.command.timetable.needs_tech", Component.translatable("concord.tech.timekeeping")));
            return Optional.empty();
        }
        return c;
    }

    private static Component describe(Timetables.Timetable t) {
        List<String> parts = new ArrayList<>();
        for (Timetables.Block b : t.blocks()) {
            parts.add(Component.translatable("concord.timetable.kind." + b.kind()).getString() + " " + Timetables.span(b));
        }
        int hours = Timetables.hours(t.mask());
        return Component.translatable("concord.command.timetable.line", t.name().isEmpty() ? STANDARD : t.name(),
                parts.isEmpty() ? "-" : String.join(", ", parts), hours);
    }

    private static int timetables(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        src.sendSuccess(() -> describe(Shifts.standardOf(c.get()).day(Shifts.today())), false);
        for (Timetables.Week w : c.get().timetables()) src.sendSuccess(() -> describe(w.day(Shifts.today())), false);
        return c.get().timetables().size();
    }

    private static int newTimetable(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        Optional<Colony> c = keeping(src);
        if (c.isEmpty()) return 0;
        if (name.equals(STANDARD) || c.get().timetable(name).isPresent()) {
            src.sendFailure(Component.translatable("concord.command.timetable.exists", name));
            return 0;
        }
        ConcordData.get(src.getServer()).putTimetable(c.get(), Timetables.Week.of(new Timetables.Timetable(name, List.of(), dev.concord.ConcordConfig.MEAL_HOUR.get())));
        src.sendSuccess(() -> Component.translatable("concord.command.timetable.created", name), true);
        return 1;
    }

    private static Optional<Timetables.Week> named(CommandSourceStack src, Colony c, String name) {
        Optional<Timetables.Week> t = c.timetable(name);
        if (t.isEmpty()) src.sendFailure(Component.translatable("concord.command.timetable.unknown", name));
        return t;
    }

    private static int addBlock(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = keeping(src);
        if (c.isEmpty()) return 0;
        Optional<Timetables.Week> t = named(src, c.get(), StringArgumentType.getString(ctx, "name"));
        if (t.isEmpty()) return 0;
        Timetables.Block b = new Timetables.Block(StringArgumentType.getString(ctx, "kind"),
                IntegerArgumentType.getInteger(ctx, "start"), IntegerArgumentType.getInteger(ctx, "end"));
        // On every day of the week: the screen edits single days.
        Timetables.Week next = t.get();
        for (int d = 0; d < Timetables.DAYS; d++) {
            String problem = Timetables.problem(next.day(d).blocks(), b);
            if (problem != null) {
                src.sendFailure(Component.translatable("concord.command.timetable.problem." + problem));
                return 0;
            }
            List<Timetables.Block> blocks = new ArrayList<>(next.day(d).blocks());
            blocks.add(b);
            blocks.sort(java.util.Comparator.comparingInt(Timetables.Block::start));
            next = next.with(d, next.day(d).with(List.copyOf(blocks)));
        }
        Timetables.Week made = next;
        ConcordData.get(src.getServer()).putTimetable(c.get(), made);
        src.sendSuccess(() -> describe(made.day(Shifts.today())), true);
        return 1;
    }

    private static int clearTimetable(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = keeping(src);
        if (c.isEmpty()) return 0;
        Optional<Timetables.Week> t = named(src, c.get(), StringArgumentType.getString(ctx, "name"));
        if (t.isEmpty()) return 0;
        Timetables.Week next = t.get();
        for (int d = 0; d < Timetables.DAYS; d++) next = next.with(d, next.day(d).with(List.of()));
        Timetables.Week made = next;
        ConcordData.get(src.getServer()).putTimetable(c.get(), made);
        src.sendSuccess(() -> describe(made.day(Shifts.today())), true);
        return 1;
    }

    private static int deleteTimetable(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        String name = StringArgumentType.getString(ctx, "name");
        if (!ConcordData.get(src.getServer()).removeTimetable(c.get(), name)) {
            src.sendFailure(Component.translatable("concord.command.timetable.unknown", name));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("concord.command.timetable.deleted", name), true);
        return 1;
    }

    private static int assign(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = keeping(src);
        if (c.isEmpty()) return 0;
        Optional<VillagerRecord> v = villager(ctx, c.get());
        if (v.isEmpty()) return 0;
        String name = StringArgumentType.getString(ctx, "timetable");
        if (!name.equals(STANDARD) && named(src, c.get(), name).isEmpty()) return 0;
        ConcordData.get(src.getServer()).setTimetable(v.get(), name.equals(STANDARD) ? "" : name);
        src.sendSuccess(() -> Component.translatable("concord.command.timetable.assigned", v.get().name(), name), true);
        return 1;
    }

    // ---- villagers ----

    /** A villager of the runner's colony by name; "Ada#2" picks the second Ada when names repeat. */
    private static RequiredArgumentBuilder<CommandSourceStack, String> villagerArg() {
        // A quotable string: names are a first name and a surname ("Hale Harrow"), and repeats take #1, #2.
        return Commands.argument("villager", StringArgumentType.string())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(quoted(villagerNames(ctx.getSource())), b));
    }

    private static List<VillagerRecord> villagersOf(ConcordData data, Colony c) {
        List<VillagerRecord> out = new ArrayList<>();
        for (Settlement s : data.settlementsOf(c)) out.addAll(data.villagersOf(s));
        return out;
    }

    private static List<String> villagerNames(CommandSourceStack src) {
        List<String> out = new ArrayList<>();
        ServerPlayer p = src.getPlayer();
        if (p == null) return out;
        ConcordData data = ConcordData.get(src.getServer());
        data.colonyOf(p.getUUID()).ifPresent(c -> {
            List<VillagerRecord> all = villagersOf(data, c);
            java.util.Map<String, Integer> seen = new java.util.HashMap<>();
            for (VillagerRecord v : all) {
                long same = all.stream().filter(o -> o.name().equals(v.name())).count();
                int n = seen.merge(v.name(), 1, Integer::sum);
                out.add(same > 1 ? v.name() + "#" + n : v.name());
            }
        });
        return out;
    }

    private static Optional<VillagerRecord> villager(CommandContext<CommandSourceStack> ctx, Colony c) {
        CommandSourceStack src = ctx.getSource();
        String arg = StringArgumentType.getString(ctx, "villager");
        String name = arg;
        int index = 0;
        int hash = arg.lastIndexOf('#');
        if (hash > 0) {
            try {
                index = Integer.parseInt(arg.substring(hash + 1)) - 1;
                name = arg.substring(0, hash);
            } catch (NumberFormatException ignored) {
            }
        }
        final String wanted = name.strip();
        List<VillagerRecord> all = villagersOf(ConcordData.get(src.getServer()), c);
        List<VillagerRecord> matches = all.stream().filter(v -> v.name().equals(wanted)).toList();
        // Failing the whole name: whatever its case, then a first name alone ("Hale" for Hale Harrow).
        if (matches.isEmpty()) matches = all.stream().filter(v -> v.name().equalsIgnoreCase(wanted)).toList();
        if (matches.isEmpty()) {
            matches = all.stream().filter(v -> v.name().split(" ")[0].equalsIgnoreCase(wanted)).toList();
        }
        if (matches.size() > 1 && hash < 0) {
            src.sendFailure(Component.translatable("concord.command.villager.ambiguous", matches.size(), name));
            return Optional.empty();
        }
        if (index < 0 || index >= matches.size()) {
            src.sendFailure(Component.translatable("concord.command.villager.unknown", arg));
            return Optional.empty();
        }
        return Optional.of(matches.get(index));
    }

    private static int villagerInfo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        Optional<VillagerRecord> found = villager(ctx, c.get());
        if (found.isEmpty()) return 0;
        VillagerRecord v = found.get();
        ConcordData data = ConcordData.get(src.getServer());
        Timetables.Timetable t = Shifts.of(data, v);
        List<String> places = new ArrayList<>();
        for (int i = 0; i < t.blocks().size(); i++) {
            Timetables.Block b = t.blocks().get(i);
            net.minecraft.core.BlockPos p = Shifts.place(v, b, Shifts.today(), i);
            places.add(Component.translatable("concord.timetable.kind." + b.kind()).getString() + " " + Timetables.span(b)
                    + " → " + (p == null ? "-" : p.toShortString()));
        }
        Productivity.Factors f = Productivity.of(v);
        String tt = t.name().isEmpty() ? STANDARD : t.name();
        src.sendSuccess(() -> Component.translatable("concord.command.villager.info", v.name(), tt,
                places.isEmpty() ? "-" : String.join(", ", places),
                fmt(v.workToday() / 1000.0), fmt(v.fatigue()), v.strainDays(),
                fmt(f.loyalty()), fmt(f.fatigue()), fmt(Productivity.work(data, v))), false);
        return 1;
    }

    /** Makes a villager's child due now: it's born on the settlement's next pass, whatever the food or their rest. */
    /** The chunk they stand in, claimed for the nearest of their colony's settlements, or given up by the one it's claimed by. */
    private static int claim(CommandContext<CommandSourceStack> ctx, boolean add) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        ConcordData data = ConcordData.get(src.getServer());
        net.minecraft.server.level.ServerLevel level = src.getLevel();
        String dim = dev.concord.settlement.SettlementService.dimensionId(level);
        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(src.getPosition());
        long chunk = net.minecraft.world.level.ChunkPos.asLong(at);
        Optional<Settlement> owner = data.claimOwner(dim, chunk);
        if (add && owner.isPresent()) {
            src.sendFailure(Component.translatable("concord.command.claim.taken", owner.get().name()));
            return 0;
        }
        Settlement s = add ? data.settlementsOf(c.get()).stream().filter(x -> x.dimension().equals(dim))
                .min(java.util.Comparator.comparingDouble(x -> x.townHall().distSqr(at))).orElse(null)
                : owner.filter(x -> x.colonyId().equals(c.get().id())).orElse(null);
        if (s == null) {
            src.sendFailure(Component.translatable("concord.command.claim." + (add ? "none" : "not_yours")));
            return 0;
        }
        if (!dev.concord.settlement.SettlementService.claim(level, s, chunk, add)) {
            src.sendFailure(Component.translatable("concord.command.claim.hall", s.name()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("concord.command." + (add ? "claim" : "unclaim"), s.name(), s.chunkCount()), true);
        return s.chunkCount();
    }

    /** Whether villagers die, set for the whole world (null: only asked). */
    private static int deaths(CommandContext<CommandSourceStack> ctx, Boolean on) {
        CommandSourceStack src = ctx.getSource();
        ConcordData data = ConcordData.get(src.getServer());
        if (on != null && on == data.deathsOff()) {
            data.setDeathsOff(!on);
            if (on) dev.concord.settlement.Births.reprieve(src.getServer(), data);
        }
        src.sendSuccess(() -> Component.translatable("concord.command.deaths." + (data.deathsOff() ? "off" : "on")), on != null);
        return data.deathsOff() ? 0 : 1;
    }

    private static int forceBirth(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        Optional<VillagerRecord> v = villager(ctx, c.get());
        if (v.isEmpty()) return 0;
        ConcordData.get(src.getServer()).setDue(v.get(), src.getServer().overworld().getGameTime());
        src.sendSuccess(() -> Component.translatable("concord.command.villager.birth", v.get().name()), true);
        return 1;
    }

    private static int setFatigue(CommandContext<CommandSourceStack> ctx, int strain) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, null);
        if (c.isEmpty()) return 0;
        Optional<VillagerRecord> v = villager(ctx, c.get());
        if (v.isEmpty()) return 0;
        double fatigue = DoubleArgumentType.getDouble(ctx, "fatigue");
        ConcordData.get(src.getServer()).setFatigue(v.get(), fatigue, strain);
        src.sendSuccess(() -> Component.translatable("concord.command.villager.fatigue", v.get().name(), fmt(fatigue), strain), true);
        return 1;
    }

    private static String fmt(double d) {
        return String.format(java.util.Locale.ROOT, "%.2f", d);
    }

    private static ArgumentBuilder<CommandSourceStack, ?> change(String name, Change change, String done, String noop) {
        return Commands.literal(name)
                .then(Commands.argument("tech", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(java.util.stream.Stream.concat(java.util.stream.Stream.of("all"),
                                Techs.ALL.stream().map(Techs.Tech::id)), b))
                        .executes(ctx -> run(ctx, null, change, done, noop))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> run(ctx, EntityArgument.getPlayer(ctx, "player"), change, done, noop))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, ServerPlayer target, Change change, String done, String noop)
            throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "tech");
        if (id.equals("all")) { // every tech at once, for testing
            Optional<Colony> c = colony(src, target);
            if (c.isEmpty()) return 0;
            int n = 0;
            for (Techs.Tech t : Techs.ALL) if (change.apply(src, c.get(), t)) n++;
            Component every = Component.translatable("concord.command.every_tech");
            if (n == 0) {
                src.sendFailure(Component.translatable(noop, every, c.get().name()));
                return 0;
            }
            src.sendSuccess(() -> Component.translatable(done, every, c.get().name()), true);
            return n;
        }
        Optional<Techs.Tech> tech = Techs.get(id);
        if (tech.isEmpty()) {
            src.sendFailure(Component.translatable("concord.command.unknown_tech", id));
            return 0;
        }
        Optional<Colony> c = colony(src, target);
        if (c.isEmpty()) return 0;
        Component techName = Component.translatable("concord.tech." + id);
        if (!change.apply(src, c.get(), tech.get())) {
            src.sendFailure(Component.translatable(noop, techName, c.get().name()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable(done, techName, c.get().name()), true);
        return 1;
    }

    /** research mineral read|forget <mineral or all> [player]: reads a mineral in full, or forgets it was ever come across. */
    private static ArgumentBuilder<CommandSourceStack, ?> mineral(String name, boolean read) {
        return Commands.literal(name)
                .then(Commands.argument("mineral", StringArgumentType.word())
                        .suggests((ctx, b) -> {
                            List<String> all = new ArrayList<>(List.of("all"));
                            for (String m : dev.concord.settlement.Mines.all()) all.add(m.startsWith("concord:") ? m.substring(8) : m);
                            return SharedSuggestionProvider.suggest(all, b);
                        })
                        .executes(ctx -> mineral(ctx, null, read))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> mineral(ctx, EntityArgument.getPlayer(ctx, "player"), read))));
    }

    private static int mineral(CommandContext<CommandSourceStack> ctx, ServerPlayer target, boolean read) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        String arg = StringArgumentType.getString(ctx, "mineral");
        List<String> all = dev.concord.settlement.Mines.all();
        List<String> which;
        if (arg.equals("all")) which = all;
        else {
            String id = arg.contains(":") ? arg : "concord:" + arg;
            if (!all.contains(id)) {
                src.sendFailure(Component.translatable("concord.command.mineral.unknown", arg));
                return 0;
            }
            which = List.of(id);
        }
        Optional<Colony> c = colony(src, target);
        if (c.isEmpty()) return 0;
        ConcordData data = ConcordData.get(src.getServer());
        int n = 0;
        for (String m : which) n += (read ? data.readMineral(c.get(), m) : data.forgetMineral(c.get(), m)) ? 1 : 0;
        int changed = n;
        dev.concord.settlement.Mines.sendLore(src.getServer(), c.get());
        if (changed == 0) {
            src.sendFailure(Component.translatable(read ? "concord.command.mineral.already" : "concord.command.mineral.never", c.get().name()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable(read ? "concord.command.mineral.read" : "concord.command.mineral.forgot",
                c.get().name(), changed), true);
        return changed;
    }

    private static int list(CommandContext<CommandSourceStack> ctx, ServerPlayer target) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, target);
        if (c.isEmpty()) return 0;
        List<String> names = new ArrayList<>();
        for (Techs.Tech t : Techs.ALL) {
            if (c.get().research().isDone(t.id())) names.add(Component.translatable("concord.tech." + t.id()).getString());
        }
        String joined = names.isEmpty() ? "-" : String.join(", ", names);
        src.sendSuccess(() -> Component.translatable("concord.command.research.list", c.get().name(), joined), false);
        return names.size();
    }

    /** The target's colony, or the command runner's. Reports why not if there isn't one. */
    private static Optional<Colony> colony(CommandSourceStack src, ServerPlayer target) throws CommandSyntaxException {
        ServerPlayer p = target;
        if (p == null) {
            if (!src.isPlayer()) {
                src.sendFailure(Component.translatable("concord.command.not_player"));
                return Optional.empty();
            }
            p = src.getPlayerOrException();
        }
        Optional<Colony> c = ConcordData.get(src.getServer()).colonyOf(p.getUUID());
        if (c.isEmpty()) src.sendFailure(Component.translatable("concord.command.no_colony", p.getDisplayName()));
        return c;
    }
}
