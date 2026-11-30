package dev.concord.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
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

/** /concord ... for operators. So far: research add / remove / list. */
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
                        .then(Commands.literal("list")
                                .executes(ctx -> list(ctx, null))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> list(ctx, EntityArgument.getPlayer(ctx, "player")))))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> change(String name, Change change, String done, String noop) {
        return Commands.literal(name)
                .then(Commands.argument("tech", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Techs.ALL.stream().map(Techs.Tech::id), b))
                        .executes(ctx -> run(ctx, null, change, done, noop))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> run(ctx, EntityArgument.getPlayer(ctx, "player"), change, done, noop))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, ServerPlayer target, Change change, String done, String noop)
            throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "tech");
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

    private static int list(CommandContext<CommandSourceStack> ctx, ServerPlayer target) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Optional<Colony> c = colony(src, target);
        if (c.isEmpty()) return 0;
        List<String> names = new ArrayList<>();
        for (Techs.Tech t : Techs.ALL) {
            if (c.get().research().done().contains(t.id())) names.add(Component.translatable("concord.tech." + t.id()).getString());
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
