package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.mixin.ClientLanguageAccessor;
import com.fqt.gtotfq.mixin.I18nAccessor;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.locale.Language;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shows translated quest texts by replacing them in the game's current language. GTO's book reads
 * its texts from there, like everything else in the game, so the book, the pinned quest list, the
 * notifications and the recipe viewer change together, whatever their code looks like.
 */
final class GtoOverlay {
    /** The language as the game loaded it, without translations. */
    private Language base;
    private ClientLanguage active;
    /** Keys read since the last {@link #takeLookups()}, in the order the book asked for them. */
    private final Set<String> lookups = new LinkedHashSet<>();

    /** False right after a resource reload or a language change, until {@link #apply} runs again. */
    boolean isApplied() { return active != null && Language.getInstance() == active; }

    /**
     * Installs a new language object, even when no text changed: texts cached by the game and its
     * mods belong to the language object they were made with, so this makes them read again.
     */
    void apply(Map<String, String> texts) {
        Language current = Language.getInstance();
        if (current != active) base = current;
        active = ClientLanguageAccessor.gtotfq$create(new OverlayMap(base.getLanguageData(), Map.copyOf(texts), this::record),
                base.isDefaultRightToLeft());
        Language.inject(active);
        I18nAccessor.gtotfq$setLanguage(active);
    }

    /** What the pack itself shows for this key in the player's language, or null. */
    String original(String key) {
        Language language = base == null ? Language.getInstance() : base;
        return language.has(key) ? language.getOrDefault(key) : null;
    }

    private void record(String key) {
        if (RenderSystem.isOnRenderThread() && lookups.size() < 20_000) lookups.add(key);
    }

    List<String> takeLookups() {
        List<String> result = List.copyOf(lookups);
        lookups.clear();
        return result;
    }
}
