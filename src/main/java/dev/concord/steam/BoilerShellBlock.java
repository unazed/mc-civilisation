package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.flows.BoilerShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Boiler plate: riveted wrought iron, the drum of a boiler joined face to face to its front
 * (BoilerShape). Lagged: each face open to the air loses a little heat. Feed valves, steam valves and
 * safety valves are plate with a fitting in it.
 */
public class BoilerShellBlock extends Block {
    public static final MapCodec<BoilerShellBlock> CODEC = simpleCodec(BoilerShellBlock::new);

    public BoilerShellBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        switch (part()) {
            case FEED -> {
                tooltip.add(tip("feed", Math.round(BoilerBlockEntity.WORKING * 100)));
                tooltip.add(tip("feed_pressure"));
            }
            case STEAM -> {
                tooltip.add(tip("steam_valve"));
                tooltip.add(tip("steam_valve_soon"));
            }
            case SAFETY -> {
                tooltip.add(tip("safety", Math.round(dev.concord.sim.flows.Boiler.VALVE_LEAST / 1000), Math.round(dev.concord.sim.flows.Boiler.VALVE_MOST / 1000),
                        Math.round(dev.concord.sim.flows.Boiler.VALVE_SET / 1000)));
                tooltip.add(tip("safety_use"));
            }
            default -> {
                tooltip.add(tip("shell", dev.concord.sim.flows.Boiler.ROOM));
                tooltip.add(tip("shell_join"));
            }
        }
    }


    /** A steam part's tooltip line, grey. */
    public static net.minecraft.network.chat.Component tip(String key, Object... args) {
        return net.minecraft.network.chat.Component.translatable("concord.steam.tip." + key, args).withStyle(net.minecraft.ChatFormatting.GRAY);
    }

    /** What it is in a boiler's shell. */
    public BoilerShape.Part part() {
        return BoilerShape.Part.SHELL;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) Boilers.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) Boilers.changed(level, pos);
    }
}
