package dev.concord.client;

import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Split;
import dev.concord.client.ui.UiContext;
import dev.concord.item.Card;
import dev.concord.sim.Index;
import dev.concord.sim.Journal;
import dev.concord.sim.Techs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The journal's index (sim/Index; the owner's ask and layout, 2026-12-27): every block and item, searched by
 * its name and its words, beside the one picked: its card as its tooltip has it, more about it, what goes
 * with it and the entries that speak of it. What isn't researched yet is grey and says its tech, but reads
 * the same: it's for planning ahead by.
 */
final class IndexPage implements Page {
    static final String PATH = "index";
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF808080, GOLD = 0xFFE0C060, ORANGE = 0xFFE0A040, HEADING = 0xFFFFD27F,
            ROW = 14, SEARCH = 20;
    /** A link to a journal entry: this, its topic, a slash and its id. */
    private static final String ENTRY = "entry/";

    /** Something in the index: its item, what its words are kept under, its heading, and all that's said of it (lower case). */
    private record Thing(Item item, ItemStack stack, String id, String key, String section, String name, String words) {
        String tech() {
            return Techs.unlocking(id).map(Techs.Tech::id).orElse("");
        }
    }

    /** A row of the list: a heading (thing null) or a thing. */
    private record Row(String section, Thing thing) {
    }

    private final Split split = new Split("journal:index", Split.Keep.LEFT, 150, 100, 140, 10);
    private final Folds folds = Folds.open();
    private final RichText text = new RichText();
    private final List<Thing> things = new ArrayList<>();
    private final Supplier<Set<String>> researched;
    private String query = "";
    private Thing picked;
    private CardTooltip card;
    private int cardWidth;
    private int listScroll, listMost, scroll, most;
    private boolean reveal;
    /** The picked one's button is there. */
    private boolean makes;

    IndexPage(Supplier<Set<String>> researched) {
        this.researched = researched;
        for (var e : Index.SECTIONS.entrySet()) {
            if (!shown(e.getKey())) continue;
            for (String key : e.getValue()) {
                for (Item item : BuiltInRegistries.ITEM) {
                    Card c = Card.of(new ItemStack(item));
                    if (c != null && c.key().equals(key)) things.add(thing(item, c, e.getKey()));
                }
            }
        }
        if (!things.isEmpty()) pick(things.get(0));
    }

    /** Whether this player's shown a heading: the creative things are only for operators. */
    private static boolean shown(String section) {
        var player = Minecraft.getInstance().player;
        return !section.equals(Index.CREATIVE) || player != null && player.hasPermissions(2);
    }

    /** Whether an item has a page, for this player. */
    static boolean has(Item item) {
        Card c = Card.of(new ItemStack(item));
        String section = c == null ? null : Index.section(Index.key(c.key()));
        return section != null && shown(section);
    }

    /** Whether there's any way to make the one picked, for the button under it. */
    private boolean made() {
        return picked != null && !picked.section().equals(Index.CREATIVE) && RichText.made(picked.stack());
    }

    private static Thing thing(Item item, Card c, String section) {
        ItemStack stack = new ItemStack(item);
        String name = stack.getHoverName().getString(), id = BuiltInRegistries.ITEM.getKey(item).toString();
        StringBuilder words = new StringBuilder(name);
        if (I18n.exists(c.what())) words.append('\n').append(RichText.lang(c.what()));
        for (Card.Row r : c.rows()) words.append('\n').append(RichText.lang(r.fact().key())).append(' ').append(r.value().getString());
        for (Card.Control k : c.controls()) words.append('\n').append(k.does().getString());
        if (I18n.exists(c.what() + ".more")) words.append('\n').append(RichText.plain(RichText.raw(c.what() + ".more")));
        Techs.unlocking(id).ifPresent(t -> words.append('\n').append(RichText.lang("concord.tech." + t.id())));
        return new Thing(item, stack, id, c.key(), section, name, words.toString().toLowerCase(Locale.ROOT));
    }

    private void pick(Thing t) {
        picked = t;
        card = null;
        scroll = 0;
    }

    /** An item's id: its page, found and shown in the list. */
    @Override
    public void focus(String id) {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        Card c = Card.of(new ItemStack(item));
        if (c == null) return;
        String key = Index.key(c.key());
        Thing found = null;
        for (Thing t : things) {
            if (t.item() == item) found = t;
            else if (found == null && t.key().equals(key)) found = t;
        }
        if (found == null) return;
        query = "";
        pick(found);
        folds.set(found.section(), true);
        reveal = true;
    }

