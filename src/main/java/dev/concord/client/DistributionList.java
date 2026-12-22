package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Popup;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.client.ui.UiContext;
import dev.concord.network.FarmViewPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * A worked structure's Distribution section, for its screen (a farm's, a bakehouse's): each good
 * it gives, with its rules in order. A rule says where to (a dropdown) and how much ("max ▾",
 * "rest ▾", "16 a day ▾", "50% ▾": the ▾ switches kind, a number is typed over by clicking it),
 * and can be moved up or down or removed; "+ destination" adds one. Changes go to the server as
 * RulePayloads, and the structure's next view shows them.
 */
public final class DistributionList {
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, YELLOW = 0xFFE0C060;
    private static final String SELF = dev.concord.sim.logistics.Distribution.SELF;
    private static final List<String> KINDS = List.of("MAX", "REST", "AMOUNT", "SHARE");

    private final Supplier<BlockPos> pos;
    private final Supplier<FarmViewPayload.Sharing> sharing;
    /** What the structure itself is called as a destination ("This farm"): a translation key. */
    private final String selfKey;

    public DistributionList(Supplier<BlockPos> pos, Supplier<FarmViewPayload.Sharing> sharing, String selfKey) {
        this.pos = pos;
        this.sharing = sharing;
        this.selfKey = selfKey;
    }

    /** A row of the Distribution table: a good's heading (index -1), one of its rules, or its "+ destination" (index past the last rule). */
    private record Line(FarmViewPayload.Good good, int index) {
        boolean heading() {
            return index < 0;
        }

        boolean adder() {
            return index >= good.rules().size();
        }

        FarmViewPayload.Rule rule() {
            return good.rules().get(index);
        }
    }

    /** A rule's typed amount: a text box over its cell. */
    private final TitleEdit amountEdit = new TitleEdit(48);

