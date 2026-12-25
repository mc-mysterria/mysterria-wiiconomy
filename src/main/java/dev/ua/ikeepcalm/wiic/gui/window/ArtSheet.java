package dev.ua.ikeepcalm.wiic.gui.window;

import lombok.AllArgsConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** One window's measures, gui/art/&lt;window&gt;.txt, written by tools/gui/art.py from the art itself. */
class ArtSheet {

    private static final Map<String, ArtSheet> SHEETS = new ConcurrentHashMap<>();

    final Map<String, int[]> boards = new HashMap<>();   // key -> rows, width
    final Map<String, Part> parts = new HashMap<>();
    final Set<Integer> lines = new HashSet<>();
    final Set<Integer> bigs = new HashSet<>();

    static ArtSheet of(String window) {
        return SHEETS.computeIfAbsent(window, ArtSheet::read);
    }

    private static ArtSheet read(String window) {
        ArtSheet sheet = new ArtSheet();
        resource("/gui/art/" + window + ".txt").lines().forEach(sheet::add);
        return sheet;
    }

    static String resource(String file) {
        try (InputStream in = ArtSheet.class.getResourceAsStream(file)) {
            if (in == null) throw new IllegalStateException(file + " is not in the jar");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(file + " cannot be read", e);
        }
    }

    boolean has(String part, int y) {
        return parts.containsKey(part) && parts.get(part).ys.contains(y);
    }

    private void add(String line) {
        String[] w = line.split(" ");
        switch (w[0]) {
            case "board" -> boards.put(w[1], new int[]{Integer.parseInt(w[2]), Integer.parseInt(w[3])});
            case "part" -> parts.put(w[1], new Part(Integer.parseInt(w[2]), Integer.parseInt(w[3]), Integer.parseInt(w[4]),
                    Arrays.stream(w[5].split(",")).map(Integer::valueOf).collect(Collectors.toSet())));
            case "line" -> lines.add(Integer.parseInt(w[1]));
            case "big" -> bigs.add(Integer.parseInt(w[1]));
            default -> throw new IllegalStateException("unknown art line: " + line);
        }
    }

    /** An overlay: its drawing's size, the glyph's advance less one, and the ys it may stand at. */
    @AllArgsConstructor
    static class Part {
        final int width;
        final int height;
        final int ink;
        final Set<Integer> ys;
    }
}
