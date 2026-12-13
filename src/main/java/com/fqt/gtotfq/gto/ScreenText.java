package com.fqt.gtotfq.gto;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.IntSupplier;

/**
 * The texts drawn in one frame of GTO's book, with their place on the screen. The book's classes
 * are renamed in every release, so what it draws is the only dependable sign of what it shows.
 */
public final class ScreenText {
    /** One drawn piece of text in GUI pixels; {@code scale} is its size relative to normal text. */
    public record Piece(String text, float x, float y, float scale) {}

    /**
     * A title to draw in another language: the name of an item, which must keep its real name
     * everywhere else in the game.
     *
     * @param original the piece as the book draws it
     */
    public record Title(Piece original, String text) {
        boolean isAt(Piece piece) {
            return piece.text.equals(original.text) && Math.abs(piece.x - original.x) < 1 && Math.abs(piece.y - original.y) < 1;
        }

        /** How far the new text starts to the right of the old one; titles are centred. */
        public float shift(Font font) { return (font.width(original.text) - font.width(text)) / 2f; }

        public FormattedCharSequence styled(Style style) { return FormattedCharSequence.forward(text, style); }
    }

    private static final int MAX_PIECES = 4000;
    private static List<Piece> pieces;
    private static Title title;

    private ScreenText() {}

    /** Starts recording; only used on the render thread. */
    static void begin() { pieces = new ArrayList<>(); }

    static List<Piece> end() {
        List<Piece> result = pieces == null ? List.of() : List.copyOf(new LinkedHashSet<>(pieces));
        pieces = null;
        return result;
    }

    /** Takes effect in the next frame; null draws everything as it is. */
    static void translateTitle(Title translated) { title = translated; }

    public static boolean isRecording() { return pieces != null; }

    /** Draws something of the mod's own, which says nothing about the book. */
    public static int unnoted(IntSupplier drawing) {
        List<Piece> kept = pieces;
        pieces = null;
        try {
            return drawing.getAsInt();
        } finally {
            pieces = kept;
        }
    }

    public static Title add(FormattedCharSequence text, float x, float y, Matrix4f matrix) {
        StringBuilder plain = new StringBuilder();
        text.accept((index, style, codePoint) -> {
            plain.appendCodePoint(codePoint);
            return true;
        });
        return add(plain.toString(), x, y, matrix);
    }

    /** Notes the text; returns what to draw instead of it, or null. */
    public static Title add(String text, float x, float y, Matrix4f matrix) {
        if (text == null || text.isBlank() || pieces == null || pieces.size() >= MAX_PIECES) return null;
        float screenX = matrix.m00() * x + matrix.m10() * y + matrix.m30();
        float screenY = matrix.m01() * x + matrix.m11() * y + matrix.m31();
        Piece piece = new Piece(text.replaceAll("§.", ""), screenX, screenY, matrix.m11());
        pieces.add(piece);
        return title != null && title.isAt(piece) ? title : null;
    }
}
