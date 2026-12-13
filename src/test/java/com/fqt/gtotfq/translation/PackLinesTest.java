package com.fqt.gtotfq.translation;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Lines of the pack's FTB Quests book: language keys, often inside JSON components. */
class PackLinesTest {
    private static final Map<String, String> TEXTS = Map.of(
            "test.start", "Use the ", "test.link", "steam machine", "test.end", " to save 50% fuel",
            "test.plain", "&6Boiler&r first", "test.percent", "50%% faster");
    private static Language before;

    @BeforeAll static void installTexts() {
        before = Language.getInstance();
        Language.inject(new Language() {
            @Override public String getOrDefault(String key, String fallback) { return TEXTS.getOrDefault(key, fallback); }
            @Override public boolean has(String key) { return TEXTS.containsKey(key); }
            @Override public boolean isDefaultRightToLeft() { return false; }
            @Override public FormattedCharSequence getVisualOrder(FormattedText text) { return FormattedCharSequence.EMPTY; }
        });
    }

    @AfterAll static void restoreTexts() { Language.inject(before); }

    private static final String LINK_LINE = "[\"\", {\"color\": \"gray\", \"translate\": \"test.start\"}, "
            + "{\"underlined\": \"True\", \"clickEvent\": {\"action\": \"change_page\", \"value\": \"00AA\"}, \"translate\": \"test.link\"}, "
            + "{\"color\": \"gray\", \"translate\": \"test.end\"}]";
    private static final String RESOLVED = "[\"\", {\"color\": \"gray\", \"text\": \"Use the \"}, "
            + "{\"underlined\": \"True\", \"clickEvent\": {\"action\": \"change_page\", \"value\": \"00AA\"}, \"text\": \"steam machine\"}, "
            + "{\"color\": \"gray\", \"text\": \" to save 50% fuel\"}]";

    @Test void keysInsideComponentsBecomeTexts() {
        assertEquals(RESOLVED, TextFormatUtils.resolveTranslationKeys(LINK_LINE));
        assertEquals("{\"text\": \"steam machine\"}", TextFormatUtils.resolveTranslationKeys("{\"translate\": \"test.link\"}"));
        String unknown = "{\"translate\": \"test.unknown\"}";
        assertEquals(unknown, TextFormatUtils.resolveTranslationKeys(unknown));
        String withArguments = "{\"translate\": \"test.link\", \"with\": [\"x\"]}";
        assertEquals(withArguments, TextFormatUtils.resolveTranslationKeys(withArguments));
    }

    @Test void percentSignsAreNotFormatErrors() {
        assertEquals("50% faster", TextFormatUtils.resolveTranslationKeys("{test.percent}"));
        assertEquals(" to save 50% fuel", TextFormatUtils.resolveTranslationKeys("{test.end}"));
        assertEquals("&6Boiler&r first", TextFormatUtils.resolveTranslationKeys("{test.plain}"));
    }

    @Test void styledLineIsTranslatedAsOneSentence() {
        TextFormatUtils.TranslatableText line = TextFormatUtils.prepareForTranslation(RESOLVED, "uk");
        List<String> texts = line.getTextsForTranslation();
        assertEquals("Use the {{m0}}steam machine{{m1}} to save 50% fuel", texts.get(0));
        assertEquals(List.of("Use the ", "steam machine", " to save 50% fuel"), texts.subList(1, texts.size()));
        String result = line.reconstruct(List.of("Використовуйте {{m0}}парову машину{{m1}}, щоб заощадити 50% пального", "а", "б", "в"));
        assertEquals("[\"\", {\"color\": \"gray\", \"text\": \"Використовуйте \"}, "
                + "{\"underlined\": \"True\", \"clickEvent\": {\"action\": \"change_page\", \"value\": \"00AA\"}, \"text\": \"парову машину\"}, "
                + "{\"color\": \"gray\", \"text\": \", щоб заощадити 50% пального\"}]", result);
    }

    @Test void missingSpacesAroundLinksAreAdded() {
        String joined = "[{\"text\": \"Build a\"}, {\"text\": \"steam machine\", \"color\": \"gold\"}, {\"text\": \"now.\"}]";
        TextFormatUtils.TranslatableText line = TextFormatUtils.prepareForTranslation(joined, "uk");
        assertEquals("Build a {{m0}}steam machine {{m1}}now.", line.getTextsForTranslation().get(0));
        assertEquals("[{\"text\": \"Збудуйте \"}, {\"text\": \"парову машину\", \"color\": \"gold\"}, {\"text\": \" зараз.\"}]",
                line.reconstruct(List.of("Збудуйте{{m0}}парову машину{{m1}}зараз.", "а", "б", "в")));
    }

    @Test void partsAreTheFallback() {
        TextFormatUtils.TranslatableText line = TextFormatUtils.prepareForTranslation(RESOLVED, "uk");
        String result = line.reconstruct(List.of("Маркери {{m1}}зникли", "Використовуйте", "парову машину", "щоб заощадити 50% пального"));
        assertTrue(result.contains("\"text\": \"Використовуйте \""), result);
        assertTrue(result.contains("\"text\": \"парову машину\""), result);
        assertTrue(result.contains("\"text\": \" щоб заощадити 50% пального\""), result);
    }

    @Test void singleComponentIsUnchangedBehaviour() {
        TextFormatUtils.TranslatableText line = TextFormatUtils.prepareForTranslation("{\"text\": \"Hello there\"}", "uk");
        assertEquals(List.of("Hello there"), line.getTextsForTranslation());
        assertEquals("{\"text\": \"Привіт\"}", line.reconstruct(List.of("Привіт")));
    }

    @Test void glossaryKnowsWordsInEveryAlphabet() {
        assertTrue(GlossaryMask.pattern("котел").matcher("Паровий котел.").find());
        assertFalse(GlossaryMask.pattern("котел").matcher("котельня").find());
        assertTrue(GlossaryMask.pattern("Boiler").matcher("the boiler!").find());
        assertFalse(GlossaryMask.pattern("Boiler").matcher("Boilers").find());
        assertTrue(GlossaryMask.pattern("锅炉").matcher("把锅炉点燃").find());
        assertTrue(GlossaryMask.pattern("ME Drive").matcher("放置ME Drive到网络").find());
        GlossaryMask mask = GlossaryMask.apply("Place the ME Drive and the drive", "uk",
                List.of(new GlossaryManager.GlossaryTerm("ME Drive", "МЕ-накопичувач", "ALL"), new GlossaryManager.GlossaryTerm("Drive", "диск", "pl")));
        assertEquals("Place the {{g0}} and the drive", mask.text());
        assertEquals("Поставте МЕ-накопичувач", mask.restore("Поставте {{ g0 }}"));
    }
}
