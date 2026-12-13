package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Chapter;
import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.ScreenText.Piece;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GtoBookTest {
    private final GtoBook book = TestBook.sample();

    private Line line(String place, String chinese) { return book.line(TestBook.key(place, chinese)); }

    @Test void chaptersFollowTheirNumbers() {
        assertEquals(List.of(GtoBook.INTERFACE, "first", "second", "extra"), book.chapters().stream().map(Chapter::id).toList());
        assertEquals("1. 林中小屋", book.chapter("first").title().text());
        assertEquals("2. 河边磨坊", book.chapter("second").title().text());
        assertEquals(List.of("first/axe", "first/formula"), book.chapter("first").quests().stream().map(GtoBook.Quest::id).toList());
        assertEquals(2, book.chapter("first").heading().lines().size());
    }

    @Test void interfaceCollectsLabelsAndNames() {
        List<String> keys = book.chapter(GtoBook.INTERFACE).quests().stream().flatMap(quest -> quest.lines().stream()).map(Line::key).toList();
        assertTrue(keys.contains("gtocore.questbook.detail.tasks"));
        assertTrue(keys.contains(TestBook.key("group.main", "主线")));
        assertTrue(keys.contains(TestBook.key("first", "1. 林中小屋")), "chapter names are part of the navigation");
        assertNull(book.line("gtocore.questbook.edit.delete"), "the quest editor is not in the released game");
    }

    @Test void englishIsTheSourceWhenItFits() {
        assertEquals("en", line("extra.chat", "加入我们的聊天室").language());
        Line broken = line("extra.broken", "用{锤子}敲");
        assertEquals("zh-CN", broken.language(), "the game rejects this English line, too: its style is missing");
        assertEquals("用{锤子}敲", broken.text());
        assertTrue(book.line("gtocore.questbook.status.progress").ui());
    }

    /** What the team translated from Chinese is for everyone to read; what it wrote in English stays. */
    @Test void shortEnglishVersionsNeedTranslation() {
        GtoBook book = new TestBook().line("first", "小贴士").translated("en_us", "first.axe", "石斧", "Stone Axe").line("first.axe", "Tier 1")
                .label("detail.tasks", "任务", "Quest").label("screen.help.center.key", "空格", "Space").label("screen.help.close.key", "Esc", null).build();
        assertTrue(book.needsService(book.line(TestBook.key("first.axe", "石斧")), "uk"));
        assertEquals("Stone Axe", book.line(TestBook.key("first.axe", "石斧")).text());
        assertFalse(book.needsService(book.line(TestBook.key("first.axe", "石斧")), "en"));
        assertFalse(book.needsService(book.line(TestBook.key("first.axe", "Tier 1")), "uk"));
        assertTrue(book.needsService(book.line("gtocore.questbook.detail.tasks"), "uk"));
        assertFalse(book.needsService(book.line("gtocore.questbook.screen.help.center.key"), "uk"), "the space bar is not outer space");
        assertFalse(book.needsService(book.line("gtocore.questbook.screen.help.close.key"), "uk"));
    }

    @Test void packTranslationsNeedNoService() {
        Line chat = line("extra.chat", "加入我们的聊天室");
        assertEquals("Присоединяйтесь к чату", book.official("ru", chat.key()));
        assertFalse(book.needsService(chat, "ru"));
        assertFalse(book.needsService(chat, "en"));
        assertTrue(book.needsService(chat, "uk"));
        assertFalse(book.needsService(line("first.axe", "石斧"), "zh"));
        assertFalse(book.needsService(line("first.axe", "石斧"), "zh-CN"));
        assertFalse(book.needsService(line("first.formula", "E=mc"), "uk"));
        assertNull(book.official("en", line("extra.broken", "用{锤子}敲").key()));
    }

    @Test void finderRecognisesTheOpenQuest() {
        List<GtoBook.Quest> quests = book.chapters().stream().filter(chapter -> !chapter.id().equals(GtoBook.INTERFACE))
                .flatMap(chapter -> chapter.quests().stream()).toList();
        Map<String, String> ukrainian = new HashMap<>(Map.of(TestBook.key("second.boiler", "锅炉"), "Котел",
                TestBook.key("second.boiler", "把水倒进锅炉里，然后点火"), "Налийте воду в котел, а потім розпаліть вогонь"));
        QuestFinder finder = new QuestFinder(quests, line -> {
            List<String> versions = new ArrayList<>(List.of(line.text()));
            if (ukrainian.containsKey(line.key())) versions.add(ukrainian.get(line.key()));
            return versions;
        });

        List<QuestFinder.Match> original = finder.find(List.of(new Piece("1. 林中小屋", 2, 10, 1), new Piece("任务", 80, 90, 1),
                new Piece("先找一些燧石", 60, 40, 1), new Piece("和木棍", 60, 50, 1), new Piece("石斧", 60, 20, 1.5f)));
        assertEquals("first/axe", original.get(0).quest().id());
        assertEquals(List.of(TestBook.key("first.axe", "石斧"), TestBook.key("first.axe", "先找一些燧石和木棍")), original.get(0).order());

        List<QuestFinder.Match> translated = finder.find(List.of(new Piece("Котел", 60, 20, 1), new Piece("Налийте воду в котел,", 60, 40, 1),
                new Piece("а потім розпаліть вогонь", 60, 50, 1)));
        assertEquals("second/boiler", translated.get(0).quest().id());

        assertTrue(finder.find(List.of(new Piece("Inventory", 1, 1, 1), new Piece("64", 5, 5, 1))).isEmpty());
        assertTrue(finder.find(List.of()).isEmpty());
    }

    /** A translation is often three times as long as its Chinese original. */
    @Test void originalOfATranslatedQuestIsRecognised() {
        List<GtoBook.Quest> quests = TestBook.sample().chapters().stream().flatMap(chapter -> chapter.quests().stream()).toList();
        QuestFinder finder = new QuestFinder(quests, line -> List.of(line.text(), "Дуже довгий переклад, який нічим не схожий на " + line.key().replaceAll("[0-9.]", " ")));
        List<QuestFinder.Match> matches = finder.find(List.of(new Piece("锅炉", 60, 20, 1), new Piece("把水倒进锅炉里，然后点火", 60, 40, 1)));
        assertEquals("second/boiler", matches.get(0).quest().id());
        assertTrue(matches.get(0).coverage() > 0.6, "measured by the Chinese text: " + matches.get(0).coverage());
    }

    @Test void overlayReplacesOnlyQuestTexts() {
        List<String> read = new ArrayList<>();
        OverlayMap map = new OverlayMap(Map.of("gtocore.quest.a", "原文", "item.stone", "Stone"),
                Map.of("gtocore.quest.a", "Переклад", "gtocore.quest.b", "Новий"), read::add);
        assertEquals("Переклад", map.get("gtocore.quest.a"));
        assertEquals("Новий", map.getOrDefault("gtocore.quest.b", "?"));
        assertEquals("Stone", map.get("item.stone"));
        assertEquals("?", map.getOrDefault("missing", "?"));
        assertTrue(map.containsKey("gtocore.quest.b"));
        assertFalse(map.containsKey("missing"));
        assertEquals(List.of("gtocore.quest.a", "gtocore.quest.b"), read);
        assertEquals(Map.of("gtocore.quest.a", "Переклад", "gtocore.quest.b", "Новий", "item.stone", "Stone"), new HashMap<>(map));
    }
}
