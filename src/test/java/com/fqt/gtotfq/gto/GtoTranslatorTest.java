package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.GtoBook.Quest;
import com.fqt.gtotfq.translation.BatchTranslationStatus;
import com.fqt.gtotfq.translation.GlossaryManager.GlossaryTerm;
import com.fqt.gtotfq.translation.TranslationProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** The queue and the retries, with a service that answers from memory. */
class GtoTranslatorTest {
    @TempDir Path folder;
    private final GtoBook book = TestBook.sample();
    private final List<List<String>> requests = Collections.synchronizedList(new ArrayList<>());
    private final BlockingQueue<GtoTranslator.Event> events = new LinkedBlockingQueue<>();
    /** "Translates" by putting Ukrainian letters around the text and keeping its markers. */
    private volatile Function<String, String> service = text -> text.replaceAll("[\\p{IsHan}，]+", "слово");
    private volatile int limit = 4000;

    private GtoTranslator translator(GtoTranslations store) {
        TranslationProvider provider = new TranslationProvider() {
            @Override public CompletableFuture<String> translate(String text, String language) { throw new AssertionError("texts are sent together"); }
            @Override public CompletableFuture<List<String>> translateAll(List<String> texts, String source, String language) {
                requests.add(texts);
                try {
                    return CompletableFuture.completedFuture(texts.stream().map(service).toList());
                } catch (RuntimeException e) {
                    return CompletableFuture.failedFuture(e);
                }
            }
            @Override public CompletableFuture<Boolean> checkConnectionAsync() { return CompletableFuture.completedFuture(true); }
            @Override public boolean supportsLanguage(String language) { return true; }
            @Override public int packedRequestLimit() { return limit; }
            @Override public String getName() { return "Test"; }
        };
        return new GtoTranslator(store, new GtoTranslator.Host() {
            @Override public GtoBook book() { return book; }
            @Override public TranslationProvider provider() { return provider; }
            @Override public CompletableFuture<List<String>> request(List<String> texts, String source, String language) {
                return provider.translateAll(texts, source, language);
            }
            @Override public List<GlossaryTerm> glossary() { return List.of(); }
            @Override public void changed() {}
            @Override public void batchEvent(GtoTranslator.Event event, BatchTranslationStatus status) { events.add(event); }
        }, 1);
    }

    private void expect(GtoTranslator.Event... expected) throws InterruptedException {
        for (GtoTranslator.Event event : expected) assertEquals(event, events.poll(10, TimeUnit.SECONDS));
    }

    private List<Quest> quests(String chapter) { return book.chapter(chapter).quests(); }

    @Test void queueSavesEveryLine() throws Exception {
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        assertEquals(1, translator.start("uk", quests("first")), "the formula needs no translation");
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertEquals("слово", store.get("uk", TestBook.key("first.axe", "石斧")));
        assertEquals("слово [item] слово", store.get("uk", TestBook.key("first.axe", "用[item]砍树")));
        assertEquals(BatchTranslationStatus.Phase.COMPLETED, translator.status().phase());
        assertEquals(0, translator.start("uk", quests("first")), "nothing is missing any more");
        assertEquals(1, requests.size(), "small quests share one request");

        store.flush();
        String saved = Files.readString(folder.resolve("uk.json"));
        assertTrue(saved.contains("слово"), "letters are saved as they are");
        assertEquals("слово", new GtoTranslations(folder.toFile()).get("uk", TestBook.key("first.axe", "石斧")));
    }

    @Test void lostMarkersAreRetriedInPieces() throws Exception {
        service = text -> text.contains("{{m") ? "зламано" : text.replaceAll("[\\p{IsHan}，]+", "слово");
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        translator.start("uk", List.of(book.quest("second/boiler")));
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertEquals("слово {слово}", store.get("uk", TestBook.key("second.boiler", "小心{高温}")));
        assertEquals(2, requests.size());
        assertEquals(List.of("小心", "高温"), requests.get(1));
    }

