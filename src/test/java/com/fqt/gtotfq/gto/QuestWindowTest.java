package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.ScreenText.Piece;
import com.fqt.gtotfq.gto.WindowRefresh.Result;
import com.fqt.gtotfq.gto.WindowRefresh.View;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Finding GTO's quest window on the screen and giving it new texts without losing it. */
class QuestWindowTest {
    private static final List<String> TASKS = List.of("任务", "Quest");
    private static final List<String> REWARDS = List.of("奖励", "Reward");

    private static Piece text(String text, float x, float y) { return new Piece(text, x, y, 1); }

    private static QuestWindow find(List<Piece> pieces) {
        return QuestWindow.find(pieces, TASKS, REWARDS, text -> text.length() * 5);
    }

    // ---------------------------------------------------------------- where the window is

    @Test void windowIsFoundByItsHeadings() {
        List<Piece> pieces = List.of(text("A chapter", 22, 20), text("An invented quest", 197, 14), text("Locked", 100, 32),
                text("Quest", 150, 49), text("Reward", 303, 49), text("The first line of it", 90, 104), text("A pinned quest", 420, 120));
        QuestWindow window = find(pieces);
        assertEquals(84.4, window.left(), 1);
        assertEquals(396, window.right(), 1);
        assertEquals(14, window.titleY());
        assertEquals("An invented quest", window.titleText());
        assertEquals(197, window.titleLeft());
        assertEquals(List.of("An invented quest", "Locked", "Quest", "Reward", "The first line of it"),
                window.inside(pieces).stream().map(Piece::text).toList());
    }

    @Test void windowWithoutTitleIsStillFound() {
        QuestWindow window = find(List.of(text("Quest", 150, 49), text("Reward", 303, 49)));
        assertEquals(14, window.titleY());
        assertNull(window.titleText());
        assertEquals(window.right(), window.titleLeft(), "nothing is in the way of the buttons");
    }

    @Test void longTitlesTakeTwoLines() {
        List<Piece> pieces = List.of(text("A chapter", 22, 34), text("A quest with a title that does not ", 150, 32), text("fit", 230, 42),
                text("Locked", 84, 56), text("Quest", 150, 73), text("Reward", 303, 73), text("The first line of it", 90, 128));
        QuestWindow window = find(pieces);
        assertEquals("A quest with a title that does not fit", window.titleText());
        assertEquals(37, window.titleY(), "the buttons stand between both lines");
        assertEquals(150, window.titleLeft());
        assertEquals(6, window.inside(pieces).size());
    }

    @Test void otherScreensHaveNoWindow() {
        assertNull(find(List.of(text("A chapter", 22, 20), text("Quest", 150, 49))));
        assertNull(find(List.of(text("Quest", 150, 49), text("Reward", 303, 80))), "the headings share one row");
        assertNull(find(List.of(text("Reward", 150, 49), text("Quest", 303, 49))));
        assertNull(find(List.of()));
    }

    // ---------------------------------------------------------------- titles that are names of items

    @Test void namesInThePlayersLanguageStay() {
        assertTrue(OpenQuest.needsTranslation("Pottery Wheel", "uk"));
        assertTrue(OpenQuest.needsTranslation("陶轮台", "uk"));
        assertTrue(OpenQuest.needsTranslation("Workbench", "de"), "the game may lack a German name");
        assertFalse(OpenQuest.needsTranslation("Верстак", "uk"));
        assertFalse(OpenQuest.needsTranslation("Корпус LV", "uk"));
        assertFalse(OpenQuest.needsTranslation("Pottery Wheel", "en"));
        assertFalse(OpenQuest.needsTranslation("陶轮台", "zh-CN"));
        assertFalse(OpenQuest.needsTranslation("64", "uk"));
    }

    @Test void titleOfTheQuestIsNoItemName() {
        assertTrue(OpenQuest.shows("先做石斧", "先做{石斧}"));
        assertTrue(OpenQuest.shows("Eine lange Überschrift, die nicht…", "Eine lange Überschrift, die nicht in das Fenster passt"));
        assertFalse(OpenQuest.shows("Pottery Wheel", "Put the Pottery Wheel next to a chest"), "the name also occurs in the description");
        assertFalse(OpenQuest.shows("石斧", "先做{石斧}"));
    }

    @Test void onlyTheTitleIsDrawnDifferently() {
        Matrix4f place = new Matrix4f().translation(10, 5, 0);
        Piece title = text("Pottery Wheel", 209, 14);
        ScreenText.translateTitle(new ScreenText.Title(title, "Верстат"));
        try {
            ScreenText.begin();
            assertEquals("Верстат", ScreenText.add("Pottery Wheel", 199, 9, place).text());
            assertNull(ScreenText.add("Pottery Wheel", 199, 60, place), "the same name in a tooltip");
            assertNull(ScreenText.add("Another title", 199, 9, place));
            assertEquals(3, ScreenText.unnoted(() -> {
                assertNull(ScreenText.add("Верстат", 199, 9, place));
                return 3;
            }));
            assertEquals(List.of(title, text("Pottery Wheel", 209, 65), text("Another title", 209, 14)), ScreenText.end(), "noted as the book draws it");
        } finally {
            ScreenText.translateTitle(null);
        }
    }

