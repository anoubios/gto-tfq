package com.fqt.gtotfq.gto;

import java.util.AbstractMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** The game's language texts with some of them replaced. Creating one copies nothing. */
final class OverlayMap extends AbstractMap<String, String> {
    private final Map<String, String> base;
    private final Map<String, String> replaced;
    private final Consumer<String> questLookup;
    private Map<String, String> merged;

    /** @param questLookup told about every read of a quest book text */
    OverlayMap(Map<String, String> base, Map<String, String> replaced, Consumer<String> questLookup) {
        this.base = base;
        this.replaced = replaced;
        this.questLookup = questLookup;
    }

    @Override public String get(Object key) {
        // Covers both "gtocore.quest." and "gtocore.questbook."; everything else stays as fast as before.
        if (key instanceof String text && text.startsWith("gtocore.quest")) {
            questLookup.accept(text);
            String replacement = replaced.get(text);
            if (replacement != null) return replacement;
        }
        return base.get(key);
    }

    @Override public String getOrDefault(Object key, String fallback) {
        String value = get(key);
        return value == null ? fallback : value;
    }

    @Override public boolean containsKey(Object key) { return base.containsKey(key) || replaced.containsKey(key); }

    @Override public int size() { return entrySet().size(); }

    /** Only mods that copy the whole language need this. */
    @Override public synchronized Set<Entry<String, String>> entrySet() {
        if (merged == null) {
            merged = new HashMap<>(base);
            merged.putAll(replaced);
        }
        return merged.entrySet();
    }
}
