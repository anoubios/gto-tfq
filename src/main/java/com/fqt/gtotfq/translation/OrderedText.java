package com.fqt.gtotfq.translation;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A sentence cut into runs by gaps that carry something bound to their position: a style, a link,
 * an inserted item name or the border between two JSON components. The sentence is translated as a
 * whole, with markers at the gaps, and cut again at the markers. A translation that lost or
 * reordered a marker is rejected, because its styles and links would land on the wrong words;
 * the caller then translates the runs one by one.
 */
public final class OrderedText {
    public enum Gap {
        /** A style starts; a space next to it belongs to the run before it. */
        OPEN,
        /** A style ends; a space next to it belongs to the run after it. */
        CLOSE,
        /** Shown as text (an item name), so it needs spaces around it like a word. */
        WORD,
        /** A line break. */
        BREAK
    }

    private static final Pattern MARKER = Pattern.compile("\\{\\{m(\\d+)\\}\\}");
    private static final String CLOSING = ",.;:!?)]}»”%…，。；：！？、）】》」』";
    private static final String OPENING = "([{«“（【《「『";

    /** The gaps one marker stands for: both ends belong to it. */
    private record Marker(int from, int to) {}

    private final List<String> runs;
    private final List<Gap> gaps;
    /** Gaps with nothing between them share a marker: the fewer there are, the better a service understands the sentence. */
    private final List<Marker> markers = new ArrayList<>();
    /** The run the marked sentence starts with. */
    private final int first;
    /** The source joins words without spaces, so borders between translated words need one added. */
    private final boolean denseSource;

    public OrderedText(List<String> runs, List<Gap> gaps) {
        this(runs, gaps, false);
    }

    /** @param missingSpaces the source forgets spaces at its borders although its language uses them */
    public OrderedText(List<String> runs, List<Gap> gaps, boolean missingSpaces) {
        if (runs.size() != gaps.size() + 1) throw new IllegalArgumentException("A gap must separate every two runs");
        this.runs = List.copyOf(runs);
        this.gaps = List.copyOf(gaps);
        // Styles at both ends of the sentence need no markers. This is only true if every word has a style:
        // with one marker of a pair left beside plain words, services put words on its wrong side.
        boolean styled = isStyledThroughout();
        first = styled ? 1 : 0;
        int last = styled ? gaps.size() - 1 : gaps.size();
        for (int i = first; i < last; i++) {
            if (i > first && runs.get(i).isBlank()) markers.add(new Marker(markers.remove(markers.size() - 1).from, i));
            else markers.add(new Marker(i, i));
        }
        denseSource = missingSpaces || runs.stream().anyMatch(run -> run.codePoints().anyMatch(OrderedText::isDense));
    }

    /** True for "{one}" and "{one}{two} {three}", where no word is outside a style. */
    private boolean isStyledThroughout() {
        int end = gaps.size();
        if (end < 2 || gaps.get(0) != Gap.OPEN || gaps.get(end - 1) != Gap.CLOSE || !runs.get(end).isBlank()) return false;
        boolean inside = false;
        for (int i = 0; i < end; i++) {
            if (!inside && !runs.get(i).isBlank()) return false;
            if (gaps.get(i) == Gap.OPEN) inside = true;
            else if (gaps.get(i) == Gap.CLOSE) inside = false;
            else if (!inside) return false;
        }
        return true;
    }

    /** True when there is anything to translate at all. */
    public boolean hasLetters() {
        return runs.stream().anyMatch(OrderedText::hasLetters);
    }

    /** The whole sentence with its markers. */
    public String payload() {
        StringBuilder result = new StringBuilder(runs.get(first));
        for (int i = 0; i < markers.size(); i++) {
            Marker marker = markers.get(i);
            String next = runs.get(marker.to + 1);
            boolean spaceInside = runs.subList(marker.from + 1, marker.to + 1).stream().anyMatch(run -> !run.isEmpty());
            if (result.length() > 0 && !next.isEmpty()) {
                int before = result.codePointBefore(result.length());
                int after = next.codePointAt(0);
                // Without the space, a service would read two words as one.
                if (isWord(before) && isWord(after) || spaceInside && !Character.isWhitespace(before) && !Character.isWhitespace(after)) result.append(' ');
            }
            result.append("{{m").append(i).append("}}").append(next);
        }
        return result.toString().strip();
    }

    /** Runs with letters, to translate separately when {@link #split} rejected the whole sentence. */
    public List<String> pieces() {
        return runs.stream().filter(OrderedText::hasLetters).map(String::strip).toList();
    }

