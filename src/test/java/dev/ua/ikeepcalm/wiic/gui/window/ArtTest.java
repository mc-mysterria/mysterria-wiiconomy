package dev.ua.ikeepcalm.wiic.gui.window;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the titles of a window in every state to its measures (gui/art/&lt;window&gt;.txt): glyphs stay on the board,
 * words keep inside their button and apart from each other and from real items, blocks do not overlap, and nothing
 * the window's own sheet holds goes unused. Writes the titles for tools/gui/check.py (docs/windows.md).
 */
public abstract class ArtTest {

    private static final Pattern TAG = Pattern.compile("<shift:(-?\\d+)>|<glyph:wiic_w_([a-z]+)_(\\w+)>");

    private record Box(String what, int x, int y, int width, int height) {

        boolean meets(Box other) {
            return x < other.x + other.width && other.x < x + width && y < other.y + other.height && other.y < y + height;
        }

        boolean holds(Box other) {
            return x <= other.x && other.x + other.width <= x + width && y <= other.y && other.y + other.height <= y + height;
        }
    }

    private final Set<String> used = new HashSet<>();

    /**
     * @param pictured states by the name of their approved picture
     * @param more     further states, by a name for the error message
     */
    protected void check(String window, Map<String, Art> pictured, Map<String, Art> more) throws IOException {
        pictured.forEach(this::check);
        more.forEach(this::check);

        ArtSheet sheet = ArtSheet.of(window);
        Set<String> unused = new TreeSet<>(sheet.boards.keySet());
        sheet.parts.forEach((name, part) -> part.ys.forEach(y -> unused.add(name + "_" + y)));
        sheet.lines.forEach(y -> unused.add("y" + y));
        sheet.bigs.forEach(y -> unused.add("b" + y));
        unused.removeAll(used);
        assertTrue(unused.isEmpty(), window + " draws what no state shows: " + unused);

        Map<String, JsonObject> titles = new LinkedHashMap<>();
        pictured.forEach((name, art) -> {
            JsonObject json = new JsonObject();
            json.addProperty("rows", art.rows());
            json.add("title", GsonComponentSerializer.gson().serializeToTree(art.component()));
            JsonArray items = new JsonArray();
            art.items().forEach(items::add);
            json.add("items", items);
            titles.put(name, json);
        });
        Path folder = Files.createDirectories(Path.of("build/gui-titles"));
        Files.writeString(folder.resolve(window + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(titles));
    }

    private void check(String state, Art art) {
        List<Box> words = new ArrayList<>();
        walk(state, art, art.component(), new int[]{8}, words);

        Map<Integer, String> owners = new HashMap<>();
        List<Box> blocks = new ArrayList<>();
        art.covered().forEach((key, slots) -> {
            for (int slot : slots) {
                assertTrue(slot >= 0 && slot < 9 * art.rows(), state + ": " + key + " leaves the window at slot " + slot);
                assertEquals(null, owners.put(slot, key), state + ": " + key + " overlaps another block at slot " + slot);
            }
            int first = slots[0], last = slots[slots.length - 1];
            blocks.add(new Box(key, x(first), y(first), x(last) - x(first) + 18, y(last) - y(first) + 18));
        });
        art.items().forEach(slot -> blocks.add(new Box("item " + slot, x(slot) + 1, y(slot) + 1, 16, 16)));

        for (int i = 0; i < words.size(); i++) {
            Box word = words.get(i);
            assertTrue(word.x >= 7 && word.x + word.width <= 175, state + ": " + word + " leaves the window");
            for (Box block : blocks) {
                assertTrue(!block.meets(word) || block.holds(word) && !block.what.startsWith("item"),
                        state + ": " + word + " crosses " + block);
            }
            for (Box other : words.subList(0, i)) {
                boolean shadow = word.what.equals(other.what) && word.x < other.x && word.y < other.y;
                assertTrue(shadow || !word.meets(other), state + ": " + word + " runs into " + other);
            }
        }
    }

    private static int x(int slot) {
        return 7 + 18 * (slot % 9);
    }

    private static int y(int slot) {
        return 17 + 18 * (slot / 9);
    }

    /** Reads a title the way the client does: the cursor starts at the title's x, every glyph and letter moves it. */
    private void walk(String state, Art art, Component part, int[] cursor, List<Box> words) {
        String text = ((TextComponent) part).content();
        String font = part.style().font() == null ? "" : part.style().font().value();
        Matcher tag = TAG.matcher(text);
        if (tag.matches()) {
            cursor[0] += tag.group(1) != null ? Integer.parseInt(tag.group(1))
                    : glyph(state, art, tag.group(2), tag.group(3), cursor[0]) + 1;
        } else if (!text.isEmpty()) {
            int scale = font.startsWith("b") ? 2 : 1;
            if (!font.isEmpty()) used.add(font);
            int y = font.isEmpty() ? 6 : Integer.parseInt(font.substring(1));
            words.add(new Box(text, cursor[0], y, scale * Art.visible(text), scale * 7));
            cursor[0] += scale * Art.visible(text) + 1;
        }
        part.children().forEach(child -> walk(state, art, child, cursor, words));
    }

    private int glyph(String state, Art art, String window, String name, int x) {
        ArtSheet sheet = ArtSheet.of(window);
        if (window.equals(art.window())) used.add(name);
        int ink = sheet.boards.containsKey(name) ? sheet.boards.get(name)[1]
                : sheet.parts.get(name.substring(0, name.lastIndexOf('_'))).ink;
        assertTrue(x >= -7 && x + ink <= 183, state + ": " + name + " at x " + x + " leaves the window");
        return ink;
    }
}
