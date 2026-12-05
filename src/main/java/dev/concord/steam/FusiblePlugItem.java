package dev.concord.steam;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** A boiler's fusible plug: used on a boiler's front it's fitted in the crown (BoilerBlock). */
public class FusiblePlugItem extends Item {
    public FusiblePlugItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(BoilerShellBlock.tip("plug"));
        tooltip.add(BoilerShellBlock.tip("plug_melts", Math.round(dev.concord.sim.flows.Boiler.PLUG_MELTS - dev.concord.sim.flows.Boiler.ZERO)));
    }
}
