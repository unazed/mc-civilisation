package dev.concord.power;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/** The tachometer's chat readout: a gold heading, then a label and a value a line. */
public final class Readout {
    private final List<Component> lines = new ArrayList<>();

    public Readout(Component heading) {
        lines.add(Component.empty().append(heading).withStyle(ChatFormatting.GOLD));
    }

    public Readout line(String labelKey, Component value) {
        lines.add(Component.literal("  ").append(Component.translatable(labelKey).withStyle(ChatFormatting.GRAY))
                .append(Component.literal("  ")).append(value));
        return this;
    }

    public Readout note(Component text, ChatFormatting colour) {
        lines.add(Component.literal("  ").append(text.copy().withStyle(colour)));
        return this;
    }

    public List<Component> lines() {
        return lines;
    }

    public static MutableComponent value(Component c) {
        return c.copy().withStyle(ChatFormatting.WHITE);
    }

    /** A load's share of a rating in its stress colour: green, yellow from half, gold from 80%, red past it. */
    public static MutableComponent percent(double load) {
        ChatFormatting c = load >= 1 ? ChatFormatting.RED : load >= 0.8 ? ChatFormatting.GOLD : load >= 0.5 ? ChatFormatting.YELLOW : ChatFormatting.GREEN;
        return Component.literal(Math.round(load * 100) + "%").withStyle(c);
    }
}
