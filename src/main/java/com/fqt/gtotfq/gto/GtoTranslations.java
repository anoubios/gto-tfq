package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.GtoTfq;
import com.fqt.gtotfq.translation.JsonFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Saved translations of GTO's book: one readable JSON file per language, text by language key. They
 * are shared by all worlds and survive pack updates, because a changed original has another key.
 */
public final class GtoTranslations {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final File folder;
    private final Map<String, Map<String, String>> languages = new ConcurrentHashMap<>();
    private final Set<String> unsaved = new HashSet<>();
    private final ScheduledExecutorService saver = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "GTO-TFQ-Save");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private ScheduledFuture<?> pendingSave;

    public GtoTranslations(File folder) {
        this.folder = folder;
    }

    private Map<String, String> texts(String language) {
        return languages.computeIfAbsent(language, this::load);
    }

    private Map<String, String> load(String language) {
        File file = file(language);
        Map<String, String> result = new ConcurrentHashMap<>();
        if (!file.isFile()) return result;
        try (java.io.Reader reader = JsonFiles.read(file)) {
            Map<String, String> saved = GSON.fromJson(reader, new TypeToken<Map<String, String>>() {}.getType());
            if (saved != null) saved.forEach((key, text) -> {
                if (key != null && text != null && !text.isBlank()) result.put(key, text);
            });
            GtoTfq.LOGGER.info("Loaded {} saved GTO quest book lines for '{}'", result.size(), language);
        } catch (Exception e) {
            // Keep the unreadable file: the next save would otherwise replace it with new lines only.
            File backup = new File(folder, file.getName() + ".broken");
            boolean kept = file.renameTo(backup);
            GtoTfq.LOGGER.error("Could not read {}{}", file, kept ? "; it was kept as " + backup.getName() : "", e);
        }
        return result;
    }

    private File file(String language) {
        return new File(folder, language.replaceAll("[^A-Za-z0-9_-]", "_") + ".json");
    }

    public String get(String language, String key) { return texts(language).get(key); }

    public void put(String language, Map<String, String> translated) {
        if (translated.isEmpty()) return;
        texts(language).putAll(translated);
        scheduleSave(language);
    }

    public void remove(String language, Iterable<String> keys) {
        Map<String, String> texts = texts(language);
        keys.forEach(texts::remove);
        scheduleSave(language);
    }

    private synchronized void scheduleSave(String language) {
        unsaved.add(language);
        if (pendingSave == null || pendingSave.isDone()) pendingSave = saver.schedule(this::flush, 3, TimeUnit.SECONDS);
    }

    public synchronized void flush() {
        for (String language : Set.copyOf(unsaved)) {
            try {
                JsonFiles.write(file(language), GSON.toJson(new TreeMap<>(texts(language))));
                unsaved.remove(language);
            } catch (Exception e) {
                GtoTfq.LOGGER.error("Could not save GTO quest book translations for '{}'", language, e);
            }
        }
    }
}
