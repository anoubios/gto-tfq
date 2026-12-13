package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.ScreenText.Piece;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * Where GTO's quest window is, worked out from the texts it draws. Its two headings, "Quest" and
 * "Reward", stand in the middle of the left and the right half; the title is the first line above,
 * or the first two lines if it is long.
 *
 * @param left inner edges of the window, in GUI pixels
 * @param title the lines of the title from top to bottom; empty if the window draws none
 */
public record QuestWindow(float left, float right, float headingY, List<Piece> title) {
    private static final float MIN_WIDTH = 120;
    /** A title of one line is this far above the headings. */
    private static final float TITLE_ABOVE_HEADINGS = 35;
    /** The lines of a longer title stand above and below that height; the next row is lower. */
    private static final float TITLE_SPREAD = 15;

    /** Null when no quest window is open. */
    public static QuestWindow find(List<Piece> pieces, Collection<String> tasks, Collection<String> rewards, ToDoubleFunction<String> textWidth) {
        for (Piece first : pieces) {
            if (!tasks.contains(first.text().strip())) continue;
            for (Piece second : pieces) {
                if (second.x() <= first.x() || Math.abs(second.y() - first.y()) > 1 || !rewards.contains(second.text().strip())) continue;
                double leftCentre = first.x() + textWidth.applyAsDouble(first.text()) * first.scale() / 2;
                double rightCentre = second.x() + textWidth.applyAsDouble(second.text()) * second.scale() / 2;
                double half = rightCentre - leftCentre;
                if (half * 2 < MIN_WIDTH) continue;
                float left = (float) (leftCentre - half / 2);
                float right = (float) (rightCentre + half / 2);
                float titleY = first.y() - TITLE_ABOVE_HEADINGS;
                List<Piece> title = pieces.stream()
                        .filter(piece -> piece.x() >= left && piece.x() < right && Math.abs(piece.y() - titleY) <= TITLE_SPREAD)
                        .sorted(Comparator.comparingDouble(Piece::y)).toList();
                return new QuestWindow(left, right, first.y(), title);
            }
        }
        return null;
    }

    /** The whole title, or null. */
    public String titleText() {
        return title.isEmpty() ? null : title.stream().map(piece -> piece.text().strip()).collect(Collectors.joining(" "));
    }

    /** Height of a line in the middle of the title bar. */
    public float titleY() {
        return title.isEmpty() ? headingY - TITLE_ABOVE_HEADINGS : (title.get(0).y() + title.get(title.size() - 1).y()) / 2;
    }

    /** Where the centred title starts. */
    public float titleLeft() { return (float) title.stream().mapToDouble(Piece::x).min().orElse(right); }

    /** The texts inside the window, without the chapter list and the map behind it. */
    public List<Piece> inside(List<Piece> pieces) {
        float top = title.isEmpty() ? titleY() : title.get(0).y();
        return pieces.stream().filter(piece -> piece.x() >= left - 2 && piece.x() < right && piece.y() >= top - 1).toList();
    }
}