    @Test void untranslatedLinesCountAsFailed() throws Exception {
        service = text -> text.equals("石斧") ? text : "слово";
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        translator.start("uk", quests("first"));
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertNull(store.get("uk", TestBook.key("first.axe", "石斧")));
        assertEquals(1, translator.status().failed());
        service = text -> "слово";
        translator.retryFailed();
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertEquals("слово", store.get("uk", TestBook.key("first.axe", "石斧")));
        assertEquals(0, translator.status().failed());
    }

    @Test void brokenServicePausesTheQueue() throws Exception {
        service = text -> { throw new IllegalStateException("offline"); };
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        List<Quest> all = book.chapters().stream().flatMap(chapter -> chapter.quests().stream()).toList();
        int count = translator.start("uk", all);
        assertTrue(count > 5);
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.PAUSED_BY_ERRORS);
        assertEquals(BatchTranslationStatus.Phase.PAUSED, translator.status().phase());
        assertTrue(translator.status().pending() > 0, "the rest of the queue is kept");
        service = text -> text.replaceAll("[\\p{IsHan}，]+", "слово");
        translator.resume();
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertEquals(0, translator.status().pending());
    }

    @Test void newChaptersGoFirstAndLoseNothing() throws Exception {
        service = text -> { throw new IllegalStateException("offline"); };
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        translator.start("uk", book.chapters().stream().flatMap(chapter -> chapter.quests().stream()).toList());
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.PAUSED_BY_ERRORS);
        int waiting = translator.status().pending();
        int given = translator.status().failed();
        service = text -> text.replaceAll("[\\p{IsHan}，]+", "слово");
        limit = 0; // one quest per request
        requests.clear();
        assertEquals(1, translator.start("uk", quests("second")));
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertTrue(requests.get(0).contains("锅炉"), "the chapter that was asked for last: " + requests.get(0));
        assertTrue(waiting > 1 && requests.size() >= waiting, "the rest of the queue follows");
        assertEquals(0, translator.status().pending());
        assertTrue(translator.status().failed() <= given);
    }

    @Test void longQuestsAreSentInParts() throws Exception {
        limit = 24;
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        translator.start("uk", List.of(book.quest("second/boiler")));
        expect(GtoTranslator.Event.STARTED, GtoTranslator.Event.COMPLETED);
        assertTrue(requests.size() > 1);
        assertTrue(translator.isComplete(book.quest("second/boiler"), "uk"));
    }

    @Test void oneQuestIsTranslatedAtOnce() throws Exception {
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        Quest quest = book.quest("extra/broken");
        CompletableFuture<Throwable> finished = new CompletableFuture<>();
        Line title = GtoBook.title("石桌");
        translator.translateNow(List.of(quest), List.of(title), "uk", finished::complete);
        assertNull(finished.get(10, TimeUnit.SECONDS));
        assertEquals("слово", store.get("uk", title.key()), "the name of an item is translated along");
        Line line = quest.lines().get(0);
        assertEquals("слово {слово} слово", store.get("uk", line.key()));

        service = text -> { throw new IllegalStateException("offline"); };
        CompletableFuture<Throwable> failed = new CompletableFuture<>();
        translator.translateNow(List.of(book.quest("first/axe")), List.of(), "uk", failed::complete);
        assertEquals("offline", failed.get(10, TimeUnit.SECONDS).getMessage());
    }

    @Test void deletedLinesAreMissingAgain() {
        GtoTranslations store = new GtoTranslations(folder.toFile());
        GtoTranslator translator = translator(store);
        Quest quest = book.quest("first/axe");
        for (Line line : quest.lines()) store.put("uk", Map.of(line.key(), "слово"));
        assertTrue(translator.isComplete(quest, "uk"));
        store.remove("uk", quest.lines().stream().map(Line::key).toList());
        assertEquals(3, translator.missing(quest, "uk").size());
    }
}
