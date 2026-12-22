package dev.concord.client;

import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.ShellScreen;
import dev.concord.client.ui.Sidebar;
import dev.concord.client.ui.Split;
import dev.concord.client.ui.UiContext;
import dev.concord.network.JournalAskPayload;
import dev.concord.network.JournalPayload;
import dev.concord.sim.Journal;
import dev.concord.sim.Techs;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The journal (sim/Journal; the owner's ask and layout, 2026-12-11): topics down the side by age, each a
 * page of its entries beside the one picked: why it matters, its tasks ticked by the game, a suggested
 * to-do list, and its structure to look at. A blue "!" is an entry open and unread, an orange dot one
 * underway, a green tick one done; a topic wears its entries' first of those. A topic shows once its
 * first tech is researched; the entries past it are grey until theirs are.
 */
public class JournalScreen extends ShellScreen {
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, GOLD = 0xFFE0C060,
            BLUE = 0xFF5AA0FF, ORANGE = 0xFFE0A040, GREEN = 0xFF60C060, ROW = 12;
    private static String lastPath;
    /** Where the journal stands, as the server last said. */
    private static Set<String> researched = Set.of(), read = Set.of(), done = Set.of();
    private int ticks;

    public JournalScreen() {
        super(Component.translatable("concord.journal"), lastPath);
    }

    /** New word from the server: kept, and an open journal brought up to it. */
    public static void got(JournalPayload payload) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        JournalScreen open = mc.screen instanceof JournalScreen s ? s : null;
        String before = open == null ? "" : open.shapeKey();
        researched = new HashSet<>(payload.researched());
        read = new HashSet<>(payload.read());
        done = new HashSet<>(payload.done());
        if (open != null) open.dataChanged(before);
    }

    @Override
    public void tick() {
        lastPath = path();
        if (++ticks % 20 == 0) PacketDistributor.sendToServer(new JournalAskPayload(""));
    }

    private static MutableComponent marked(Journal.Mark mark, Component name) {
        return switch (mark) {
            case NEW -> Component.literal("! ").withColor(BLUE).append(name.copy().withColor(WHITE));
            case UNDERWAY -> Component.literal("• ").withColor(ORANGE).append(name.copy().withColor(WHITE));
            case DONE -> Component.literal("✔ ").withColor(GREEN).append(name.copy().withColor(GREY));
            case LOCKED -> Component.literal("  ").append(name.copy().withColor(DIM));
        };
    }

    private static Techs.Age age(Journal.Topic t) {
        return t.tech().isEmpty() ? Techs.Age.values()[0] : Techs.age(t.tech());
    }

    @Override
    protected List<Sidebar.Node> tree() {
        List<Sidebar.Node> out = new ArrayList<>();
        for (Techs.Age age : Techs.Age.values()) {
            boolean any = false;
            for (Journal.Topic t : Journal.TOPICS) {
                if (age(t) != age || !Journal.shown(t, researched)) continue;
                if (!any) out.add(Sidebar.Node.group(age.key(), Component.translatable("concord.age." + age.key())));
                any = true;
                out.add(Sidebar.Node.page(t.id(), marked(Journal.mark(t, researched, read, done),
                        Component.translatable("concord.journal.topic." + t.id())), age.key()));
            }
        }
        return out;
    }

    @Override
    protected Page createPage(String path) {
        for (Journal.Topic t : Journal.TOPICS) if (t.id().equals(path)) return new TopicPage(t);
        return null;
    }

    @Override
    protected void footer(int y) {
        add(FlatButton.of(Component.translatable("gui.done"), b -> onClose()).bounds(width / 2 - 40, y, 80, 20).build());
    }

    /** A topic: its entries down the left, the one picked on the right. */
    private final class TopicPage implements Page {
        private final Journal.Topic topic;
        private final Split split;
        private String picked;
        private int scroll, most;
        private final Set<String> asked = new HashSet<>();

        TopicPage(Journal.Topic topic) {
            this.topic = topic;
            this.split = new Split("journal:" + topic.id(), Split.Keep.LEFT, 130, 90, 140, 10);
        }

        private Journal.Entry entry() {
            for (Journal.Entry e : topic.entries()) if (e.id().equals(picked)) return e;
            // None picked: the first that's open and not done, else the first.
            for (Journal.Entry e : topic.entries()) {
                Journal.Mark m = Journal.mark(e, researched, read, done);
                if (m == Journal.Mark.NEW || m == Journal.Mark.UNDERWAY) return e;
            }
            return topic.entries().get(0);
        }

        private Rect button(Rect right) {
            return new Rect(right.x(), right.bottom() - 20, Math.min(110, right.w()), 20);
        }

        private boolean shows(Journal.Entry e) {
            return !e.structure().isEmpty() && Journal.open(e, researched)
                    && dev.concord.structure.Examples.all().stream().anyMatch(x -> x.id().equals(e.structure()));
        }

        @Override
        public void init(UiContext ui, Rect area) {
            Journal.Entry e = entry();
            if (!shows(e)) return;
            Rect b = button(split.right(area));
            ui.add(FlatButton.of(Component.translatable("concord.journal.structure"), x -> {
                for (var ex : dev.concord.structure.Examples.all()) {
                    if (!ex.id().equals(e.structure())) continue;
                    net.minecraft.client.Minecraft.getInstance().setScreen(new StructureScreen(ex, JournalScreen.this));
                    return;
                }
            }).bounds(b.x(), b.y(), b.w(), b.h()).build());
        }

        @Override
        public String widgetKey() {
            Journal.Entry e = entry();
            return e.id() + shows(e);
        }

        @Override
        public void render(GuiGraphics g, UiContext ui, Rect area) {
            Rect left = split.left(area), right = split.right(area);
            split.render(g, area, ui.mouseX(), ui.mouseY());
            Journal.Entry on = entry();
            int y = left.y();
            for (Journal.Entry e : topic.entries()) {
                if (e == on) g.fill(left.x() - 2, y - 2, left.right(), y + ROW - 2, 0x30FFFFFF);
                ui.text(g, marked(Journal.mark(e, researched, read, done), Component.translatable("concord.journal.entry." + e.id())), left.x(), y, left.w() - 2, WHITE);
                y += ROW;
            }
            detail(g, ui, right, on);
        }

        /** An entry's words as written: a "40%" in them is no format. */
        private static String raw(String key) {
            return dev.concord.sim.JournalFigures.fill(net.minecraft.locale.Language.getInstance().getOrDefault(key));
        }

        /** A line as drawn: where, and its text (for the item under the mouse). */
        private record Line(net.minecraft.util.FormattedCharSequence text, int x, int y) {
        }

        private final List<Line> drawn = new ArrayList<>();
        private int clipTop, clipBottom;

        private static boolean jei() {
            return net.neoforged.fml.ModList.get().isLoaded("jei");
        }

        /** An item's name as a link to how it's made (underlined, with JEI there; else plain). */
        private static MutableComponent link(String label, String item) {
            MutableComponent c = Component.literal(label);
            return jei() && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(item)) ? c.withStyle(s -> s.withUnderlined(true).withInsertion(item)) : c;
        }

        private static final java.util.regex.Pattern ITEM = java.util.regex.Pattern.compile("\\[([^\\[\\]|]+)\\|([a-z_]+:[a-z_0-9]+)]");

        /** An entry's words with their items as links: "[quern|concord:quern]" reads "quern". */
        private static Component rich(String text) {
            MutableComponent out = Component.empty();
            var m = ITEM.matcher(text);
            int at = 0;
            while (m.find()) {
                out.append(text.substring(at, m.start())).append(link(m.group(1), m.group(2)));
                at = m.end();
            }
            return out.append(text.substring(at));
        }

        /** Text wrapped to a width, its lines remembered; the y under it. A link under the mouse is lit. */
        private int lines(GuiGraphics g, UiContext ui, Component text, int x, int y, int w, int colour) {
            for (var line : ui.font().split(text, w)) {
                g.drawString(ui.font(), line, x, y, colour);
                drawn.add(new Line(line, x, y));
                y += 10;
            }
            return y;
        }

        /** The item whose name is under a point, or null. */
        private String itemAt(net.minecraft.client.gui.Font font, double mx, double my) {
            if (my < clipTop || my >= clipBottom) return null;
            for (Line l : drawn) {
                if (my < l.y() - 1 || my >= l.y() + 9 || mx < l.x()) continue;
                var style = font.getSplitter().componentStyleAtWidth(l.text(), (int) (mx - l.x()));
                return style == null ? null : style.getInsertion();
            }
            return null;
        }

        /** A structure's name, a link to its controller where it has an example (so a structure task reads as a held item's does). */
        private Component formed(String structure) {
            String name = Component.translatable("concord.example." + structure).getString();
            for (var ex : dev.concord.structure.Examples.all()) {
                if (ex.id().equals(structure) && ex.icon() != null) return link(name, BuiltInRegistries.ITEM.getKey(ex.icon()).toString());
            }
            return Component.literal(name);
        }

        private Component name(Journal.Task t) {
            Component what = switch (t.kind()) {
                case RESEARCH -> Component.translatable("concord.tech." + t.what());
                case FORM -> formed(t.what());
                default -> link(BuiltInRegistries.ITEM.get(ResourceLocation.parse(t.what())).getDescription().getString(), t.what());
            };
            return Component.translatable("concord.journal.task." + t.kind().name().toLowerCase(java.util.Locale.ROOT), what);
        }

        private void detail(GuiGraphics g, UiContext ui, Rect r, Journal.Entry e) {
            var font = ui.font();
            Journal.Mark mark = Journal.mark(e, researched, read, done);
            // Shown is read: the server's told once.
            if (mark == Journal.Mark.NEW && asked.add(e.id())) PacketDistributor.sendToServer(new JournalAskPayload(e.id()));
            int x = r.x(), w = r.w() - 6, bottom = shows(e) ? r.bottom() - 26 : r.bottom();
            ui.text(g, Component.translatable("concord.journal.entry." + e.id()), x, r.y(), w, GOLD);
            int top = r.y() + ROW + 2;
            if (mark == Journal.Mark.LOCKED) {
                Page.wrapped(g, font, Component.translatable("concord.journal.locked", Component.translatable("concord.tech." + e.tech())), x, top, w, DIM);
                return;
            }
            g.enableScissor(x, top, r.right(), bottom);
            drawn.clear();
            clipTop = top;
            clipBottom = bottom;
            int y = top - scroll;
            String why = "concord.journal.entry." + e.id() + ".why";
            if (I18n.exists(why)) {
                for (String para : raw(why).split("\n")) y = lines(g, ui, rich(para), x, y, w, WHITE) + 5;
                y += 3;
            }
            if (!e.tasks().isEmpty()) {
                g.drawString(font, Component.translatable("concord.journal.progress"), x, y, GREY);
                y += ROW;
                for (int i = 0; i < e.tasks().size(); i++) {
                    boolean ok = done.contains(Journal.key(e, i));
                    g.drawString(font, ok ? "✔" : "•", x, y, ok ? GREEN : DIM);
                    y = lines(g, ui, name(e.tasks().get(i)), x + 10, y, w - 10, ok ? GREY : WHITE) + 2;
                }
                y += 6;
            }
            String todo = "concord.journal.entry." + e.id() + ".todo.";
            if (I18n.exists(todo + 1)) {
                g.drawString(font, Component.translatable("concord.journal.suggested"), x, y, GREY);
                y += ROW;
                for (int i = 1; I18n.exists(todo + i); i++) {
                    g.drawString(font, "-", x, y, DIM);
                    y = lines(g, ui, rich(raw(todo + i)), x + 10, y, w - 10, WHITE) + 2;
                }
            }
            g.disableScissor();
            String over = itemAt(font, ui.mouseX(), ui.mouseY());
            if (over != null) ui.tooltip(List.of(Component.translatable("concord.journal.recipe")));
            most = Math.max(0, y + scroll - bottom);
            scroll = Math.min(scroll, most);
            if (most > 0) {
                int track = bottom - top, len = Math.max(8, track * track / (track + most)), at = (track - len) * scroll / most;
                g.fill(r.right() - 2, top, r.right(), bottom, 0x40FFFFFF);
                g.fill(r.right() - 2, top + at, r.right(), top + at + len, 0xFFA0A0A0);
            }
        }

        @Override
        public boolean click(UiContext ui, Rect area, double x, double y, int button) {
            if (button != 0) return false;
            if (split.press(area, x, y)) {
                if (!split.dragging()) ui.rebuild();
                return true;
            }
            String item = itemAt(net.minecraft.client.Minecraft.getInstance().font, x, y);
            if (item != null && jei()) {
                dev.concord.compat.jei.JeiLinks.recipe(new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item))));
                return true;
            }
            Rect left = split.left(area);
            int row = (int) Math.floor((y - left.y() + 2) / ROW);
            if (left.contains(x, y) && row >= 0 && row < topic.entries().size()) {
                picked = topic.entries().get(row).id();
                scroll = 0;
                ui.rebuild();
                return true;
            }
            return false;
        }

        @Override
        public boolean scroll(UiContext ui, Rect area, double x, double y, double amount) {
            if (most <= 0 || !split.right(area).contains(x, y)) return false;
            scroll = (int) Math.max(0, Math.min(most, scroll - amount * 20));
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
}
