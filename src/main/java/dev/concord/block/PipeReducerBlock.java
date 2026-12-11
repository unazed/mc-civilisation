package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.flows.PipeMaterial;
import net.minecraft.world.level.block.Block;

/**
 * A reducer (the owner's ask, 2026-12-11): the fitting two bores of pipe meet through. A pipe in every
 * way but its bore, which is the narrowest pipe's on its open sides; set between a 50 mm pipe and a
 * 100 mm main it joins them, where set against each other they stay shut.
 */
public class PipeReducerBlock extends PipeBlock {
    public static final MapCodec<PipeReducerBlock> CODEC = simpleCodec(PipeReducerBlock::new);

    public PipeReducerBlock(Properties properties) {
        super(properties, 0.05, PipeMaterial.WROUGHT_IRON);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public boolean reducer() {
        return true;
    }

    @Override
    protected void tips(java.util.List<net.minecraft.network.chat.Component> out) {
        out.add(tip("reducer"));
        out.add(tip("valve"));
    }

    @Override
    protected double width() {
        return 6;
    }
}
