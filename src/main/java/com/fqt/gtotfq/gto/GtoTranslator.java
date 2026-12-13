package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.GtoTfq;
import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.GtoBook.Quest;
import com.fqt.gtotfq.translation.BatchTranslationStatus;
import com.fqt.gtotfq.translation.GlossaryManager.GlossaryTerm;
import com.fqt.gtotfq.translation.TranslationProvider;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Translates quests of GTO's book: one at once when the player asks for it, or a queue of chapters
 * in the background. Finished lines are saved as they arrive, so a stopped queue loses nothing:
 * starting it again only asks for the lines that are still missing.
 */
public final class GtoTranslator {
    /** Same pace as TFQ's batch translation of FTB Quests. */
    private static final long REQUEST_INTERVAL_MS = 1500;
    private static final long MAX_BACKOFF_MS = 30_000;
    private static final int FAILURES_BEFORE_PAUSE = 4;
    /** Also how many quests appear translated at once, and how many are repeated if a request fails. */
    private static final int MAX_PACKED_QUESTS = 40;
    private static final long REQUEST_TIMEOUT_MINUTES = 3;

    /** What the translator needs from the mod; replaced in tests. */
    public interface Host {
        GtoBook book();
        TranslationProvider provider();
        /** A single quest may use another service when the chosen one fails. */
        CompletableFuture<List<String>> request(List<String> texts, String source, String language);
        List<GlossaryTerm> glossary();
        /** New lines were saved. Called on a worker thread. */
        void changed();
        void batchEvent(Event event, BatchTranslationStatus status);
    }

    public enum Event { STARTED, PROGRESS, COMPLETED, PAUSED_BY_ERRORS, STOPPED }

    private final GtoTranslations store;
    private final Host host;
    private final long intervalMs;
    private final ExecutorService batchWorker = Executors.newSingleThreadExecutor(task -> daemon(task, "GTO-TFQ-Batch"));
    private final ExecutorService questWorker = Executors.newCachedThreadPool(task -> daemon(task, "GTO-TFQ-Quest"));

    private final Deque<Quest> queue = new ArrayDeque<>();
    private final List<Quest> failed = new ArrayList<>();
    private String language = "";
    private String providerName = "";
    private int total;
    private int processed;
    private Quest current;
    private boolean running;
    private long generation;
    private Future<?> batch;
    private long lastRequestFinishedAt; // batch worker only

    public GtoTranslator(GtoTranslations store, Host host) {
        this(store, host, REQUEST_INTERVAL_MS);
    }

    GtoTranslator(GtoTranslations store, Host host, long intervalMs) {
        this.store = store;
        this.host = host;
        this.intervalMs = intervalMs;
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    }

    /** Lines of the quest that still need the translation service. */
    public List<Line> missing(Quest quest, String language) {
        GtoBook book = host.book();
        return quest.lines().stream()
                .filter(line -> book.needsService(line, language) && store.get(language, line.key()) == null).toList();
    }

    public boolean isComplete(Quest quest, String language) { return missing(quest, language).isEmpty(); }

    // ---------------------------------------------------------------- one quest

    /**
     * Reports on a worker thread: null when every line is saved, otherwise what went wrong.
     *
     * @param titles lines that belong to no quest, see {@link GtoBook#title}
     */
    public void translateNow(Collection<Quest> quests, Collection<Line> titles, String language, Consumer<Throwable> finished) {
        questWorker.execute(() -> {
            try {
                List<Line> lines = Stream.concat(quests.stream().flatMap(quest -> missing(quest, language).stream()),
                        titles.stream().filter(title -> store.get(language, title.key()) == null)).toList();
                if (!lines.isEmpty()) {
                    GtoLineTranslator.Result result = GtoLineTranslator.translate(lines, language, host.glossary(),
                            host.provider().packedRequestLimit(), (texts, source) -> host.request(texts, source, language).get(REQUEST_TIMEOUT_MINUTES, TimeUnit.MINUTES));
                    store.put(language, result.translated());
                    if (result.translated().isEmpty()) throw new IllegalStateException("The service translated nothing");
                    host.changed();
                }
                finished.accept(null);
            } catch (Exception e) {
                GtoTfq.LOGGER.error("Could not translate GTO quest {}", quests.stream().map(Quest::id).toList(), e);
                finished.accept(e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e);
            }
        });
    }

    // ---------------------------------------------------------------- queue

    public synchronized BatchTranslationStatus status() {
        return new BatchTranslationStatus(running, total, processed, queue.size(), failed.size(), 0, language, providerName);
    }

    /** The quest being translated now, or null. */
    public synchronized Quest current() { return running ? current : null; }

    /**
     * Puts the quests that still miss lines at the head of the queue and starts it; returns how many
     * there are. What was queued before for the same language follows after them.
     */
    public synchronized int start(String language, Collection<Quest> quests) {
        List<Quest> missing = quests.stream().distinct().filter(quest -> !isComplete(quest, language)).toList();
        if (missing.isEmpty()) return 0;
        if (queue.isEmpty() || !language.equals(this.language)) {
            cancel();
            this.language = language;
        }
        Set<Quest> added = new HashSet<>(missing);
        queue.removeIf(added::contains);
        failed.removeIf(added::contains);
        for (int i = missing.size() - 1; i >= 0; i--) queue.addFirst(missing.get(i));
        total = processed + queue.size();
        resume();
        return missing.size();
    }

