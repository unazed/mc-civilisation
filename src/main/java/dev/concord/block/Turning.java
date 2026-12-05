package dev.concord.block;

import dev.concord.Concord;
import dev.concord.power.Cogs;
import dev.concord.power.KineticBlock;
import dev.concord.power.Power;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * The wrench's use on any of the mod's blocks that faces a way or turns on an axis and has nothing of
 * its own to set: it turns to the side the wrench's grid picked (an axis: the one through it). A
 * block that only faces sideways ignores up and down. Kinetic parts keep their placing rules (no
 * large cogwheel's teeth in the way) and their network is rebuilt.
 */
public final class Turning {
    private Turning() {
    }

    /** Whether the wrench can turn it this way. */
    public static boolean turnable(BlockState state) {
        return ours(state) && (state.hasProperty(BlockStateProperties.FACING) || state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                || state.hasProperty(BlockStateProperties.AXIS) || state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS));
    }

    /** The way it faces, for the grid's X, or null (an axis has two ends). */
    public static Direction marked(BlockState state) {
        if (state.hasProperty(BlockStateProperties.FACING)) return state.getValue(BlockStateProperties.FACING);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return null;
    }

    /** Turns it to face side; true if the use is spent (turned, or already so, or blocked and told). Server side. */
    public static boolean face(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (!turnable(state)) return false;
        BlockState turned = turned(state, side);
        if (turned == null || turned == state) return true; // nothing to do, and a screen stays shut
        // A built wheel or mill: its rim or sails were checked in their plane; taken down first, it turns.
        if (level.getBlockEntity(pos) instanceof dev.concord.power.WheelBlockEntity w && w.assembled()
                || level.getBlockEntity(pos) instanceof dev.concord.power.WindmillBlockEntity m && m.assembled()) {
            player.displayClientMessage(Component.translatable("concord.wrench.turn_built").withStyle(ChatFormatting.RED), true);
            return true;
        }
        if (state.getBlock() instanceof KineticBlock k && Cogs.blocked(level, pos, k, turned)) {
            player.displayClientMessage(Component.translatable("concord.wrench.turn_blocked").withStyle(ChatFormatting.RED), true);
            return true;
        }
        level.setBlock(pos, turned, 3);
        if (state.getBlock() instanceof dev.concord.power.WindmillBlock) dev.concord.power.WindmillBlock.turned(level, pos);
        if (state.getBlock() instanceof KineticBlock) Power.changed(level, pos);
        dev.concord.heat.Flues.changed(level, pos);
        dev.concord.settlement.Workshops.changed();
        return true;
    }

    /** The state turned to side, or null: it can't face that way. */
    private static BlockState turned(BlockState state, Direction side) {
        if (state.hasProperty(BlockStateProperties.FACING)) return state.setValue(BlockStateProperties.FACING, side);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            return side.getAxis().isVertical() ? null : state.setValue(BlockStateProperties.HORIZONTAL_FACING, side);
        if (state.hasProperty(BlockStateProperties.AXIS)) return state.setValue(BlockStateProperties.AXIS, side.getAxis());
        return side.getAxis().isVertical() ? null : state.setValue(BlockStateProperties.HORIZONTAL_AXIS, side.getAxis());
    }

    private static boolean ours(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(Concord.MODID);
    }
}
