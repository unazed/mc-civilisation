package dev.concord.client.ui;

import com.mojang.datafixers.util.Either;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A hover in a screen as an item's card has it (the owner's layout, 2026-12-27): a label and a value to a line, the
 * values lined up. A row is a line like any other in a tooltip's list, so it goes wherever one does
 * and mixes with plain sentences; it's lined up as the tooltip's drawn. Its words are `concord.row.<key>` and
 * `concord.row.<key>.value`. Coloured (withColor), it's the value that takes the colour.
 */
public final class Rows {
    /** "%s: %s", which is how a row reads anywhere it isn't lined up. */
    private static final String ROW = "concord.row";
    private static final int GREY = 0xFFA0A0A0, WHITE = 0xFFFFFFFF, GOLD = 0xE0C060, GAP = 8, HIGH = 10, WIDTH = 210;

    private Rows() {
    }

    /** A row by its key, its value's words filled in with args. */
    public static MutableComponent row(String key, Object... args) {
        return named(Component.translatable("concord.row." + key), value(key, args));
    }

    /** A key's value alone, for a row whose label is a name. */
    public static MutableComponent value(String key, Object... args) {
        return Component.translatable("concord.row." + key + ".value", args);
    }

    /** A row whose label is a name: a villager, a good. */
    public static MutableComponent named(Component label, Component value) {
        return Component.translatable(ROW, label, value);
    }

    public static MutableComponent named(String label, Component value) {
        return named(Component.literal(label), value);
    }

    /** What the rows under it are about. */
    public static MutableComponent title(Component name) {
        return name.copy().withColor(GOLD);
    }

    /** A name as a label starts: "salt" as "Salt". */
    public static Component label(Component name) {
        String s = name.getString();
        return Component.literal(s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1));
    }

    /** "1.25": what something's multiplied by. */
    public static String times(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterClientTooltipComponentFactoriesEvent.class, e -> e.register(Block.class, Drawn::new));
        NeoForge.EVENT_BUS.addListener(RenderTooltipEvent.GatherComponents.class, Rows::gather);
    }

    private record Row(Component label, Component value, int colour) {
    }

    /** Rows with no other line between them, and how wide the labels are in the whole tooltip. */
    private record Block(List<Row> rows, int labels) implements TooltipComponent {
    }

    private static Row read(FormattedText line) {
        if (!(line instanceof Component c) || !(c.getContents() instanceof TranslatableContents t) || !t.getKey().equals(ROW)) return null;
        TextColor colour = c.getStyle().getColor();
        return new Row((Component) t.getArgs()[0], (Component) t.getArgs()[1], colour == null ? WHITE : 0xFF000000 | colour.getValue());
    }

    /** Any tooltip about to be drawn: its rows become blocks of two columns. */
    private static void gather(RenderTooltipEvent.GatherComponents event) {
        List<Either<FormattedText, TooltipComponent>> lines = event.getTooltipElements();
        Font font = Minecraft.getInstance().font;
        int labels = 0;
        for (var line : lines) {
            Row r = line.left().map(Rows::read).orElse(null);
            if (r != null) labels = Math.max(labels, font.width(r.label()));
        }
        if (labels == 0) return;
        List<Either<FormattedText, TooltipComponent>> out = new ArrayList<>();
        List<Row> run = new ArrayList<>();
        for (var line : lines) {
            Row r = line.left().map(Rows::read).orElse(null);
            if (r != null) {
                run.add(r);
                continue;
            }
            if (!run.isEmpty()) out.add(Either.right(new Block(List.copyOf(run), labels)));
            run.clear();
            out.add(line);
        }
        if (!run.isEmpty()) out.add(Either.right(new Block(List.copyOf(run), labels)));
        lines.clear();
        lines.addAll(out);
    }

    private static final class Drawn implements ClientTooltipComponent {
        private record Line(FormattedCharSequence text, int x, int y, int colour) {
        }

        private final List<Line> lines = new ArrayList<>();
        private int width, height;

        Drawn(Block block) {
            Font font = Minecraft.getInstance().font;
            int x = block.labels() + GAP;
            for (Row r : block.rows()) {
                lines.add(new Line(r.label().getVisualOrderText(), 0, height, GREY));
                // Wrapped under itself; a row with nothing to say still has its line.
                List<FormattedCharSequence> value = font.split(r.value(), Math.max(80, WIDTH - x));
                for (FormattedCharSequence line : value) {
                    lines.add(new Line(line, x, height, r.colour()));
                    width = Math.max(width, x + font.width(line));
                    height += HIGH;
                }
                if (value.isEmpty()) {
                    width = Math.max(width, block.labels());
                    height += HIGH;
                }
            }
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public int getWidth(Font font) {
            return width;
        }

        @Override
        public void renderImage(Font font, int x, int y, GuiGraphics g) {
            for (Line l : lines) g.drawString(font, l.text(), x + l.x(), y + l.y(), l.colour());
        }
    }
}
