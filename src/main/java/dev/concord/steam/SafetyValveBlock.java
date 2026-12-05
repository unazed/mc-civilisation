package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.flows.Boiler;
import dev.concord.sim.flows.BoilerShape;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Boiler plate with a lever safety valve: it lifts at its setting and lets go the steam that puts the
 * drum over it (the plume shows). The wrench, sneaking, moves its weight along the lever: use a step
 * up, a hit a step down. A boiler needn't have one, but without one nothing stops its pressure.
 */
public class SafetyValveBlock extends BoilerShellBlock implements dev.concord.block.Wrenchable {
    public static final MapCodec<SafetyValveBlock> CODEC = simpleCodec(SafetyValveBlock::new);
    /** Its setting: VALVE_LEAST plus this many VALVE_STEPs. */
    public static final IntegerProperty SETTING = IntegerProperty.create("setting", 0,
            (int) Math.round((Boiler.VALVE_MOST - Boiler.VALVE_LEAST) / Boiler.VALVE_STEP));

    public SafetyValveBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SETTING, (int) Math.round((Boiler.VALVE_SET - Boiler.VALVE_LEAST) / Boiler.VALVE_STEP)));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SETTING);
    }

    @Override
    public BoilerShape.Part part() {
        return BoilerShape.Part.SAFETY;
    }

    /** What it lifts at (Pa over the outside). */
    public static double setting(BlockState state) {
        return Boiler.VALVE_LEAST + state.getValue(SETTING) * Boiler.VALVE_STEP;
    }

    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int most = SETTING.getPossibleValues().size() - 1;
        int next = Math.max(0, Math.min(most, state.getValue(SETTING) + by));
        BlockState now = state.setValue(SETTING, next);
        if (next != state.getValue(SETTING)) level.setBlock(pos, now, 3);
        player.displayClientMessage(Component.translatable("concord.boiler.safety_set", Math.round(setting(now) / 1000)), true);
        return true;
    }
}
