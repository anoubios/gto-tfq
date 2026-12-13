package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.translation.GlossaryManager.GlossaryTerm;
import com.fqt.gtotfq.translation.OrderedText;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Translates lines of the book with any service; knows nothing about the game or the network. */
final class GtoLineTranslator {
    /** One blocking request: as many results as texts, in the same order. */
    interface Service {
        List<String> translate(List<String> texts, String sourceLanguage) throws Exception;
    }

    /** Finished lines by key, and the lines the service could not translate. */
    record Result(Map<String, String> translated, List<Line> failed) {}

    private GtoLineTranslator() {}

    /** @param requestLimit characters per request; a long quest alone may exceed it. 0 means no limit. */
    static Result translate(Collection<Line> lines, String language, List<GlossaryTerm> glossary, int requestLimit,
                            Service service) throws Exception {
        Map<String, List<Line>> bySource = new LinkedHashMap<>();
        for (Line line : lines) bySource.computeIfAbsent(line.language(), key -> new ArrayList<>()).add(line);
        Map<String, String> translated = new HashMap<>();
        List<Line> failed = new ArrayList<>();
        for (Map.Entry<String, List<Line>> group : bySource.entrySet()) {
            translate(group.getValue(), group.getKey(), language, glossary, requestLimit, service, translated, failed);
        }
        return new Result(translated, failed);
    }

    private static void translate(List<Line> lines, String source, String language, List<GlossaryTerm> glossary, int requestLimit,
                                  Service service, Map<String, String> translated, List<Line> failed) throws Exception {
        Texts sentences = new Texts();
        List<GtoLine.Request> requests = new ArrayList<>();
        for (Line line : lines) {
            GtoLine.Request request = line.parse().request(language, glossary);
            requests.add(request);
            sentences.add(request.text());
        }
        sentences.send(service, source, requestLimit);

        // Lines whose markers were lost or moved are sent again, cut at the markers.
        Texts pieces = new Texts();
        record Retry(GtoLine.Request sentence, String answer, GtoLine.PieceRequest pieces) {}
        Map<Line, Retry> retries = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            String answer = sentences.result(requests.get(i).text());
            String result = requests.get(i).finish(answer);
            if (accept(line, result, language)) {
                translated.put(line.key(), result);
            } else {
                GtoLine.PieceRequest retry = line.parse().pieces(language, glossary);
                retries.put(line, new Retry(requests.get(i), answer, retry));
                retry.texts().forEach(pieces::add);
            }
        }
        if (retries.isEmpty()) return;
        pieces.send(service, source, requestLimit);
        retries.forEach((line, retry) -> {
            String result = retry.sentence.finish(retry.answer, retry.pieces, retry.pieces.texts().stream().map(pieces::result).toList());
            if (accept(line, result, language)) translated.put(line.key(), result);
            else failed.add(line);
        });
    }

    /** A Chinese line that came back unchanged was not translated. */
    private static boolean accept(Line line, String result, String language) {
        return result != null && (!result.equals(line.text()) || !OrderedText.hasChinese(line.text()) || language.startsWith("zh"));
    }

    /** The size of a text in a request, with its separator. */
    static int cost(String text) { return text.length() + 3; }

    /** Texts to send together; repeated ones are sent once. */
    private static final class Texts {
        private final List<String> texts = new ArrayList<>();
        private final Map<String, Integer> positions = new HashMap<>();
        private final List<String> results = new ArrayList<>();

        void add(String text) {
            if (!text.isBlank()) positions.computeIfAbsent(text, key -> {
                texts.add(key);
                return texts.size() - 1;
            });
        }

        void send(Service service, String source, int limit) throws Exception {
            int start = 0;
            while (start < texts.size()) {
                int end = start;
                int used = 0;
                do {
                    used += cost(texts.get(end++));
                } while (end < texts.size() && (limit <= 0 || used + cost(texts.get(end)) <= limit));
                List<String> request = List.copyOf(texts.subList(start, end));
                List<String> answer = service.translate(request, source);
                if (answer == null || answer.size() != request.size()) {
                    throw new IllegalStateException("The service returned " + (answer == null ? 0 : answer.size()) + " texts for " + request.size());
                }
                results.addAll(answer);
                start = end;
            }
        }

        String result(String text) {
            Integer position = positions.get(text);
            return position == null ? text : results.get(position);
        }
    }
}
