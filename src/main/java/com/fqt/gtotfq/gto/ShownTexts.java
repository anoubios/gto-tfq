package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.ScreenText.Piece;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Tells whether a part of the book still shows texts from before a change. */
record ShownTexts(Set<String> current, Set<String> old) {

    /**
     * @param displayed the text a line has now
     * @param versions every text it has or had
     */
    static ShownTexts of(Collection<Line> lines, Function<Line, String> displayed, Function<Line, Collection<String>> versions) {
        Set<String> current = new LinkedHashSet<>();
        Set<String> old = new LinkedHashSet<>();
        for (Line line : lines) {
            String now = displayed.apply(line);
            current.addAll(GtoLine.visibleParts(now));
            for (String version : versions.apply(line)) if (!version.equals(now)) old.addAll(GtoLine.visibleParts(version));
        }
        return new ShownTexts(current, old);
    }

    /** One old text is enough: the book lays out a window at once, so it is either old or new. */
    WindowRefresh.View view(List<Piece> pieces) {
        boolean fresh = false;
        for (Piece piece : pieces) {
            String text = piece.text().strip();
            // Texts that don't fit are cut with an ellipsis.
            if (text.endsWith("…") || text.endsWith("⋯")) text = text.substring(0, text.length() - 1).strip();
            if (text.codePoints().filter(Character::isLetterOrDigit).count() < 2) continue;
            if (contains(current, text)) fresh = true;
            else if (contains(old, text)) return WindowRefresh.View.OLD_TEXT;
        }
        return fresh ? WindowRefresh.View.NEW_TEXT : WindowRefresh.View.ABSENT;
    }

    private static boolean contains(Set<String> texts, String part) {
        return texts.stream().anyMatch(text -> text.contains(part));
    }
}