    // ---------------------------------------------------------------- which texts it shows
    private static final GtoBook BOOK = TestBook.sample();
    private static final Map<String, String> TRANSLATED = Map.of(
            TestBook.key("first.axe", "石斧"), "Кам'яна сокира",
            TestBook.key("first.axe", "用[item]砍树"), "Рубайте дерева [item] обережно");

    private static View view(boolean translated, String... drawn) {
        List<Line> lines = BOOK.quest("first/axe").lines();
        ShownTexts texts = ShownTexts.of(lines, line -> translated ? TRANSLATED.getOrDefault(line.key(), line.text()) : line.text(),
                line -> TRANSLATED.containsKey(line.key()) ? List.of(line.text(), TRANSLATED.get(line.key())) : List.of(line.text()));
        return texts.view(List.of(drawn).stream().map(text -> text(text, 90, 50)).toList());
    }

    @Test void windowShowsOldOrNewTexts() {
        assertEquals(View.OLD_TEXT, view(true, "石斧", "先找一些燧石和木棍"));
        assertEquals(View.NEW_TEXT, view(true, "Кам'яна сокира", "先找一些燧石和木棍"), "a line without a translation is no sign");
        assertEquals(View.NEW_TEXT, view(false, "石斧"));
        assertEquals(View.OLD_TEXT, view(false, "Рубайте дерева"), "long lines are wrapped");
        assertEquals(View.OLD_TEXT, view(false, "Кам'яна со…"), "long titles are cut");
        assertEquals(View.ABSENT, view(true, "Another quest", "12", "/"));
        assertEquals(View.ABSENT, view(true));
    }

    // ---------------------------------------------------------------- opening it again

    /** A book whose abilities can be switched off one by one, as an update of the pack may do. */
    private static final class Book implements WindowRefresh.Book {
        private final List<String> actions = new ArrayList<>();
        private boolean open = true, fresh;
        private boolean back = true, forward = true, close = true, node = true, click = true;
        /** "Forward" in the same frame as "back" is ignored. */
        private boolean slow;
        /** Windows keep their first texts until the whole book is opened anew. */
        private boolean remembers;
        private boolean frameDrawn, reopened;

        private void show() {
            open = true;
            fresh = !remembers || reopened;
        }

        @Override public void back() {
            actions.add("back");
            if (back) open = false;
            frameDrawn = false;
        }
        @Override public void forward() {
            actions.add("forward");
            if (forward && !open && (frameDrawn || !slow)) show();
        }
        @Override public void close() {
            actions.add("close");
            if (close) open = false;
        }
        @Override public boolean knowsNode() { return node; }
        @Override public void clickNode() {
            actions.add("click");
            if (click && !open) show();
        }
        @Override public void reopen() {
            actions.add("reopen");
            open = false;
            reopened = true;
        }

        Result refresh() {
            WindowRefresh refresh = new WindowRefresh(this, text -> {}, 0);
            for (int frame = 1; frame < 1000; frame++) {
                frameDrawn = true;
                Result result = refresh.advance(!open ? View.ABSENT : fresh ? View.NEW_TEXT : View.OLD_TEXT, frame * 16L);
                if (result != Result.WORKING) return result;
            }
            throw new AssertionError("never finished: " + actions);
        }
    }

    @Test void historyOpensTheWindowAgainAtOnce() {
        Book book = new Book();
        assertEquals(Result.DONE, book.refresh());
        assertEquals(List.of("back", "forward"), book.actions);
    }

    @Test void slowHistoryGetsTime() {
        Book book = new Book();
        book.slow = true;
        assertEquals(Result.DONE, book.refresh());
        assertEquals(List.of("back", "forward", "forward"), book.actions);
    }

    @Test void nodeIsClickedWithoutHistory() {
        Book book = new Book();
        book.forward = false;
        assertEquals(Result.DONE, book.refresh());
        assertEquals("click", book.actions.get(book.actions.size() - 1));
        assertTrue(book.open && book.fresh);
        assertFalse(book.reopened);
    }

    @Test void closeButtonReplacesBack() {
        Book book = new Book();
        book.back = book.forward = false;
        assertEquals(Result.DONE, book.refresh());
        assertEquals(List.of("back", "forward", "back", "close", "click"), book.actions);
    }

    @Test void bookThatRemembersTextsIsOpenedAnew() {
        Book book = new Book();
        book.remembers = true;
        assertEquals(Result.DONE, book.refresh());
        assertEquals(List.of("reopen", "click"), book.actions.subList(book.actions.size() - 2, book.actions.size()));
        assertTrue(book.open && book.fresh);
    }

    @Test void windowStaysOpenWhenItCannotBeOpenedAgain() {
        Book book = new Book();
        book.back = book.forward = book.node = false;
        assertEquals(Result.FAILED, book.refresh());
        assertTrue(book.open, "the old text is better than no window");
        Book remembering = new Book();
        remembering.remembers = true;
        remembering.node = false;
        assertEquals(Result.FAILED, remembering.refresh());
        assertTrue(remembering.open);
    }

    @Test void everythingBrokenStillEnds() {
        Book book = new Book();
        book.back = book.forward = book.close = book.click = false;
        assertEquals(Result.FAILED, book.refresh());
    }
}
