package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.translation.LanguageMapper;
import com.fqt.gtotfq.translation.OrderedText;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Texts of GTO's quest book, read from the language files of the installed pack. The keys are
 * {@code gtocore.quest.<chapter>.<quest>.<crc32 of the Chinese text>}; chapter titles have no quest
 * part. A changed original gets a new key, so a saved translation can never belong to older text.
 */
public final class GtoBook {
    static final String QUEST_PREFIX = "gtocore.quest.";
    static final String INTERFACE_PREFIX = "gtocore.questbook.";
    /** Not a real chapter: the book's buttons and labels, group names, chapter titles and reward tables. */
    public static final String INTERFACE = "#interface";
    private static final List<String> SHARED_CHAPTERS = List.of("book", "group", "table");
    /** The quest editor only exists in the GTO team's development environment. */
    private static final List<String> EDITOR_PREFIXES = List.of(INTERFACE_PREFIX + "edit.",
            INTERFACE_PREFIX + "screen.help.edit", INTERFACE_PREFIX + "screen.dev_view");
    /** The space bar in the list of shortcuts: services take its name for outer space. */
    private static final String SPACE_KEY = INTERFACE_PREFIX + "screen.help.center.key";
    private static final String TITLE_PREFIX = "title:";
    private static final Pattern NUMBER = Pattern.compile("^(\\d+)\\.");
    private static final String CHINESE = "zh_cn";
    private static final String ENGLISH = "en_us";

    /**
     * One text with the language it is written in ("zh-CN" or "en").
     *
     * @param translatable false for texts that are the same in every language of the pack, like "Tier 1"
     */
    public record Line(String key, String chapter, String quest, String text, String language, boolean ui, boolean translatable) {
        GtoLine parse() { return ui ? GtoLine.ui(text) : GtoLine.quest(text); }
    }

    /** The name of an item, which the book shows as the title of a quest without one. It belongs to no quest. */
    static Line title(String itemName) {
        return new Line(TITLE_PREFIX + itemName, "", "", itemName, OrderedText.hasChinese(itemName) ? "zh-CN" : "en", false, true);
    }

    /** {@code id} is {@code <chapter>/<quest>}; the interface is split into parts of this kind, too. */
    public record Quest(String id, String chapter, List<Line> lines) {}

    /** {@code heading} holds the chapter's own title and subtitle; the interface has none. */
    public record Chapter(String id, Line title, Quest heading, List<Quest> quests) {}

    public static final GtoBook EMPTY = new GtoBook(Map.of());

    private final Map<String, Line> lines = new LinkedHashMap<>();
    private final Map<String, Quest> quests = new LinkedHashMap<>();
    private final Map<String, Chapter> chapters = new LinkedHashMap<>();
    /** Translations shipped with the pack, by service language code ("ru", "ja", "pt"...). */
    private final Map<String, Map<String, String>> official = new HashMap<>();

    /** @param languages texts by key for every language file of the pack, e.g. {@code zh_cn}. */
    public GtoBook(Map<String, Map<String, String>> languages) {
        Map<String, String> chinese = languages.getOrDefault(CHINESE, Map.of());
        Map<String, String> english = languages.getOrDefault(ENGLISH, Map.of());
        Map<String, Map<String, List<Line>>> grouped = new TreeMap<>();
        for (Map.Entry<String, String> entry : new TreeMap<>(chinese).entrySet()) {
            Line line = line(entry.getKey(), entry.getValue(), english.get(entry.getKey()));
            if (line == null) continue;
            lines.put(line.key, line);
            grouped.computeIfAbsent(line.chapter, key -> new TreeMap<>()).computeIfAbsent(line.quest, key -> new ArrayList<>()).add(line);
        }

        List<Chapter> ordered = new ArrayList<>();
        List<Quest> shared = new ArrayList<>();
        for (Map.Entry<String, Map<String, List<Line>>> entry : grouped.entrySet()) {
            String id = entry.getKey();
            Line title = null;
            Quest heading = null;
            List<Quest> contents = new ArrayList<>();
            boolean isShared = id.equals(INTERFACE) || SHARED_CHAPTERS.contains(id);
            for (Map.Entry<String, List<Line>> part : entry.getValue().entrySet()) {
                Quest quest = new Quest(id + "/" + part.getKey(), id, List.copyOf(part.getValue()));
                if (part.getKey().isEmpty() && !isShared) {
                    title = titleOf(part.getValue());
                    heading = quest;
                    shared.add(quest); // Chapter names are part of the navigation.
                } else {
                    (isShared ? shared : contents).add(quest);
                }
                quests.put(quest.id, quest);
            }
            if (!isShared && !contents.isEmpty()) ordered.add(new Chapter(id, title, heading, List.copyOf(contents)));
        }
        ordered.sort(Comparator.comparingInt(GtoBook::number).thenComparing(Chapter::id));
        if (!shared.isEmpty()) chapters.put(INTERFACE, new Chapter(INTERFACE, null, null, List.copyOf(shared)));
        ordered.forEach(chapter -> chapters.put(chapter.id, chapter));

        languages.forEach((code, texts) -> {
            Map<String, String> usable = new HashMap<>();
            texts.forEach((key, text) -> {
                Line line = lines.get(key);
                if (line != null && GtoLine.sameTokens(chinese.get(key), text, line.ui)) usable.put(key, text);
            });
            if (!usable.isEmpty()) official.computeIfAbsent(LanguageMapper.getApiLanguageCode(code), key -> new HashMap<>()).putAll(usable);
        });
    }

