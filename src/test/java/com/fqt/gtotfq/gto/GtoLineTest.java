package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.translation.GlossaryManager.GlossaryTerm;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Line format of GTO's quest book, with invented sentences. */
class GtoLineTest {
    private static final List<GlossaryTerm> NO_TERMS = List.of();

    private static String translate(String source, String answer) {
        return GtoLine.quest(source).request("uk", NO_TERMS).finish(answer);
    }

    @Test void plainLineIsSentAsIs() {
        GtoLine.Request request = GtoLine.quest("先做一把斧头").request("uk", NO_TERMS);
        assertEquals("先做一把斧头", request.text());
        assertEquals("Спочатку зробіть сокиру", request.finish("Спочатку зробіть сокиру"));
    }

    @Test void styledPartsKeepTheirBraces() {
        GtoLine line = GtoLine.quest("先做{石斧}再砍{树}");
        assertEquals("先做{{m0}}石斧{{m1}}再砍{{m2}}树{{m3}}", line.request("uk", NO_TERMS).text());
        assertEquals("Спершу зробіть {кам'яну сокиру}, потім рубайте {дерево}",
                translate("先做{石斧}再砍{树}", "Спершу зробіть {{m0}}кам'яну сокиру{{m1}}, потім рубайте {{m2}}дерево{{m3}}"));
    }

    @Test void spacesAreAddedAroundStyledWordsOfChineseLines() {
        assertEquals("Зробіть {сокиру} і рубайте",
                translate("做{斧头}砍树", "Зробіть{{m0}}сокиру{{m1}}і рубайте"));
        assertEquals("Зробіть {сокиру} і рубайте",
                translate("做{斧头}砍树", "Зробіть{{m0}} сокиру {{m1}}і рубайте"), "the space moves out of the coloured part");
        assertEquals("Зробіть {сокиру}, і рубайте",
                translate("做{斧头}砍树", "Зробіть {{m0}}сокиру{{m1}} , і рубайте"));
    }

    /** Real answers of a translation service for invented lines. */
    @Test void wordsMayMoveBetweenPlainParts() {
        assertEquals("Налийте {води} у {бронзовий котел}, а потім запаліть вогонь внизу, доки не вистачить {пари}",
                translate("把{水}倒进{青铜锅炉}，然后在下面点火，等到{蒸汽}足够为止",
                        "Налийте {{m0}}води{{m1}} у {{m2}} бронзовий котел{{m3}}, а потім запаліть вогонь внизу, доки не вистачить {{m4}} пари{{m5}}"));
        assertEquals("Do zbudowania tej maszyny potrzebujesz [item] i [item]",
                translate("你需要[item]和[item]来制作这台机器", "Do zbudowania tej maszyny potrzebujesz {{m0}} i {{m1}}"));
    }

    @Test void fullyStyledLineNeedsNoMarkers() {
        GtoLine.Request request = GtoLine.quest("{不要把它放在水里}").request("uk", NO_TERMS);
        assertEquals("不要把它放在水里", request.text());
        assertEquals("{Не кладіть це у воду}", request.finish("Не кладіть це у воду"));
    }

    /** A marker between every two words would leave the service nothing that reads like a sentence. */
    @Test void neighbouringStylesShareOneMarker() {
        assertEquals("先点击{{m0}}这里{{m1}}再关闭", GtoLine.quest("{先点击}{这里}{再关闭}").request("uk", NO_TERMS).text());
        assertEquals("{Спершу натисніть} {сюди}{, потім закрийте}",
                translate("{先点击}{这里}{再关闭}", "Спершу натисніть {{m0}}сюди{{m1}}, потім закрийте"));
        assertEquals("看{{m0}}这里{{m1}}那里{{m2}}。", GtoLine.quest("看{这里}{那里}。").request("uk", NO_TERMS).text());
        assertEquals("Дивіться {тут} {і там}.", translate("看{这里}{那里}。", "Дивіться {{m0}}тут{{m1}} і там{{m2}}."));
        assertEquals("{Увага!} {Не торкайтеся}", translate("{注意} {不要碰}", "Увага! {{m0}}Не торкайтеся"));
        assertNull(translate("{先点击}{这里}", "Спершу натисніть сюди{{m0}}"), "the second style has no words");
    }

    @Test void styledNamesNeedOneMarker() {
        assertEquals("需要{{m0}}和{{m1}}", GtoLine.quest("需要{[item]}和{[fluid]}").request("uk", NO_TERMS).text());
        assertEquals("Потрібно {[item]} та {[fluid]}", translate("需要{[item]}和{[fluid]}", "Потрібно{{m0}}та {{m1}}"));
        assertEquals("{Візьміть [item]} зараз", translate("{拿[item]}现在", "{{m0}}Візьміть {{m1}} зараз"));
    }

    @Test void itemNamesActAsWords() {        GtoLine line = GtoLine.quest("用[item]和[fluid]制作");
        assertEquals("用{{m0}}和{{m1}}制作", line.request("uk", NO_TERMS).text());
        assertEquals("Виготовте з [item] та [fluid]", translate("用[item]和[fluid]", "Виготовте з{{m0}}та{{m1}}"));
        assertEquals("Наприклад [item], [item] та [item]",
                translate("比如[item]、[item]和[item]", "Наприклад {{m0}}, {{m1}} та {{m2}}"));
    }

