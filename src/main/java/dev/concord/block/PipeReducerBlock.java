package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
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
    protected double width() {
        return 6;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.BORE, "narrower").does(Card.Button.WRENCH, "side").does(Card.Button.SNEAK_WRENCH, "valve");
    }

    @Override
    public String cardKey() {
        return "pipe_reducer";
    }
}
