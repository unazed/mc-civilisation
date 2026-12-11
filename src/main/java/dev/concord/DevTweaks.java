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
        if ("concord-tests".equals(System.getProperty("concord.devWorldName"))) {
            bus.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> testGround(e.getEntity()));
        }
    }

    /**
     * The tests' world (gradlew runTestClient): a player with no colony is given one, so a test's build
     * set down nearby stands in a claim and its screens open. A plank hall is put up six blocks off, a
     * settlement founded in it, everything researched and every mineral read.
     */
    private static void testGround(Player p) {
        if (!(p instanceof net.minecraft.server.level.ServerPlayer player)) return;
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        dev.concord.data.ConcordData data = dev.concord.data.ConcordData.get(level.getServer());
        if (data.colonyOf(player.getUUID()).isPresent()) return;
        net.minecraft.core.BlockPos at = player.blockPosition().offset(4, 0, -2);
        var planks = net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) for (int y = 0; y <= 3; y++) {
            boolean shell = y == 3 || x == 0 || x == 4 || z == 0 || z == 4;
            level.setBlockAndUpdate(at.offset(x, y, z), shell ? planks : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }
        var door = net.minecraft.world.level.block.Blocks.OAK_DOOR.defaultBlockState();
        var half = net.minecraft.world.level.block.DoorBlock.HALF;
        level.setBlockAndUpdate(at.offset(0, 0, 2), door.setValue(half, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER)
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING, net.minecraft.core.Direction.EAST));
        level.setBlockAndUpdate(at.offset(0, 1, 2), door.setValue(half, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER)
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING, net.minecraft.core.Direction.EAST));
        net.minecraft.core.BlockPos hall = at.offset(2, 0, 2);
        level.setBlockAndUpdate(hall, ConcordRegistry.TOWN_HALL.get().defaultBlockState());
        dev.concord.settlement.SettlementService.found(player, hall, "Tests", "Test ground", java.util.List.of());
        data.colonyOf(player.getUUID()).ifPresent(c -> {
            for (dev.concord.sim.Techs.Tech t : dev.concord.sim.Techs.ALL) dev.concord.settlement.Research.grant(level.getServer(), c, t);
            for (String m : dev.concord.settlement.Mines.all()) data.readMineral(c, m);
            dev.concord.settlement.Mines.sendLore(level.getServer(), c);
        });
    }

    private static void nightVision(Player player) {
        // No particles or icon clutter; infinite duration, so it never flickers out.
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false, true));
    }
}