    /**
     * All runs translated, with the source's spacing, or null if the markers did not survive.
     * Glossary markers must be resolved before this call.
     */
    public List<String> split(String translated, String targetLanguage) {
        List<String> parts = cut(translated);
        return parts == null ? null : finish(parts, targetLanguage);
    }

    /**
     * For an answer like "use the wrench {{m0}}{{m1}} to turn it": the service left a styled part empty,
     * but its words stand right before it. How many they are is known from the translation of that
     * part alone. Returns null if the sentence cannot be saved this way.
     *
     * @param translatedPieces translations of {@link #pieces()}
     */
    public List<String> repair(String translated, List<String> translatedPieces, String targetLanguage) {
        List<String> parts = cut(translated);
        if (parts == null || writesWithoutSpaces(targetLanguage) || translatedPieces.size() != pieces().size()) return null;
        int piece = 0;
        for (int i = 0; i < parts.size(); i++) {
            int run = runOf(i);
            if (!hasLetters(runs.get(run))) continue;
            String alone = translatedPieces.get(piece++).strip();
            if (i == 0 || !parts.get(i).isBlank() || gaps.get(run - 1) != Gap.OPEN) continue;
            String[] words = parts.get(i - 1).strip().split("\\s+");
            int count = alone.split("\\s+").length;
            if (words.length < count || CLOSING.indexOf(words[words.length - 1].codePointBefore(words[words.length - 1].length())) >= 0) return null;
            List<String> all = List.of(words);
            parts.set(i - 1, String.join(" ", all.subList(0, all.size() - count)) + " ");
            parts.set(i, String.join(" ", all.subList(all.size() - count, all.size())));
        }
        return finish(parts, targetLanguage);
    }

    /** The answer cut at its markers, or null if one is missing or out of order. */
    private List<String> cut(String translated) {
        if (translated == null || translated.isBlank()) return null;
        String text = TextFormatUtils.repairMarkers(translated);
        List<String> parts = new ArrayList<>();
        Matcher marker = MARKER.matcher(text);
        int position = 0;
        int expected = 0;
        while (marker.find()) {
            if (!marker.group(1).equals(Integer.toString(expected++))) return null;
            parts.add(text.substring(position, marker.start()));
            position = marker.end();
        }
        parts.add(text.substring(position));
        if (expected != markers.size()) return null;
        parts.replaceAll(OrderedText::withoutBraces);
        return parts;
    }

    /** The run that the text before the first marker, or after the given one, stands for. */
    private int runOf(int part) { return part == 0 ? first : markers.get(part - 1).to + 1; }

    /** The parts of an answer in place of their runs, or null if a style or link would have no words left. */
    private List<String> finish(List<String> parts, String targetLanguage) {
        List<String> result = new ArrayList<>(runs);
        for (int i = 0; i < parts.size(); i++) result.set(runOf(i), parts.get(i));
        return losesStyle(result) ? null : spaced(result, targetLanguage);
    }

    /** Words may move between the plain parts, but an empty styled part has lost its style or link. */
    private boolean losesStyle(List<String> translated) {
        for (int open = 0; open < gaps.size(); open++) {
            if (gaps.get(open) != Gap.OPEN) continue;
            boolean expected = false;
            boolean found = false;
            int run = open + 1;
            while (true) {
                expected |= hasLetters(runs.get(run));
                found |= !translated.get(run).isBlank();
                if (run == gaps.size() || gaps.get(run) == Gap.OPEN || gaps.get(run) == Gap.CLOSE) break;
                found |= gaps.get(run) == Gap.WORD;
                run++;
            }
            if (expected && !found) return true;
        }
        return false;
    }

    /** Puts translated {@link #pieces()} back in place of their runs; null if the count differs. */
    public List<String> join(List<String> translatedPieces, String targetLanguage) {
        List<String> result = new ArrayList<>(runs.size());
        int next = 0;
        for (String run : runs) {
            if (hasLetters(run)) {
                if (next >= translatedPieces.size()) return null;
                String piece = withoutBraces(TextFormatUtils.repairMarkers(translatedPieces.get(next++)));
                result.add(piece.isBlank() ? run : piece);
            } else {
                result.add(writesWithoutSpaces(targetLanguage) ? run : westernPunctuation(run));
            }
        }
        return next == translatedPieces.size() ? spaced(result, targetLanguage) : null;
    }

