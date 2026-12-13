package com.fqt.gtotfq.translation;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replaces glossary terms with {{g0}} markers, so the translation service cannot touch them. */
public final class GlossaryMask {
    private static final Pattern MARKER = Pattern.compile("\\{\\{g(\\d+)\\}\\}");

    private final String text;
    private final List<String> replacements;

    private GlossaryMask(String text, List<String> replacements) {
        this.text = text;
        this.replacements = replacements;
    }

    public static GlossaryMask apply(String text, String targetLanguage, List<GlossaryManager.GlossaryTerm> glossary) {
        String masked = text;
        List<String> replacements = new ArrayList<>();
        for (GlossaryManager.GlossaryTerm term : glossary) {
            if (!appliesTo(term, targetLanguage)) continue;
            Matcher matcher = pattern(term.original).matcher(masked);
            StringBuilder result = new StringBuilder();
            while (matcher.find()) {
                matcher.appendReplacement(result, "{{g" + replacements.size() + "}}");
                replacements.add(term.translated);
            }
            matcher.appendTail(result);
            masked = result.toString();
        }
        return new GlossaryMask(masked, List.copyOf(replacements));
    }

    private static boolean appliesTo(GlossaryManager.GlossaryTerm term, String targetLanguage) {
        if (term == null || term.original == null || term.original.isBlank() || term.translated == null) return false;
        return term.targetLang == null || "ALL".equalsIgnoreCase(term.targetLang) || term.targetLang.equalsIgnoreCase(targetLanguage);
    }

    /**
     * Whole words in any alphabet. Java 19 and newer, which the pack runs on, limit \b to English
     * letters, and Chinese has no word borders at all, so the borders are written out here.
     */
    static Pattern pattern(String term) {
        String before = needsBorder(term.codePointAt(0)) ? "(?<![\\p{L}\\p{N}_&&[^\\p{IsHan}]])" : "";
        String after = needsBorder(term.codePointBefore(term.length())) ? "(?![\\p{L}\\p{N}_&&[^\\p{IsHan}]])" : "";
        return Pattern.compile(before + Pattern.quote(term) + after, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static boolean needsBorder(int character) {
        return (Character.isLetterOrDigit(character) || character == '_') && !OrderedText.isDense(character);
    }

    public String text() { return text; }

    /** The translation with every marker replaced by its term. */
    public String restore(String translated) {
        if (translated == null) return null;
        Matcher matcher = MARKER.matcher(TextFormatUtils.repairMarkers(translated));
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            matcher.appendReplacement(result, Matcher.quoteReplacement(index < replacements.size() ? replacements.get(index) : ""));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
