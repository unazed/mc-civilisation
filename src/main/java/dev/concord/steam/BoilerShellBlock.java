package dev.concord.steam;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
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
public class BoilerShellBlock extends Block implements Carded {
    public static final MapCodec<BoilerShellBlock> CODEC = simpleCodec(BoilerShellBlock::new);

    public BoilerShellBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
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

    @Override
    public void card(Card card, ItemStack stack) {
        switch (part()) {
            case FEED -> card.words(Card.Fact.NEEDS, "pump_boiling").num(Card.Fact.FILLS_TO, Math.round(BoilerBlockEntity.WORKING * 100));
            case SAFETY -> card.range(Card.Fact.LIFTS_AT, dev.concord.sim.flows.Boiler.VALVE_LEAST / 1000, dev.concord.sim.flows.Boiler.VALVE_MOST / 1000)
                    .does(Card.Button.SNEAK_WRENCH, "setting");
            case STEAM -> {
            }
            default -> card.words(Card.Fact.HOLDS, "m3_block", dev.concord.sim.flows.Boiler.ROOM);
        }
    }
}
