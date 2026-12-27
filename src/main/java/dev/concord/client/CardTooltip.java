package dev.concord.client;

import com.mojang.datafixers.util.Either;
import dev.concord.item.Card;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;

/** An item's card drawn in its tooltip, under its name: what it is, its facts in two columns, how it's used. */
public final class CardTooltip implements ClientTooltipComponent {
    private static final int GREY = 0xFFA0A0A0, WHITE = 0xFFFFFFFF, GOLD = 0xFFE0C060, GAP = 8, ROW = 10, BREAK = 3;
    /** As wide as a tooltip's card gets. */
    private static final int WIDTH = 210;

    private record Line(FormattedCharSequence text, int x, int y, int colour) {
    }

    private final List<Line> lines = new ArrayList<>();
    private final int most;
    private int width, height;

    /** A card no wider than most: in the journal's index too (IndexPage). */
    CardTooltip(Card card, int most) {
        this.most = most;
        Font font = net.minecraft.client.Minecraft.getInstance().font;
        if (I18n.exists(card.what())) add(font, Component.translatable(card.what()), 0, GREY);
        if (!card.rows().isEmpty()) {
            gap();
            int labels = 0;
            for (Card.Row r : card.rows()) labels = Math.max(labels, font.width(Component.translatable(r.fact().key())));
            for (Card.Row r : card.rows()) {
                lines.add(new Line(Component.translatable(r.fact().key()).getVisualOrderText(), 0, height, GREY));
                add(font, r.value(), labels + GAP, WHITE);
            }
        }
        if (!card.controls().isEmpty()) {
            gap();
            for (Card.Control c : card.controls()) {
                Component button = Component.literal("[").append(Component.translatable(c.button().key())).append("]");
                lines.add(new Line(button.getVisualOrderText(), 0, height, GOLD));
                add(font, c.does(), font.width(button) + 4, GREY);
            }
        }
    }

    private void gap() {
        if (height > 0) height += BREAK;
    }

    /** Text from a column on, wrapped under itself. */
    private void add(Font font, Component text, int x, int colour) {
        for (FormattedCharSequence line : font.split(text, Math.max(40, most - x))) {
            lines.add(new Line(line, x, height, colour));
            width = Math.max(width, x + font.width(line));
            height += ROW;
        }
    }

    static void register(IEventBus modBus) {
        dev.concord.client.ui.Rows.register(modBus);
        modBus.addListener(RegisterClientTooltipComponentFactoriesEvent.class, e -> e.register(Card.class, c -> new CardTooltip(c, WIDTH)));
        NeoForge.EVENT_BUS.addListener(RenderTooltipEvent.GatherComponents.class, CardTooltip::gather);
    }

    /** Under the name, and the formula where there is one (ConcordClient.onItemTooltip). */
    private static void gather(RenderTooltipEvent.GatherComponents event) {
        Card card = event.getItemStack().isEmpty() ? null : Card.of(event.getItemStack());
        if (card == null || card.rows().isEmpty() && card.controls().isEmpty() && !I18n.exists(card.what())) return;
        int at = 1 + (ConcordClient.formula(event.getItemStack()) == null ? 0 : 1);
        event.getTooltipElements().add(Math.min(at, event.getTooltipElements().size()), Either.right(card.inTooltip()));
    }

    @Override
    public int getHeight() {
        return height + 2;
    }

    @Override
    public int getWidth(Font font) {
        return width;
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics g) {
        draw(font, x, y, g);
    }

    void draw(Font font, int x, int y, GuiGraphics g) {
        for (Line l : lines) g.drawString(font, l.text(), x + l.x(), y + l.y(), l.colour());
    }
}