    private boolean locked(Thing t) {
        String tech = t.tech();
        return !tech.isEmpty() && !researched.get().contains(tech);
    }

    private List<Row> rows() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Row> out = new ArrayList<>();
        for (String section : Index.SECTIONS.keySet()) {
            List<Row> of = new ArrayList<>();
            for (Thing t : things) if (t.section().equals(section) && matches(t, q)) of.add(new Row(section, t));
            if (of.isEmpty()) continue;
            out.add(new Row(section, null));
            if (!q.isEmpty() || folds.isOpen(section)) out.addAll(of);
        }
        return out;
    }

    /** Every word searched for is somewhere in its own. */
    private static boolean matches(Thing t, String q) {
        for (String word : q.split("\\s+")) if (!t.words().contains(word)) return false;
        return true;
    }

    private Rect list(Rect area) {
        Rect l = split.left(area);
        return new Rect(l.x(), l.y() + SEARCH, l.w(), l.h() - SEARCH);
    }

    private static Rect button(Rect right) {
        return new Rect(right.x(), right.bottom() - 20, Math.min(110, right.w()), 20);
    }

    @Override
    public void init(UiContext ui, Rect area) {
        Rect left = split.left(area);
        EditBox search = ui.add(new EditBox(ui.font(), left.x(), left.y(), left.w() - 4, 14, Component.translatable("concord.journal.index.search")));
        search.setHint(Component.translatable("concord.journal.index.search").withColor(GREY));
        search.setValue(query);
        search.setResponder(s -> {
            query = s;
            listScroll = 0;
        });
        makes = made();
        if (!makes) return;
        Rect b = button(split.right(area));
        ui.add(FlatButton.of(Component.translatable("concord.journal.index.made"), x -> RichText.recipe(picked.stack())).bounds(b.x(), b.y(), b.w(), b.h()).build());
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect area) {
        split.render(g, area, ui.mouseX(), ui.mouseY());
        Rect r = list(area);
        List<Row> rows = rows();
        listMost = Math.max(0, rows.size() * ROW - r.h());
        if (reveal) {
            reveal = false;
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).thing() == picked) listScroll = i * ROW - r.h() / 2;
        }
        listScroll = Math.max(0, Math.min(listMost, listScroll));
        if (rows.isEmpty()) Page.wrapped(g, ui.font(), Component.translatable("concord.journal.index.none"), r.x(), r.y() + 2, r.w() - 4, GREY);
        g.enableScissor(r.x() - 2, r.y(), r.right(), r.bottom());
        int y = r.y() - listScroll;
        for (Row row : rows) {
            if (y > r.y() - ROW && y < r.bottom()) {
                Thing t = row.thing();
                if (t == null) {
                    g.drawString(ui.font(), folds.label(query.isBlank() ? row.section() : "", RichText.lang("concord.journal.index." + row.section())), r.x(), y + 3, HEADING);
                } else {
                    boolean over = r.contains(ui.mouseX(), ui.mouseY()) && ui.mouseY() >= y && ui.mouseY() < y + ROW;
                    if (t == picked || over) g.fill(r.x() - 2, y, r.right() - 4, y + ROW, t == picked ? 0x30FFFFFF : 0x18FFFFFF);
                    g.pose().pushPose();
                    g.pose().translate(r.x() + 6, y + 1, 0);
                    g.pose().scale(0.75f, 0.75f, 1);
                    g.renderItem(t.stack(), 0, 0);
                    g.pose().popPose();
                    ui.text(g, t.stack().getHoverName(), r.x() + 21, y + 3, r.w() - 27, locked(t) ? DIM : WHITE);
                }
            }
            y += ROW;
        }
        g.disableScissor();
        RichText.bar(g, r.right(), r.y(), r.bottom(), listScroll, listMost);
        if (picked != null) detail(g, ui, split.right(area));
    }

    private void detail(GuiGraphics g, UiContext ui, Rect r) {
        var font = ui.font();
        Thing t = picked;
        int x = r.x(), w = r.w() - 6, top = r.y() + 20, bottom = makes ? r.bottom() - 26 : r.bottom();
        g.renderItem(t.stack(), x, r.y());
        ui.text(g, t.stack().getHoverName(), x + 20, r.y() + 4, w - 20, GOLD);
        if (card == null || cardWidth != w) {
            card = new CardTooltip(Card.of(t.stack()), w);
            cardWidth = w;
        }
        g.enableScissor(x, top, r.right(), bottom);
        text.clear(top, bottom);
        int y = top - scroll;
        if (locked(t)) y = text.lines(g, font, Component.translatable("concord.journal.locked", Component.translatable("concord.tech." + t.tech())), x, y, w, ORANGE) + 4;
        card.draw(font, x, y, g);
        y += card.getHeight() + 6;
        String more = "concord.card." + t.key() + ".more";
        if (I18n.exists(more)) for (String para : RichText.raw(more).split("\n")) y = text.lines(g, font, RichText.rich(para), x, y, w, WHITE) + 5;
        y = links(g, ui, "concord.journal.index.also", alongside(t), x, y, w);
        y = links(g, ui, "concord.journal.index.entries", entries(t), x, y, w);
        g.disableScissor();
        most = Math.max(0, y + scroll - bottom);
        scroll = Math.min(scroll, most);
        RichText.bar(g, r.right(), top, bottom, scroll, most);
    }

    private int links(GuiGraphics g, UiContext ui, String label, List<Component> to, int x, int y, int w) {
        if (to.isEmpty()) return y;
        MutableComponent line = Component.translatable(label).withColor(GREY).append(" ");
        for (int i = 0; i < to.size(); i++) line.append(i == 0 ? "" : ", ").append(to.get(i));
        return text.lines(g, ui.font(), line, x, y, w, WHITE) + 5;
    }

    private List<Component> alongside(Thing t) {
        List<Component> out = new ArrayList<>();
        for (String key : Index.alongside(t.key())) {
            for (Thing o : things) {
                if (!o.key().equals(key)) continue;
                out.add(RichText.to(o.name(), o.id()).withColor(WHITE));
                break; // one make of it will do
            }
        }
        return out;
    }

    /** The journal's open entries that link to it. */
    private List<Component> entries(Thing t) {
        List<Component> out = new ArrayList<>();
        for (Journal.Topic topic : Journal.TOPICS) {
            if (!Journal.shown(topic, researched.get())) continue;
            for (Journal.Entry e : topic.entries()) {
                String key = "concord.journal.entry." + e.id();
                if (!Journal.open(e, researched.get())) continue;
                boolean speaks = I18n.exists(key + ".why") && RichText.lang(key + ".why").contains("|" + t.id() + "]");
                for (int i = 1; !speaks && I18n.exists(key + ".todo." + i); i++) speaks = RichText.lang(key + ".todo." + i).contains("|" + t.id() + "]");
                if (speaks) out.add(RichText.to(RichText.lang(key), ENTRY + topic.id() + "/" + e.id()).withColor(WHITE));
            }
        }
        return out;
    }

    @Override
    public boolean click(UiContext ui, Rect area, double x, double y, int button) {
        if (button != 0) return false;
        if (split.press(area, x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        String to = text.at(ui.font(), x, y);
        if (to != null && split.right(area).contains(x, y)) {
            if (to.startsWith(ENTRY)) {
                String[] at = to.substring(ENTRY.length()).split("/");
                ui.navigate(at[0], at[1]);
            } else if (has(BuiltInRegistries.ITEM.get(ResourceLocation.parse(to)))) {
                focus(to);
                ui.rebuild();
            } else {
                RichText.recipe(new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(to))));
            }
            return true;
        }
        Rect r = list(area);
        List<Row> rows = rows();
        int i = (int) Math.floor((y - r.y() + listScroll) / ROW);
        if (!r.contains(x, y) || i < 0 || i >= rows.size()) return false;
        Row row = rows.get(i);
        if (row.thing() == null) {
            if (query.isBlank()) folds.toggle(row.section());
        } else {
            pick(row.thing());
            ui.rebuild(); // its button, if it has one
        }
        return true;
    }

    @Override
    public boolean scroll(UiContext ui, Rect area, double x, double y, double amount) {
        if (split.right(area).contains(x, y)) {
            scroll = (int) Math.max(0, Math.min(most, scroll - amount * 20));
            return true;
        }
        if (!list(area).contains(x, y)) return false;
        listScroll = (int) Math.max(0, Math.min(listMost, listScroll - amount * ROW * 2));
        return true;
    }

    @Override
    public boolean drag(UiContext ui, Rect area, double x, double y) {
        return split.drag(area, x);
    }

    @Override
    public boolean release(UiContext ui, Rect area) {
        if (!split.release()) return false;
        ui.rebuild();
        return true;
    }
}
