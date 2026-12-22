package dev.concord.client;

import dev.concord.ConcordRegistry;
import dev.concord.heat.HeatBody;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Locale;

/** Holding the thermometer: the temperature of the block aimed at, or of the air, above the hotbar. */
public final class HeatView {
    private HeatView() {
    }

    public static void readout(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        if (!mc.player.getMainHandItem().is(ConcordRegistry.THERMOMETER.get()) && !mc.player.getOffhandItem().is(ConcordRegistry.THERMOMETER.get())) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(mc.level.getBlockEntity(hit.getBlockPos()) instanceof HeatBody b)) {
            // Nothing with a temperature of its own aimed at: the air where you stand, a room's or outside's (ThermometerItem sends it).
            var air = ClientState.air();
            if (air != null) mc.player.displayClientMessage(Component.translatable(air.indoors() ? "concord.thermometer.room" : "concord.thermometer.outside",
                    String.format(Locale.ROOT, "%.1f", air.celsius())), true);
            return;
        }
        mc.player.displayClientMessage(Component.translatable("concord.thermometer.reading",
                mc.level.getBlockState(hit.getBlockPos()).getBlock().getName(), String.format(Locale.ROOT, "%.0f", b.temperature() - 273.15)), true);
    }
}
