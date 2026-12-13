package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.translation.GlossaryManager.GlossaryTerm;
import com.fqt.gtotfq.translation.GlossaryMask;
import com.fqt.gtotfq.translation.OrderedText;
import com.fqt.gtotfq.translation.OrderedText.Gap;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One line of GTO's quest book. "{...}" is a styled or clickable part; "[item]", "[itemTag]",
 * "[fluid]" and "[fluidTag]" are replaced with a name; interface lines use "%s" instead. The game
 * binds styles, links and names to these tokens by their order, and shows the Chinese original when
 * a translation has another sequence, so every token must stay in place.
 */
public final class GtoLine {
    private static final Pattern QUEST_TOKEN = Pattern.compile("\\{|\\}|\\[(?:item|itemTag|fluid|fluidTag)\\]");
    private static final Pattern INTERFACE_TOKEN = Pattern.compile("%(?:\\d+\\$)?[a-zA-Z]|%%|\\n");
    private static final Pattern URL = Pattern.compile("https?://\\S+");
    private static final Pattern ENGLISH_WORD = Pattern.compile("[A-Za-z][A-Za-z']+");
    /** Code points the pack's own translations must not contain either (see its docs/quest-text.md). */
    private static final Pattern INVISIBLE = Pattern.compile(
            "[\\u0000-\\u001F\\u007F-\\u009F\\u200B-\\u200F\\u2028-\\u202E\\u2060-\\u2069\\uFEFF]");
    private static final int MIN_ENGLISH_WORDS = 4;

    private final List<String> tokens;
    private final OrderedText text;
    private final boolean interfaceLine;

    private GtoLine(List<String> tokens, OrderedText text, boolean interfaceLine) {
        this.tokens = tokens;
        this.text = text;
        this.interfaceLine = interfaceLine;
    }

    public static GtoLine quest(String source) { return parse(source, QUEST_TOKEN, false); }
    public static GtoLine ui(String source) { return parse(source, INTERFACE_TOKEN, true); }

    private static GtoLine parse(String source, Pattern pattern, boolean interfaceLine) {
        List<String> runs = new ArrayList<>();
        List<String> tokens = new ArrayList<>();
        List<Gap> gaps = new ArrayList<>();
        Matcher matcher = pattern.matcher(source);
        int position = 0;
        while (matcher.find()) {
            runs.add(source.substring(position, matcher.start()));
            String token = matcher.group();
            tokens.add(token);
            gaps.add(switch (token) {
                case "{" -> Gap.OPEN;
                case "}", "%%" -> Gap.CLOSE;
                case "\n" -> Gap.BREAK;
                default -> Gap.WORD;
            });
            position = matcher.end();
        }
        runs.add(source.substring(position));
        return new GtoLine(List.copyOf(tokens), new OrderedText(runs, gaps), interfaceLine);
    }

    /**
     * Chinese lines, and English ones that are real sentences. Short English lines ("Tier 1",
     * "Hello World!") are written that way for everyone, so they are left alone.
     */
    public static boolean needsTranslation(String source) {
        if (source == null) return false;
        String words = URL.matcher(source).replaceAll(" ");
        if (OrderedText.hasChinese(words)) return true;
        Matcher matcher = ENGLISH_WORD.matcher(words);
        int count = 0;
        while (matcher.find()) if (++count >= MIN_ENGLISH_WORDS) return true;
        return false;
    }

    /** True if both lines have the same tokens in the same order, as the game requires. */
    public static boolean sameTokens(String first, String second, boolean interfaceLine) {
        Pattern pattern = interfaceLine ? INTERFACE_TOKEN : QUEST_TOKEN;
        return pattern.matcher(first).results().map(java.util.regex.MatchResult::group).toList()
                .equals(pattern.matcher(second).results().map(java.util.regex.MatchResult::group).toList());
    }

    /** What the player sees, without tokens; an inserted name becomes a gap no text can match. */
    public static List<String> visibleParts(String line) {
        List<String> parts = new ArrayList<>();
        for (String part : line.replaceAll("\\[(?:item|itemTag|fluid|fluidTag)\\]|%(?:\\d+\\$)?[a-zA-Z]", "\u0000")
                .replace("{", "").replace("}", "").split("\u0000")) {
            if (!part.isBlank()) parts.add(part);
        }
        return parts;
    }

    /** The whole line, ready for a translation service. */
    public Request request(String language, List<GlossaryTerm> glossary) {
        return new Request(language, GlossaryMask.apply(text.payload(), language, glossary));
    }

    /** The same line cut at its tokens, for when the service lost or moved one. */
    public PieceRequest pieces(String language, List<GlossaryTerm> glossary) {
        return new PieceRequest(language, text.pieces().stream().map(piece -> GlossaryMask.apply(piece, language, glossary)).toList());
    }

    private String assemble(List<String> runs) {
        if (runs == null) return null;
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < runs.size(); i++) {
            result.append(clean(runs.get(i)));
            if (i < tokens.size()) result.append(tokens.get(i));
        }
        String line = result.toString();
        return line.isBlank() || !tokensOf(line).equals(tokens) ? null : line;
    }

    private List<String> tokensOf(String line) {
        return (interfaceLine ? INTERFACE_TOKEN : QUEST_TOKEN).matcher(line).results().map(java.util.regex.MatchResult::group).toList();
    }

    /** Removes what a service may add and the game would misread: invisible characters, colour codes, stray tokens. */
    private String clean(String run) {
        String result = INVISIBLE.matcher(run.replace('\n', ' ')).replaceAll("");
        result = result.replaceAll("§.?", "").replaceAll("&(?=[0-9a-fk-orA-FK-OR])", "& ");
        // A literal percent sign would read as the start of a placeholder in interface lines.
        return interfaceLine ? result.replace("%", "") : QUEST_TOKEN.matcher(result).replaceAll("");
    }

    public final class Request {
        private final String language;
        private final GlossaryMask mask;

        private Request(String language, GlossaryMask mask) {
            this.language = language;
            this.mask = mask;
        }

        public String text() { return mask.text(); }

        /** The finished line, or null when it must be translated in pieces. */
        public String finish(String translated) {
            return assemble(text.split(mask.restore(translated), language));
        }

        /** The finished line with the help of its separately translated pieces. */
        public String finish(String translated, PieceRequest pieces, List<String> translatedPieces) {
            List<String> restored = pieces.restore(translatedPieces);
            if (restored == null) return null;
            String repaired = assemble(text.repair(mask.restore(translated), restored, language));
            return repaired != null ? repaired : assemble(text.join(restored, language));
        }
    }

    public final class PieceRequest {
        private final String language;
        private final List<GlossaryMask> masks;

        private PieceRequest(String language, List<GlossaryMask> masks) {
            this.language = language;
            this.masks = masks;
        }

        public List<String> texts() { return masks.stream().map(GlossaryMask::text).toList(); }

        private List<String> restore(List<String> translated) {
            if (translated.size() != masks.size()) return null;
            List<String> restored = new ArrayList<>();
            for (int i = 0; i < masks.size(); i++) restored.add(masks.get(i).restore(translated.get(i)));
            return restored;
        }

        /** The finished line, or null when the service returned something unusable. */
        public String finish(List<String> translated) {
            List<String> restored = restore(translated);
            return restored == null ? null : assemble(text.join(restored, language));
        }
    }
}
