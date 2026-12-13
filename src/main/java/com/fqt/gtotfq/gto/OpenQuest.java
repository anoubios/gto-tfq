package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.GtoBook.Quest;
import com.fqt.gtotfq.translation.OrderedText;

import java.lang.Character.UnicodeScript;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * The quest in GTO's quest window; made anew whenever the window shows other texts. Many quests have
 * no title of their own, and the window shows the name of an item instead. The item has to keep its
 * name in the rest of the game, so such a title is translated for the window alone.
 */
final class OpenQuest {
    private final GtoQuestBook book;
    /** Several if their texts are the same; none if the quest has no texts, only the name of an item. */
    private final List<Quest> quests;
    /** Keys of the quest's lines as they follow each other in the window. */
    private final List<String> order;
    /** The title, if it is the name of an item; otherwise null. */
    private final String itemName;
    /** The same if it needs a translation. */
    private final Line itemTitle;

    /** @param title as the window shows it, or null */
    OpenQuest(GtoQuestBook book, List<Quest> quests, List<String> order, String title) {
        this.book = book;
        this.quests = quests;
        this.order = order;
        itemName = title == null || quests.stream().flatMap(quest -> quest.lines().stream()).flatMap(line -> book.versions(line).stream())
                .anyMatch(text -> shows(title, text)) ? null : title;
        itemTitle = itemName != null && needsTranslation(itemName, book.language()) ? GtoBook.title(itemName) : null;
    }

    /** True if the title is this text of the quest; one that is too long for the window ends with an ellipsis. */
    static boolean shows(String title, String text) {
        boolean cut = title.endsWith("…");
        String start = cut ? title.substring(0, title.length() - 1).strip() : title;
        return GtoLine.visibleParts(text).stream().map(String::strip).anyMatch(part -> cut ? part.startsWith(start) : part.equals(start));
    }

    /** Names that the game already has in the player's language have other letters than Latin or Chinese ones. */
    static boolean needsTranslation(String name, String language) {
        if (OrderedText.hasChinese(name)) return !language.startsWith("zh") && !language.startsWith("ja");
        int[] letters = name.codePoints().filter(Character::isLetter).toArray();
        for (int letter : letters) if (UnicodeScript.of(letter) != UnicodeScript.LATIN) return false;
        return letters.length > 1 && !language.equals("en");
    }

    List<Quest> quests() { return quests; }
    String itemName() { return itemName; }

    /** What the player switches between the original and the translation. */
    private List<String> ids() {
        return quests.isEmpty() ? List.of(GtoBook.title(itemName).key()) : quests.stream().map(Quest::id).toList();
    }

    String id() { return ids().get(0); }

    // ---------------------------------------------------------------- translation

    /** False if the player wants the original, whether there is a translation or not. */
    boolean isShownTranslated() { return ids().stream().allMatch(book::isShownTranslated); }

    boolean showsTranslation() { return quests.stream().anyMatch(book::showsTranslation) || translatedTitle() != null; }

    /** True if there is nothing left to ask the service for. */
    boolean isFinished() { return areTextsFinished() && isTitleFinished(); }
    boolean areTextsFinished() { return quests.stream().allMatch(book::isFinished); }
    private boolean isTitleFinished() { return itemTitle == null || book.savedTitle(itemTitle) != null; }

    /** What to draw instead of the item's name, or null. */
    String translatedTitle() {
        String text = itemTitle == null || !isShownTranslated() ? null : book.savedTitle(itemTitle);
        return text == null || text.equals(itemName) ? null : text;
    }

    void show(boolean translated) { book.show(ids(), translated); }

    /** Translates what is missing and shows it. The answer arrives on the client thread: null, or what went wrong. */
    void translate(Consumer<Throwable> finished) {
        List<Quest> missing = quests.stream().filter(quest -> !book.isFinished(quest)).toList();
        book.translate(missing, isTitleFinished() ? List.of() : List.of(itemTitle), failure -> {
            // The mod draws the title itself; only new texts need the book to read them again.
            if (failure == null && (!missing.isEmpty() || !isShownTranslated())) show(true);
            finished.accept(failure);
        });
    }

    // ---------------------------------------------------------------- reading aloud

    String spokenLanguage() {
        if (!quests.isEmpty()) return book.spokenLanguage(quests.get(0).lines());
        return translatedTitle() != null || itemTitle == null ? book.language() : itemTitle.language();
    }

    String spokenText() {
        List<String> sentences = new ArrayList<>();
        if (itemName != null) sentences.add(translatedTitle() == null ? itemName : translatedTitle());
        if (!quests.isEmpty()) {
            List<Line> lines = new ArrayList<>(quests.get(0).lines());
            // Parts that are scrolled out of view follow at the end.
            lines.sort(Comparator.comparingInt(line -> order.contains(line.key()) ? order.indexOf(line.key()) : order.size()));
            lines.forEach(line -> sentences.add(String.join(" ", GtoLine.visibleParts(book.displayed(line))).strip()));
        }
        StringBuilder text = new StringBuilder();
        for (String sentence : sentences) {
            if (sentence.isEmpty()) continue;
            if (text.length() > 0) text.append(".!?。！？…".indexOf(text.charAt(text.length() - 1)) >= 0 ? " " : ". ");
            text.append(sentence);
        }
        return text.toString();
    }

    @Override public String toString() { return ids() + (itemName == null ? "" : " titled by the item \"" + itemName + "\""); }
}