    private final Table<Line> table = new Table<Line>(l -> l.good().id() + "#" + l.index())
            .unselectable()
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.farm.col.to"), 0, this::toCell))
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.farm.col.amount"), 84, this::amountCell)
                    .tip(l -> l.heading() && l.good().leaves() ? List.of(Component.translatable("concord.screen.farm.share.tip.no_rest")) : null))
            .column(Table.Column.<Line>cells(Component.empty(), 14, l -> moveCell(l, -1)).centre())
            .column(Table.Column.<Line>cells(Component.empty(), 14, l -> moveCell(l, 1)).centre())
            .column(Table.Column.<Line>cells(Component.empty(), 14,
                    l -> l.heading() || l.adder() ? Cell.text("", WHITE) : Cell.link("×", Cell.LINK, () -> rule(l, "remove", ""))).centre());

    public void setRows() {
        table.setRows(lines());
    }

    public int height() {
        return table.height();
    }

    public void render(GuiGraphics g, UiContext ui, Rect r) {
        table.render(g, ui, r);
    }

    public boolean click(UiContext ui, Rect r, double x, double y, int button) {
        return table.click(ui, r, x, y, button);
    }

    public boolean scroll(Rect r, double x, double y, double amount) {
        return table.scroll(r, x, y, amount);
    }

    /** The box of an amount being typed, on top of everything else: call after the screen's other drawing. */
    public void renderEdit(GuiGraphics g, int mouseX, int mouseY) {
        amountEdit.renderOpen(g, mouseX, mouseY);
    }

    /** A click while an amount is being typed: in its box it goes to the box (true), anywhere else drops the edit (false: carry on). */
    public boolean editClick(Font font, double x, double y) {
        return amountEdit.editing() && amountEdit.click(font, x, y, "", Component.empty(), 0, v -> {
        });
    }

    private void rule(Line l, String action, String arg) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new dev.concord.network.RulePayload(pos.get(), l.good().id(), Math.max(0, l.index()), action, arg));
    }

    /** An item's name from its id. */
    /** A good's name as the player can read it (a mineral in signs until their colony has read it). */
    public static Component goodName(String id) {
        return ClientState.goodName(id);
    }

    /** A destination's name: the farm itself, a stockpile's own name, or "Stockpile x z". */
    private String placeName(String id) {
        if (id.equals(SELF)) return Component.translatable(selfKey).getString();
        for (FarmViewPayload.Dest d : sharing.get().places()) {
            if (!d.id().equals(id)) continue;
            if (!d.name().isEmpty()) return d.name();
            BlockPos at = BlockPos.of(Long.parseLong(id));
            return Component.translatable("block.concord.stockpile").getString() + " " + at.getX() + " " + at.getZ();
        }
        return Component.translatable("concord.screen.farm.share.gone").getString();
    }

    /** Destinations a good's list doesn't send to yet, and keep (may be null) as well. */
    private List<FarmViewPayload.Dest> free(FarmViewPayload.Good good, String keep) {
        List<FarmViewPayload.Dest> out = new ArrayList<>();
        for (FarmViewPayload.Dest d : sharing.get().places()) {
            if (d.id().equals(keep) || good.rules().stream().noneMatch(r -> r.to().equals(d.id()))) out.add(d);
        }
        return out;
    }

    private List<Component> names(List<FarmViewPayload.Dest> places) {
        List<Component> out = new ArrayList<>();
        for (FarmViewPayload.Dest d : places) out.add(Component.literal(placeName(d.id())));
        return out;
    }

    private Cell toCell(Line l) {
        if (l.heading()) return Cell.named(ClientState.goodIcon(l.good().id()), goodName(l.good().id()), GOLD, 0);
        if (l.adder()) {
            List<FarmViewPayload.Dest> options = free(l.good(), null);
            String label = Component.translatable("concord.screen.farm.share.add").getString();
            return new Cell() {
                public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                    Cell.draw(g, ui, r, align, label, Cell.LINK);
                }

                public int width(net.minecraft.client.gui.Font font) {
                    return font.width(label) + 6;
                }

                public boolean interactive() {
                    return true;
                }

                public void click(UiContext ui, Rect r, double mx, int button) {
                    ui.popup(new Popup(r.x(), r.bottom(), names(options), -1, i -> rule(l, "add", options.get(i).id())));
                }
            };
        }
        String to = l.rule().to();
        List<FarmViewPayload.Dest> options = free(l.good(), to);
        int current = -1;
        for (int i = 0; i < options.size(); i++) if (options.get(i).id().equals(to)) current = i;
        Cell pick = Cell.dropdown(placeName(to), current < 0 ? RED : WHITE, names(options), current, i -> rule(l, "to", options.get(i).id()));
        String n = String.valueOf(l.index() + 1);
        return new Cell() { // the rule's place in the order, then where it sends to
            private Rect inner(Rect r) {
                return r.rightOf(12, 0);
            }

            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                g.drawString(ui.font(), n, r.x() + 2, r.y() + (r.h() - 8) / 2, GREY);
                pick.render(g, ui, inner(r), align);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return 12 + pick.width(font);
            }

            public String full() {
                return pick.full();
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                pick.click(ui, inner(r), mx, button);
            }
        };
    }

    /** "max ▾", "rest ▾", "16 a day ▾", "50% ▾": the ▾ switches kind, a number is typed over by clicking it. */
    private Cell amountCell(Line l) {
        if (l.heading()) {
            return Cell.text(l.good().leaves() ? Component.translatable("concord.screen.farm.share.no_rest").getString() : "", YELLOW);
        }
        if (l.adder()) return Cell.text("", WHITE);
        FarmViewPayload.Rule rule = l.rule();
        boolean typed = rule.kind().equals("AMOUNT") || rule.kind().equals("SHARE");
        String number = rule.kind().equals("SHARE") ? String.valueOf(Math.round(rule.value() * 100)) : String.valueOf((long) rule.value());
        String value = switch (rule.kind()) {
            case "AMOUNT" -> Component.translatable("concord.screen.farm.share.a_day", number).getString();
            case "SHARE" -> number + "%";
            case "REST" -> Component.translatable("concord.screen.farm.share.rest").getString();
            default -> Component.translatable("concord.screen.farm.share.max").getString();
        };
        List<Component> kinds = new ArrayList<>();
        for (String k : KINDS) kinds.add(Component.translatable("concord.screen.farm.share.kind." + k.toLowerCase(Locale.ROOT)));
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                Cell.draw(g, ui, r, align, value + " ▾", WHITE);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(value + " ▾") + 6;
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                if (typed && mx < r.x() + 2 + ui.font().width(value)) {
                    amountEdit.open(ui.font(), r, number, 7, text -> {
                        try {
                            double v = Double.parseDouble(text.replace("%", "").strip());
                            rule(l, "value", String.valueOf(rule.kind().equals("SHARE") ? v / 100 : v));
                        } catch (NumberFormatException e) {
                            // not a number: the rule stays as it was
                        }
                    });
                    return;
                }
                ui.popup(new Popup(r.x(), r.bottom(), kinds, KINDS.indexOf(rule.kind()), i -> rule(l, "kind", KINDS.get(i))));
            }
        };
    }

    /** ▲ or ▼ for a rule that can move that way. */
    private Cell moveCell(Line l, int dir) {
        if (l.heading() || l.adder()) return Cell.text("", WHITE);
        boolean can = dir < 0 ? l.index() > 0 : l.index() < l.good().rules().size() - 1;
        String arrow = dir < 0 ? "▲" : "▼";
        return can ? Cell.link(arrow, Cell.LINK, () -> rule(l, dir < 0 ? "up" : "down", "")) : Cell.text(arrow, 0xFF404040);
    }

    private List<Line> lines() {
        List<Line> out = new ArrayList<>();
        for (FarmViewPayload.Good good : sharing.get().goods()) {
            out.add(new Line(good, -1));
            for (int i = 0; i < good.rules().size(); i++) out.add(new Line(good, i));
            if (!free(good, null).isEmpty()) out.add(new Line(good, good.rules().size()));
        }
        return out;
    }

}
