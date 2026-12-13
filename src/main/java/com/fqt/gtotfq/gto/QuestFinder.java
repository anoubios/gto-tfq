package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.GtoBook.Quest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Tells which quest is open from the texts on the screen. Long texts are wrapped and may be
 * scrolled, so any part of a line counts. The open quest shows several of its lines; an item in its
 * task list can only match the title of another quest, and stands further down.
 */
public final class QuestFinder {
    /** Below this share of its letters, a quest only has a word or two in common with the screen. */
    private static final double MIN_COVERAGE = 0.2;
    private static final int MIN_LETTERS = 2;

    /**
     * @param coverage share of the quest's letters that is on the screen
     * @param order the quest's line keys as they follow each other on the screen, top to bottom
     * @param top the height of the first of them
     */
    public record Match(Quest quest, double coverage, int letters, List<String> order, float top) {
        double score() { return coverage * order.size(); }

        /** Quests with the same texts cannot be told apart, and don't need to be. */
        boolean looksLike(Match other) { return score() == other.score() && top == other.top && letters == other.letters; }
    }

    private static final Comparator<Match> BEST_FIRST = Comparator.comparingDouble(Match::score).reversed()
            .thenComparingDouble(Match::top).thenComparing(Comparator.comparingInt(Match::letters).reversed());

    /**
     * @param weight how much one letter counts: the same sentence has a third of the letters in Chinese,
     *               so each version of a line is measured by its own length
     */
    private record Part(Line line, String text, double weight) {}

    private final List<Part> parts = new ArrayList<>();
    private final Map<String, Integer> questLetters = new HashMap<>();
    private final Map<String, Quest> quests = new HashMap<>();
    /** Parts by drawn text; the screen repeats the same texts frame after frame. */
    private final Map<String, List<Part>> known = new HashMap<>();

    /** @param versions every text a line can be shown with: the original and the translation */
    public QuestFinder(Collection<Quest> candidates, Function<Line, Collection<String>> versions) {
        for (Quest quest : candidates) {
            int letters = 0;
            for (Line line : quest.lines()) {
                List<List<String>> texts = new HashSet<>(versions.apply(line)).stream()
                        .map(version -> GtoLine.visibleParts(version).stream().map(QuestFinder::normal).toList()).toList();
                int longest = texts.stream().mapToInt(QuestFinder::letters).max().orElse(0);
                for (List<String> version : texts) {
                    for (String text : version) parts.add(new Part(line, text, longest / (double) Math.max(1, letters(version))));
                }
                letters += longest;
            }
            quests.put(quest.id(), quest);
            questLetters.put(quest.id(), letters);
        }
    }

    /** Quests with the same texts are returned together, best match first; empty when no quest is open. */
    public List<Match> find(List<ScreenText.Piece> screen) {
        Map<String, Integer> found = new HashMap<>();
        Map<String, Double> weighted = new HashMap<>();
        Map<String, Set<String>> order = new HashMap<>();
        Map<String, Float> top = new HashMap<>();
        Set<String> seen = new HashSet<>();
        List<ScreenText.Piece> reading = screen.stream()
                .sorted(Comparator.comparingDouble((ScreenText.Piece piece) -> Math.round(piece.y())).thenComparingDouble(ScreenText.Piece::x)).toList();
        for (ScreenText.Piece piece : reading) {
            String text = normal(piece.text());
            int letters = letters(text);
            if (letters < MIN_LETTERS) continue;
            Map<String, Double> weights = new HashMap<>();
            for (Part part : partsWith(text)) {
                String id = part.line.chapter() + "/" + part.line.quest();
                weights.merge(id, part.weight, Math::max);
                order.computeIfAbsent(id, key -> new LinkedHashSet<>()).add(part.line.key());
                top.putIfAbsent(id, piece.y());
            }
            if (!seen.add(text)) continue;
            weights.forEach((id, weight) -> {
                found.merge(id, letters, Integer::sum);
                weighted.merge(id, letters * weight, Double::sum);
            });
        }
        List<Match> matches = new ArrayList<>();
        found.forEach((id, letters) -> {
            double coverage = Math.min(1, weighted.get(id) / Math.max(1, questLetters.get(id)));
            if (coverage >= MIN_COVERAGE) matches.add(new Match(quests.get(id), coverage, letters, List.copyOf(order.get(id)), top.get(id)));
        });
        matches.sort(BEST_FIRST);
        return matches;
    }

    private List<Part> partsWith(String text) {
        List<Part> cached = known.get(text);
        if (cached == null) {
            cached = parts.stream().filter(part -> part.text.contains(text)).toList();
            if (known.size() > 5000) known.clear();
            known.put(text, cached);
        }
        return cached;
    }

    private static String normal(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    private static int letters(List<String> texts) { return texts.stream().mapToInt(QuestFinder::letters).sum(); }

    private static int letters(String text) {
        return (int) text.codePoints().filter(Character::isLetterOrDigit).count();
    }
}
