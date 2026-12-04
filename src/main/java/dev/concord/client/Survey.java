package dev.concord.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.function.Consumer;

/**
 * A survey view of the claim map: one thing shaded over the whole map (deposits, wind, ground water),
 * with its own panel in the Survey tab (what it's showing, its key) and its own lines for the chunk
 * under the mouse. One is on at a time. To add one: implement this and put it in ALL; the screen
 * needs nothing more.
 */
public interface Survey {
    /** Every view, in the order the Survey tab lists them. */
    List<Survey> ALL = List.of(new DepositSurvey(), new WindSurvey(), new WaterSurvey(), new HumiditySurvey());

    /** The view by its id, or null. */
    static Survey of(String id) {
        for (Survey s : ALL) if (s.id().equals(id)) return s;
        return null;
    }

    /** The map square on screen and the chunks it shows: n across, round the centre chunk. */
    record Area(int x, int y, int size, long centre, int radius) {
        public int n() {
            return 2 * radius + 1;
        }

        /** The chunk at a column and row of the square. */
        public ChunkPos chunk(int cx, int cz) {
            ChunkPos c = new ChunkPos(centre);
            return new ChunkPos(c.x - radius + cx, c.z - radius + cz);
        }
    }

    /** Its name is the lang key concord.screen.map.view.ID. */
    String id();

    /** Asks the server for its map, this many chunks out. */
    void request(int radius);

    /** Draws its layer over the map square, if what it has is for this area. */
    void draw(GuiGraphics g, Area area);

    /** Adds its panel's buttons (the panel's top left corner and width); rebuild builds the screen's widgets again. */
    default void widgets(Consumer<AbstractWidget> add, Runnable rebuild, int x, int y, int w) {
    }

    /** Draws its panel; hands back how high it was. */
    int panel(GuiGraphics g, Font font, int x, int y, int w);

    /** A click on its panel; true if it took it. */
    default boolean click(Font font, int x, int y, int w, double mouseX, double mouseY) {
        return false;
    }

    /** Adds its lines about the chunk under the mouse (its column and row in the area). */
    void hover(Area area, int cx, int cz, double mouseX, double mouseY, List<Component> lines);

    /** Lets go of its textures. */
    void close();
}
