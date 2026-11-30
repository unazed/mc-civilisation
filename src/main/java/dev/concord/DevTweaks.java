package dev.concord;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Development only, on when the game starts with -Dconcord.devWorld=true (gradlew runClient):
 * players get permanent night vision on joining and after respawning. Does nothing otherwise.
 */
public final class DevTweaks {
    private DevTweaks() {
    }

    public static void register(IEventBus bus) {
        if (!Boolean.getBoolean("concord.devWorld")) {
            return;
        }
        bus.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> nightVision(e.getEntity()));
        bus.addListener(PlayerEvent.PlayerRespawnEvent.class, e -> nightVision(e.getEntity()));
    }

    private static void nightVision(Player player) {
        // No particles or icon clutter; infinite duration, so it never flickers out.
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false, true));
    }
}
