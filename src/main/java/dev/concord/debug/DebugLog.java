package dev.concord.debug;

import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * Development event log: when the game starts with -Dconcord.debugChat=true (gradlew runClient
 * sets it; turn off with -PdebugChat=false), Concord's events (founding, controllers, meals,
 * villagers, policies...) are printed to operators' chat and to the log (jobs and villager events to
 * the log only, as are pay and meal events). Off in a normal game.
 */
public final class DebugLog {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final boolean ENABLED = Boolean.getBoolean("concord.debugChat");

    private DebugLog() {
    }

    public static void log(MinecraftServer server, String category, String message) {
        if (!ENABLED || server == null) {
            return;
        }
        LOGGER.info("[concord/{}] {}", category, message);
        // Jobs, villagers, pay and meals talk too much for chat: they're in the log only.
        switch (category) {
            case "jobs", "villager", "pay", "meal" -> {
                return;
            }
            default -> {
            }
        }
        Component line = Component.literal("[" + category + "] ").withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal(message).withStyle(ChatFormatting.GRAY));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) {
                p.sendSystemMessage(line);
            }
        }
    }
}