    /**
     * Translators move spaces around markers, and Chinese sources have none at all. Every border
     * gets a space where the source had one or where two words would otherwise run together.
     */
    private List<String> spaced(List<String> translated, String targetLanguage) {
        boolean dense = writesWithoutSpaces(targetLanguage);
        List<String> result = new ArrayList<>(translated);
        result.replaceAll(String::strip);
        int previous = -1; // last visible character before the border; 'a' stands for an inserted name
        for (int i = 0; i < gaps.size(); i++) {
            Gap gap = gaps.get(i);
            String left = result.get(i);
            if (!left.isEmpty()) previous = left.codePointBefore(left.length());
            boolean sourceLeft = endsWithSpace(runs.get(i));
            boolean sourceRight = startsWithSpace(runs.get(i + 1));
            boolean movedLeft = endsWithSpace(translated.get(i));
            boolean movedRight = startsWithSpace(translated.get(i + 1));
            int following = firstVisible(result, i + 1);
            if (gap == Gap.BREAK) {
                previous = -1;
            } else if (gap == Gap.WORD) {
                if (space(previous, 'a', sourceLeft, movedLeft, dense)) result.set(i, left + " ");
                previous = 'a';
                // After a name at the end of a style, the space is added when the style has ended.
                boolean styleEnds = result.get(i + 1).isEmpty() && i + 1 < gaps.size() && gaps.get(i + 1) == Gap.CLOSE;
                if (!styleEnds && space('a', following, sourceRight, movedRight, dense)) result.set(i + 1, " " + result.get(i + 1));
            } else if (space(previous, following, sourceLeft || sourceRight, movedLeft || movedRight, dense)) {
                // Keep the space outside an underlined or coloured part.
                boolean before = sourceLeft || !sourceRight && gap != Gap.CLOSE;
                if (before) {
                    result.set(i, left + " ");
                    previous = ' ';
                } else {
                    result.set(i + 1, " " + result.get(i + 1));
                }
            }
        }
        // Indents at both ends of the line are part of its layout.
        int last = runOf(markers.size());
        for (int i = 0; i < first; i++) result.set(i, runs.get(i));
        for (int i = last + 1; i < result.size(); i++) result.set(i, runs.get(i));
        String head = runs.get(first);
        String tail = runs.get(last);
        if (!head.isBlank()) result.set(first, head.substring(0, head.length() - head.stripLeading().length()) + result.get(first));
        if (!tail.isBlank()) result.set(last, result.get(last) + tail.substring(tail.stripTrailing().length()));
        return result;
    }

    private int firstVisible(List<String> texts, int index) {
        for (int i = index; i < texts.size(); i++) {
            if (!texts.get(i).isEmpty()) return texts.get(i).codePointAt(0);
            if (i < gaps.size() && gaps.get(i) == Gap.WORD) return 'a';
        }
        return -1;
    }

    private boolean space(int before, int after, boolean inSource, boolean inTranslation, boolean dense) {
        if (before < 0 || after < 0 || Character.isWhitespace(before) || Character.isWhitespace(after)) return false;
        if (CLOSING.indexOf(after) >= 0 || OPENING.indexOf(before) >= 0) return false;
        if (dense) return inSource;
        if (inSource) return true;
        boolean wordBefore = isWord(before);
        boolean wordAfter = isWord(after);
        if (denseSource && wordAfter && (wordBefore || ",.;:!?".indexOf(before) >= 0)) return true;
        return inTranslation && (wordAfter || wordBefore);
    }

    private static boolean startsWithSpace(String text) { return !text.isEmpty() && Character.isWhitespace(text.charAt(0)); }
    private static boolean endsWithSpace(String text) { return !text.isEmpty() && Character.isWhitespace(text.charAt(text.length() - 1)); }

    private static boolean isWord(int character) {
        return Character.isLetterOrDigit(character) && !isDense(character);
    }

    /** Scripts written without spaces between words. */
    static boolean isDense(int character) {
        Character.UnicodeScript script = Character.UnicodeScript.of(character);
        return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA || script == Character.UnicodeScript.THAI;
    }

    /** True for text with at least one Chinese character. */
    public static boolean hasChinese(String text) {
        return text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    }

    private static boolean writesWithoutSpaces(String language) {
        return language.startsWith("zh") || language.startsWith("ja") || language.startsWith("th");
    }

    static boolean hasLetters(String text) {
        return text.codePoints().anyMatch(Character::isLetter);
    }

    private static String withoutBraces(String text) {
        return text.replaceAll("[{}｛｝]", "");
    }

    private static String westernPunctuation(String text) {
        return text.replace('，', ',').replace('、', ',').replace('。', '.').replace('：', ':').replace('；', ';')
                .replace('！', '!').replace('？', '?').replace('（', '(').replace('）', ')');
    }
}