    @Test void lostOrMovedMarkersAreRejected() {
        assertNull(translate("做{斧头}砍{树}", "Рубайте {{m2}}дерево{{m3}} {{m0}}сокирою{{m1}}"));
        assertNull(translate("打开{网站}", "Відкрийте сайт {{m0}}{{m1}}"));
        assertNull(translate("做{斧头}砍树", "Зробіть {{m0}}сокиру і рубайте"));
        assertNull(translate("做{斧头}砍树", "Зробіть сокиру {{m0}}{{m1}} і рубайте"), "an empty styled part loses its link");
        assertNull(translate("做{斧头}砍树", ""));
    }

    @Test void damagedMarkersAreRepaired() {
        assertEquals("Зробіть {сокиру} і рубайте", translate("做{斧头}砍树", "Зробіть {{ m0 }} сокиру {м1}} і рубайте"));
    }

    @Test void piecesKeepTheOrderWhenTheSentenceFails() {
        GtoLine.PieceRequest pieces = GtoLine.quest("做{斧头}，然后砍{树}").pieces("uk", NO_TERMS);
        assertEquals(List.of("做", "斧头", "，然后砍", "树"), pieces.texts());
        assertEquals("Зробіть {сокиру}, потім рубайте {дерево}",
                pieces.finish(List.of("Зробіть", "сокиру", ", потім рубайте", "дерево")));
        assertNull(pieces.finish(List.of("Зробіть")));
    }

    /** Real answers again: the styled words stand before their empty pair of markers. */
    @Test void emptyStyledPartTakesTheWordsBeforeIt() {
        GtoLine line = GtoLine.quest("使用{扳手}右键点击机器可以{改变输出方向}");
        GtoLine.PieceRequest pieces = line.pieces("uk", NO_TERMS);
        assertEquals("Використовуйте {гайковий ключ}, щоб клацнути машину, щоб {змінити напрямок виведення}", line.request("uk", NO_TERMS).finish(
                "Використовуйте гайковий ключ {{m0}}{{m1}}, щоб клацнути машину, щоб {{m2}} змінити напрямок виведення{{m3}}", pieces,
                List.of("використання", "гайковий ключ", "Клацніть машину, щоб", "Змінити напрямок виведення")));
        GtoLine moved = GtoLine.quest("从{村民}那里可以买到[item]，价格很便宜");
        assertEquals("від {селянина} можна купити [item], ціна дешева", moved.request("uk", NO_TERMS).finish(
                "Ви можете купити {{m2}} у {{m0}} селянина {{m1}} за низькою ціною", moved.pieces("uk", NO_TERMS),
                List.of("від", "селянина", "можна купити", ", ціна дешева")), "a moved item name cannot be repaired");
    }

    @Test void piecesSeparateListedItems() {
        GtoLine.PieceRequest pieces = GtoLine.quest("需要[item]、[item]").pieces("uk", NO_TERMS);
        assertEquals("Потрібно [item], [item]", pieces.finish(List.of("Потрібно")));
    }

    @Test void indentsSurvive() {
        assertEquals("    Від команди", translate("    来自团队", "Від команди"));
        assertEquals("{    Від команди}", translate("{    来自团队}", "Від команди"));
    }

    @Test void straySymbolsAreRemoved() {
        assertEquals("R& D та інше", translate("研发等等", "R&D §aта інше".replace("§a", "§a")));
        assertEquals("Текст без дужок", translate("文本", "Текст {без} дужок​"));
        assertNotNull(translate("文本", "Текст [item] зайвий"));
        assertFalse(translate("文本", "Текст [item] зайвий").contains("[item]"));
    }

    @Test void glossaryTermsAreKept() {
        List<GlossaryTerm> terms = List.of(new GlossaryTerm("石斧", "кремінна сокира", "uk"), new GlossaryTerm("树", "дерево", "pl"));
        GtoLine.Request request = GtoLine.quest("先做{石斧}再砍树").request("uk", terms);
        assertEquals("先做{{m0}}{{g0}}{{m1}}再砍树", request.text());
        assertEquals("Потрібна {кремінна сокира} для дерева", request.finish("Потрібна {{m0}}{{g0}}{{m1}} для дерева"));
    }

    @Test void interfaceLinesKeepPlaceholders() {
        GtoLine line = GtoLine.ui("已收集 %s/%s 个苹果（%s%%）");
        GtoLine.Request request = line.request("uk", NO_TERMS);
        assertEquals("已收集 {{m0}}/{{m1}} 个苹果（{{m2}}）", request.text());
        assertEquals("Зібрано %s/%s яблук (%s%%)", request.finish("Зібрано {{m0}}/{{m1}} яблук ({{m2}})"));
        assertTrue(GtoLine.sameTokens("%s%%", "%s %%", true));
        assertFalse(GtoLine.sameTokens("%s %s", "%s", true));
    }

    @Test void onlyRealSentencesNeedTranslation() {
        assertTrue(GtoLine.needsTranslation("标题"));
        assertTrue(GtoLine.needsTranslation("Put the machine next to a chest"));
        assertFalse(GtoLine.needsTranslation("Tier 1"));
        assertFalse(GtoLine.needsTranslation("Hello World!"));
        assertFalse(GtoLine.needsTranslation("Chat: {https://example.com/some/long/path/with/words}"));
        assertFalse(GtoLine.needsTranslation("====="));
        assertFalse(GtoLine.needsTranslation(""));
    }

    @Test void visiblePartsMatchWhatIsDrawn() {
        assertEquals(List.of("先做石斧再用", "砍树"), GtoLine.visibleParts("先做{石斧}再用[item]砍树"));
        assertEquals(List.of("已收集 ", "/", " 个"), GtoLine.visibleParts("已收集 %s/%s 个"));
    }
}