    public synchronized void resume() {
        if (running || queue.isEmpty()) return;
        running = true;
        long run = ++generation;
        TranslationProvider provider = host.provider();
        providerName = provider.getName();
        host.batchEvent(Event.STARTED, status());
        batch = batchWorker.submit(() -> work(run, provider));
    }

    public synchronized void retryFailed() {
        if (running || !queue.isEmpty() || failed.isEmpty()) return;
        start(language, List.copyOf(failed));
    }

    /** Keeps the rest of the queue for {@link #resume}. */
    public synchronized void pause() {
        if (!running) return;
        halt();
        host.batchEvent(Event.STOPPED, status());
    }

    public synchronized void cancel() {
        halt();
        queue.clear();
        failed.clear();
        total = processed = 0;
    }

    private void halt() {
        generation++;
        running = false;
        current = null;
        if (batch != null) batch.cancel(true);
    }

    private void work(long run, TranslationProvider provider) {
        int failures = 0;
        int soloQuests = 0; // after a group fails, its quests are retried one by one
        try {
            while (true) {
                List<Quest> group;
                String target;
                synchronized (this) {
                    if (run != generation) return;
                    if (queue.isEmpty()) break;
                    target = language;
                    group = nextGroup(soloQuests > 0 ? 0 : provider.packedRequestLimit());
                    current = group.get(0);
                }
                List<Line> lines = group.stream().flatMap(quest -> missing(quest, target).stream()).toList();
                List<Line> rejected = List.of();
                boolean groupFailed = false;
                if (!lines.isEmpty()) {
                    int attempt = failures;
                    try {
                        GtoLineTranslator.Result result = GtoLineTranslator.translate(lines, target, host.glossary(),
                                provider.packedRequestLimit(), (texts, source) -> {
                            awaitRequestSlot(attempt);
                            try {
                                return provider.translateAll(texts, source, target).get(REQUEST_TIMEOUT_MINUTES, TimeUnit.MINUTES);
                            } finally {
                                lastRequestFinishedAt = System.currentTimeMillis();
                            }
                        });
                        failures = 0;
                        rejected = result.failed();
                        synchronized (this) {
                            if (run != generation) return;
                        }
                        store.put(target, result.translated());
                        if (!result.translated().isEmpty()) host.changed();
                    } catch (InterruptedException | CancellationException e) {
                        throw e;
                    } catch (Exception e) {
                        GtoTfq.LOGGER.error("Could not translate GTO quests {}", group.stream().map(Quest::id).toList(), e);
                        failures++;
                        if (group.size() > 1) {
                            soloQuests = group.size();
                            continue;
                        }
                        groupFailed = true;
                        if (failures >= FAILURES_BEFORE_PAUSE) {
                            // The service is down: keep the queue instead of failing every quest in it.
                            synchronized (this) {
                                if (run != generation) return;
                                running = false;
                                current = null;
                                host.batchEvent(Event.PAUSED_BY_ERRORS, status());
                            }
                            return;
                        }
                    }
                }
                synchronized (this) {
                    if (run != generation) return;
                    int before = processed;
                    for (Quest quest : group) {
                        queue.remove(quest);
                        processed++;
                        if (groupFailed || rejected.stream().anyMatch(quest.lines()::contains)) failed.add(quest);
                    }
                    soloQuests = Math.max(0, soloQuests - group.size());
                    if (before / 100 != processed / 100 && !queue.isEmpty()) host.batchEvent(Event.PROGRESS, status());
                }
            }
            synchronized (this) {
                if (run != generation) return;
                running = false;
                current = null;
                host.batchEvent(Event.COMPLETED, status());
            }
        } catch (InterruptedException | CancellationException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            GtoTfq.LOGGER.error("GTO quest book batch stopped", e);
            synchronized (this) {
                if (run == generation) {
                    running = false;
                    current = null;
                    host.batchEvent(Event.PAUSED_BY_ERRORS, status());
                }
            }
        }
    }

    /** The head of the queue, packed while the service's request limit allows; always at least one quest. */
    private List<Quest> nextGroup(int limit) {
        List<Quest> group = new ArrayList<>();
        int used = 0;
        for (Quest quest : queue) {
            int cost = missing(quest, language).stream().mapToInt(line -> GtoLineTranslator.cost(line.parse().request(language, List.of()).text())).sum();
            if (!group.isEmpty() && (limit <= 0 || used + cost > limit || group.size() >= MAX_PACKED_QUESTS)) break;
            group.add(quest);
            used += cost;
        }
        return group;
    }

    private void awaitRequestSlot(int failures) throws InterruptedException {
        long pause = failures == 0 ? intervalMs : Math.min(MAX_BACKOFF_MS, intervalMs << Math.min(failures, 5));
        long wait = lastRequestFinishedAt + pause - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
    }
}
