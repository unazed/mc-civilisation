package dev.concord.power;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;

/**
 * A large rope pulley: the rope runs twice as far out as on the small one, so a rope from a large
 * pulley to a small one turns the small one twice as fast at half the torque (the mills' way of
 * stepping a slow engine up to a fast line shaft). It fills the 3 × 3 in its plane, as a large
 * cogwheel does. Its rope grips with twice the small one's torque at the same pull.
 */
public class LargePulleyBlock extends PulleyBlock {
    public static final MapCodec<LargePulleyBlock> CODEC = simpleCodec(LargePulleyBlock::new);
    /** Where the rope runs (m): twice the small pulley's. */
    public static final double LARGE_RADIUS = 2 * RADIUS;

    public LargePulleyBlock(Properties properties) {
        this(properties, Tier.PLAIN);
    }

    /** Its wheel: about 50 kg of rim and arms, out to the groove (joinery's a fifth heavier, half as strong again at the hub). */
    public LargePulleyBlock(Properties properties, Tier tier) {
        super(properties, tier, tier == Tier.JOINERY ? 12 : 10, tier == Tier.JOINERY ? 1800 : 1200, 2.5);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public double radius() {
        return LARGE_RADIUS;
    }

    @Override
    public boolean wide() {
        return true;
    }
}