    private static Line line(String key, String chinese, String english) {
        String chapter;
        String quest;
        boolean ui = key.startsWith(INTERFACE_PREFIX);
        if (ui) {
            if (EDITOR_PREFIXES.stream().anyMatch(key::startsWith)) return null;
            chapter = INTERFACE;
            String rest = key.substring(INTERFACE_PREFIX.length());
            int dot = rest.indexOf('.');
            quest = dot < 0 ? "common" : rest.substring(0, dot); // detail, screen, status, tooltip...
        } else if (key.startsWith(QUEST_PREFIX)) {
            String[] parts = key.substring(QUEST_PREFIX.length()).split("\\.");
            if (parts.length == 2) {
                chapter = parts[0];
                quest = "";
            } else if (parts.length == 3) {
                chapter = parts[0];
                quest = parts[1];
            } else return null;
        } else return null;
        // Judged by the original: the team translated "Tips" from Chinese, but wrote "Tier 1" for everyone.
        boolean translatable = !key.equals(SPACE_KEY) && GtoLine.needsTranslation(chinese);
        // English reads better than Chinese for a translation service, if the pack has it.
        if (english != null && GtoLine.sameTokens(chinese, english, ui)) return new Line(key, chapter, quest, english, "en", ui, translatable);
        return new Line(key, chapter, quest, chinese, OrderedText.hasChinese(chinese) ? "zh-CN" : "en", ui, translatable);
    }

    /** A chapter has a title and usually an English subtitle; both keys look the same. */
    private static Line titleOf(List<Line> candidates) {
        return candidates.stream().min(Comparator
                .comparing((Line line) -> !NUMBER.matcher(line.text).find())
                .thenComparing(line -> !OrderedText.hasChinese(line.text))
                .thenComparingInt(line -> line.text.length())).orElse(null);
    }

    private static int number(Chapter chapter) {
        if (chapter.title == null) return Integer.MAX_VALUE;
        Matcher matcher = NUMBER.matcher(chapter.title.text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
    }

    public boolean isEmpty() { return lines.isEmpty(); }
    public Line line(String key) { return lines.get(key); }
    public Collection<Line> lines() { return lines.values(); }
    public Quest quest(String id) { return quests.get(id); }
    public Collection<Quest> quests() { return quests.values(); }
    /** The interface first, then the numbered main chapters, then the rest. */
    public List<Chapter> chapters() { return List.copyOf(chapters.values()); }
    public Chapter chapter(String id) { return chapters.get(id); }

    /** The pack's own translation for a service language code, or null. */
    public String official(String language, String key) {
        Map<String, String> texts = official.get(language.equals("zh") ? "zh-CN" : language);
        return texts == null ? null : texts.get(key);
    }

    /** Lines a translation service has to translate for this language; the pack's own translations win. */
    public boolean needsService(Line line, String language) {
        return line.translatable && !line.language.equalsIgnoreCase(language) && official(language, line.key) == null;
    }
}
