package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.Config;
import com.fqt.gtotfq.GtoTfq;
import com.fqt.gtotfq.client.ui.GlossaryScreen;
import com.fqt.gtotfq.client.ui.GtoBookMenuScreen;
import com.fqt.gtotfq.client.ui.StatusRings;
import com.fqt.gtotfq.client.ui.TranslatorConfigButton;
import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.GtoBook.Quest;
import com.fqt.gtotfq.gto.ScreenText.Piece;
import com.fqt.gtotfq.translation.TTSManager;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftblibrary.ui.CustomClickEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Connects TFQ to GTO's book screen. The book's classes are closed and renamed in every release, so
 * nothing here refers to them: the screen is recognised by the labels it reads, the quest window and
 * the quest in it by the texts they draw, and the buttons are added with Forge's own screen events.
 * Translating and reading aloud belong to the quest window; chapters, the glossary and the settings
 * to the bar on the right edge.
 */
final class GtoScreenHooks {
    private static final List<String> GTO_PACKAGES = List.of("com.gtolib.", "com.gtocore.");
    /** The action behind the pack's "GTO Quest Book" sidebar button. */
    private static final ResourceLocation OPEN_BOOK = new ResourceLocation("gtocore", "open_quest_book");
    /** The side buttons of a mouse go back and forward in the book. */
    private static final int MOUSE_BACK = 3;
    private static final int MOUSE_FORWARD = 4;
    /** GTO's bar on the right edge: its width, and the distance between its buttons. */
    private static final int BAR_WIDTH = 20;
    private static final int BAR_STEP = 20;
    /** In the title of the quest window, behind the quest's icon and the arrow to its chapter. */
    private static final int TITLE_OFFSET = 39;
    /** What the book's five buttons take at the right end of the title. */
    private static final int TITLE_BUTTONS = 80;
    /** The chapter list starts at the left edge; everything further right is the map. */
    private static final int LIST_EDGE = 60;
    private static final long INDEX_INTERVAL_MS = 3000;
    private static final long MESSAGE_MS = 5000;
    private static final long CLICK_OPENS_WITHIN_MS = 1500;
    private static final long REOPENS_WITHIN_MS = 3000;
    private static final long IDLE_MS = 800;
    /** The cross at the right end of the quest window's title. */
    private static final float CLOSE_BUTTON_OFFSET = 10.5f;

    private final GtoQuestBook book;
    private final GtoDiagnostics diagnostics = new GtoDiagnostics();

    private boolean broken;
    /** Name of the book's class in this release, once recognised. */
    private String bookClass;
    private Screen screen;
    private int mouseX, mouseY;
    private QuestFinder finder;
    private long finderRevision = -1;
    private boolean finderPending;
    private long lastIndexed;
    /** The book's own labels by name, and all of their texts. */
    private final Map<String, Set<String>> labels = new HashMap<>();
    private final Set<String> labelTexts = new HashSet<>();
    private long labelsRevision = -1;

    private QuestWindow window;
    private Set<String> windowTexts = Set.of();
    /** Null if no quest is open, or none that the mod knows. */
    private OpenQuest open;
    /** Stays when the window closes, unlike {@link #open}. */
    private List<Quest> lastOpen = List.of();
    private ShownTexts openTexts;
    private String openTextsState = "";
    private boolean barUsable;

    /** The last click on the map, and the quest whose window it opened. */
    private double clickX, clickY;
    private long clickedAt;
    private double nodeX, nodeY;
    private String nodeQuest;
    private boolean nodeClicked;

    private WindowRefresh refresh;
    /** The texts of the last refresh: each change of a quest's text gets one attempt. */
    private ShownTexts refreshedTexts;
    /** When the mod opened the book anew by itself; 0 at other times. */
    private long reopenedAt;
    /** Chapter names are laid out when the book opens, so new ones need a new book, too. */
    private ShownTexts refreshedNames;
    private long namesRevision = -1;
    private long mouseMovedAt;

    private boolean translating;
    private long translatedUntil;
    private long errorUntil;
    private Component error = Component.empty();

    private GtoButton translateButton, speakButton;
    private List<GtoButton> barButtons;

    private GtoScreenHooks(GtoQuestBook book) { this.book = book; }

    static void init(GtoQuestBook book) {
        GtoScreenHooks hooks = new GtoScreenHooks(book);
        hooks.listen(ScreenEvent.Opening.class, EventPriority.LOWEST, hooks::onOpening);
        hooks.listen(ScreenEvent.Closing.class, EventPriority.NORMAL, hooks::onClosing);
        hooks.listen(ScreenEvent.Render.Pre.class, EventPriority.LOWEST, hooks::onRenderPre);
        hooks.listen(ScreenEvent.Render.Post.class, EventPriority.LOWEST, hooks::onRenderPost);
        hooks.listen(ScreenEvent.MouseButtonPressed.Pre.class, EventPriority.HIGH, hooks::onMousePressed);
    }

    /** Whatever an update of the pack changes, the book must stay readable: after an error the mod leaves it alone. */
    private <T extends Event> void listen(Class<T> type, EventPriority priority, Consumer<T> listener) {
        MinecraftForge.EVENT_BUS.addListener(priority, false, type, event -> {
            if (broken) return;
            try {
                listener.accept(event);
            } catch (RuntimeException e) {
                broken = true;
                ScreenText.end();
                ScreenText.translateTitle(null);
                GtoTfq.LOGGER.error("GTO's quest book is shown without the mod's buttons until the game is restarted", e);
            }
        });
    }

    // ---------------------------------------------------------------- recognising the book

    private boolean isGtoScreen(Screen screen) {
        return screen != null && Config.SPEC.isLoaded() && !book.book().isEmpty()
                && GTO_PACKAGES.stream().anyMatch(screen.getClass().getName()::startsWith);
    }

    private boolean isBook(Screen screen) {
        return screen != null && screen.getClass().getName().equals(bookClass);
    }

    private void onOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        if (bookClass != null || !isGtoScreen(next)) return;
        // A new language object makes the screen read its labels now, which tells what it is.
        book.refresh();
        book.overlay().takeLookups();
        if (next.getTitle().getContents() instanceof TranslatableContents title && title.getKey().startsWith(GtoBook.INTERFACE_PREFIX)) {
            recognise(next, "title " + title.getKey());
        }
    }

    /** GTO has many screens; only the book names its own buttons and several quest chapters. */
    private String reasonToRecognise(List<Piece> pieces, List<String> lookups) {
        if (lookups.stream().anyMatch(key -> key.startsWith(GtoBook.INTERFACE_PREFIX + "screen."))) return "the labels it read";
        List<Line> titles = book.book().chapters().stream().map(GtoBook.Chapter::title).filter(Objects::nonNull).toList();
        if (titles.stream().filter(title -> lookups.contains(title.key())).count() >= 3) return "the chapters it read";
        Set<String> drawn = new HashSet<>();
        pieces.forEach(piece -> drawn.add(piece.text().strip()));
        long shown = titles.stream().filter(title -> book.versions(title).stream().anyMatch(text -> drawn.contains(text.strip()))).count();
        return shown >= 3 ? "the chapters it shows" : null;
    }

    private void recognise(Screen found, String reason) {
        bookClass = found.getClass().getName();
        StringBuilder parents = new StringBuilder();
        for (Class<?> type = found.getClass().getSuperclass(); type != null && type != Object.class; type = type.getSuperclass()) {
            parents.append(" < ").append(type.getName());
        }
        diagnostics.note("Book screen recognised by " + reason + parents);
    }

    private void onClosing(ScreenEvent.Closing event) {
        if (event.getScreen() != screen) return;
        screen = null;
        window = null;
        windowTexts = Set.of();
        open = null;
        ScreenText.translateTitle(null);
        if (reopenedAt == 0) refresh = null;
        TTSManager.getInstance().stop();
    }

    // ---------------------------------------------------------------- every frame

    private void onRenderPre(ScreenEvent.Render.Pre event) {
        if (isGtoScreen(event.getScreen())) ScreenText.begin();
    }

    private void onRenderPost(ScreenEvent.Render.Post event) {
        List<Piece> pieces = ScreenText.end();
        Screen current = event.getScreen();
        if (!isGtoScreen(current)) return;
        if (bookClass == null) {
            List<String> lookups = book.overlay().takeLookups();
            String reason = reasonToRecognise(pieces, lookups);
            if (reason != null) recognise(current, reason);
            else diagnostics.unknownScreen(current, pieces, lookups);
        }
        if (!isBook(current)) return;
        if (screen == null) {
            // Nothing is continued in a book the player opened later.
            if (System.currentTimeMillis() - reopenedAt > REOPENS_WITHIN_MS) refresh = null;
            reopenedAt = 0;
        }
        screen = current;
        if (mouseX != event.getMouseX() || mouseY != event.getMouseY()) mouseMovedAt = System.currentTimeMillis();
        mouseX = event.getMouseX();
        mouseY = event.getMouseY();
        if (barButtons == null) createButtons();

        boolean wasOpen = window != null;
        window = QuestWindow.find(pieces, label("detail.tasks"), label("detail.rewards"), Minecraft.getInstance().font::width);
        if (window != null && !wasOpen) nodeClicked = System.currentTimeMillis() - clickedAt < CLICK_OPENS_WITHIN_MS;
        indexQuests();
        List<Piece> inside = window == null ? List.of() : window.inside(pieces).stream()
                .filter(piece -> !allLabels().contains(piece.text().strip())).toList();
        findOpenQuest(inside);
        if (window == null && wasOpen && refresh == null) TTSManager.getInstance().stop();
        if (refresh != null) continueRefresh(inside);
        else if (window != null) refreshOldText(inside);
        else refreshOldNames(pieces);
        if (Config.TRANSLATE_OPENED_GTO_QUESTS.get() && book.showsTranslations()) book.translateInterface();
        translateOpened();
        drawButtons(event.getGuiGraphics(), current, pieces, showTitle());
        diagnostics.frame(current, event.getGuiGraphics(), pieces, window, open);
    }

    /** Every text the label may have on the screen. */
    private Set<String> label(String name) {
        readLabels();
        return labels.getOrDefault(name, Set.of());
    }

    /** "Quest", "Reward" and the like also occur inside quest texts, so they say nothing about the open quest. */
    private Set<String> allLabels() {
        readLabels();
        return labelTexts;
    }

    private void readLabels() {
        if (labelsRevision == book.revision()) return;
        labelsRevision = book.revision();
        labels.clear();
        labelTexts.clear();
        for (Line line : book.book().lines()) {
            if (!line.ui()) continue;
            Set<String> texts = new HashSet<>();
            book.versions(line).forEach(text -> texts.add(text.strip()));
            labels.put(line.key().substring(GtoBook.INTERFACE_PREFIX.length()), texts);
            labelTexts.addAll(texts);
        }
    }

    private void indexQuests() {
        long now = System.currentTimeMillis();
        // While chapters are translated in the background, texts change every few seconds.
        if (finderRevision == book.revision() || finderPending || finder != null && now - lastIndexed < INDEX_INTERVAL_MS) return;
        finderPending = true;
        lastIndexed = now;
        long revision = book.revision();
        List<Quest> candidates = book.book().chapters().stream().filter(chapter -> !chapter.id().equals(GtoBook.INTERFACE))
                .flatMap(chapter -> chapter.quests().stream()).toList();
        CompletableFuture.supplyAsync(() -> new QuestFinder(candidates, book::versions)).whenCompleteAsync((built, failure) -> {
            finderPending = false;
            finderRevision = revision;
            windowTexts = Set.of(); // look at the open window again
            if (failure == null) finder = built;
            else GtoTfq.LOGGER.error("Could not index GTO's quests", failure);
        }, Minecraft.getInstance());
    }

    private void findOpenQuest(List<Piece> inside) {
        if (window == null) {
            open = null;
            windowTexts = Set.of();
            return;
        }
        Set<String> texts = new HashSet<>();
        inside.forEach(piece -> texts.add(piece.text()));
        if (finder == null || texts.equals(windowTexts)) return;
        windowTexts = texts;
        List<QuestFinder.Match> matches = finder.find(inside);
        boolean outdated = finderRevision != book.revision();
        if (outdated && !lastOpen.isEmpty()) {
            // The index does not know the newest translations yet, so the last quest is compared as it is now.
            List<QuestFinder.Match> again = new QuestFinder(lastOpen, book::versions).find(inside);
            if (!again.isEmpty() && (matches.isEmpty() || again.get(0).score() > matches.get(0).score())) matches = again;
        }
        String title = window.titleText();
        if (matches.isEmpty()) {
            // A quest without any texts still has the name of its item; but an outdated index may only not know it.
            if (outdated && open != null && title != null && title.equals(open.itemName())) return;
            open = outdated || title == null ? null : new OpenQuest(book, List.of(), List.of(), title);
            return;
        }
        QuestFinder.Match best = matches.get(0);
        lastOpen = matches.stream().filter(best::looksLike).map(QuestFinder.Match::quest).toList();
        open = new OpenQuest(book, lastOpen, best.order(), title);
        if (nodeClicked) {
            nodeClicked = false;
            nodeX = clickX;
            nodeY = clickY;
            nodeQuest = open.id();
        }
    }

    // ---------------------------------------------------------------- showing new texts in an open window

    private ShownTexts texts(Collection<Quest> quests) {
        return ShownTexts.of(quests.stream().flatMap(quest -> quest.lines().stream()).toList(), book::displayed, book::versions);
    }

    /** Covers every way a text can change while its window is open: the button, a finished chapter, the menu. */
    private void refreshOldText(List<Piece> inside) {
        if (open == null) return;
        String quest = open.id();
        String state = quest + "@" + book.revision();
        if (!state.equals(openTextsState)) {
            openTextsState = state;
            openTexts = texts(open.quests());
        }
        if (openTexts.equals(refreshedTexts) || openTexts.view(inside) != WindowRefresh.View.OLD_TEXT) return;
        refreshedTexts = openTexts;
        refresh = new WindowRefresh(new WindowRefresh.Book() {
            @Override public void back() { press(mouseX, mouseY, MOUSE_BACK); }
            @Override public void forward() { press(mouseX, mouseY, MOUSE_FORWARD); }
            @Override public void close() { if (window != null) press(window.right() - CLOSE_BUTTON_OFFSET, window.titleY() + 4, 0); }
            @Override public boolean knowsNode() { return quest.equals(nodeQuest); }
            @Override public void clickNode() { press(nodeX, nodeY, 0); }
            @Override public void reopen() { reopenBook(); }
        }, diagnostics::note, System.currentTimeMillis());
    }

    private void continueRefresh(List<Piece> inside) {
        WindowRefresh.Result result = refresh.advance(refreshedTexts.view(inside), System.currentTimeMillis());
        if (result == WindowRefresh.Result.WORKING) return;
        refresh = null;
        if (result == WindowRefresh.Result.FAILED) fail(Component.translatable("gtotfq.gto.open_again"));
    }

    /** Passes a click to the book after the current frame. */
    private void press(double x, double y, int button) {
        Screen target = screen;
        Minecraft.getInstance().tell(() -> {
            if (target == null || Minecraft.getInstance().screen != target) return;
            target.mouseClicked(x, y, button);
            target.mouseReleased(x, y, button);
        });
    }

    /** Opens the book anew when the chapter list has old names: once they are all translated, and not under the player's hands. */
    private void refreshOldNames(List<Piece> pieces) {
        if (namesRevision == book.revision() || System.currentTimeMillis() - mouseMovedAt < IDLE_MS
                || Minecraft.getInstance().mouseHandler.isLeftPressed()) return;
        List<Piece> list = pieces.stream().filter(piece -> piece.x() < LIST_EDGE).toList();
        if (list.isEmpty()) return;
        namesRevision = book.revision();
        List<Quest> names = new ArrayList<>();
        for (GtoBook.Chapter chapter : book.book().chapters()) {
            if (chapter.heading() != null) names.add(chapter.heading());
            else chapter.quests().stream().filter(quest -> quest.chapter().equals("group")).forEach(names::add);
        }
        if (book.translator().status().running() && !names.stream().allMatch(book::isFinished)) return;
        ShownTexts texts = texts(names);
        if (texts.equals(refreshedNames) || texts.view(list) != WindowRefresh.View.OLD_TEXT) return;
        refreshedNames = texts;
        diagnostics.note("The chapter list shows old names, the book is opened again");
        reopenBook();
    }

    private void reopenBook() {
        Minecraft.getInstance().tell(() -> {
            if (screen == null) return;
            reopenedAt = System.currentTimeMillis();
            Minecraft.getInstance().setScreen(null);
            CustomClickEvent.EVENT.invoker().act(new CustomClickEvent(OPEN_BOOK));
        });
    }

    // ---------------------------------------------------------------- buttons

    private void createButtons() {
        Icon translate = Icon.getIcon("gtotfq:textures/gui/translate.png");
        Icon[] speaker = {Icon.getIcon("gtotfq:textures/gui/tts_1.png"), Icon.getIcon("gtotfq:textures/gui/tts_2.png"), Icon.getIcon("gtotfq:textures/gui/tts_3.png")};
        translateButton = new GtoButton((graphics, x, y, size, usable) -> {
            Integer ring = translateRing();
            if (ring != null) StatusRings.draw(graphics, x + size / 2, y + size / 2, ring);
            translate.draw(graphics, x, y, size, size);
        }, this::translateTooltip, this::toggleQuest);
        speakButton = new GtoButton((graphics, x, y, size, usable) -> {
            TTSManager tts = TTSManager.getInstance();
            if (tts.hasError()) StatusRings.draw(graphics, x + size / 2, y + size / 2, StatusRings.ERROR);
            else if (tts.isLoading() && Config.ENABLE_TTS_LOADING_ANIMATION.get()) StatusRings.draw(graphics, x + size / 2, y + size / 2, StatusRings.WORKING);
            boolean moving = tts.isPlaying() && Config.ENABLE_TTS_PLAYING_ANIMATION.get();
            speaker[moving ? (int) (System.currentTimeMillis() / 400 % 3) : 2].draw(graphics, x, y, size, size);
        }, this::speakTooltip, this::speak);
        barButtons = List.of(
                new GtoButton((graphics, x, y, size, usable) -> {
                    if (book.translator().status().running()) StatusRings.draw(graphics, x + size / 2, y + size / 2, StatusRings.WORKING);
                    dimmed(Icons.GLOBE, usable).draw(graphics, x, y, size, size);
                    dimmed(book.showsTranslations() ? Icons.ACCEPT : Icons.ACCEPT_GRAY, usable).draw(graphics, x + size - 7, y + size - 7, 8, 8);
                }, this::batchTooltip, () -> new GtoBookMenuScreen(book).openGui()),
                new GtoButton((graphics, x, y, size, usable) -> dimmed(Icons.NOTES, usable).draw(graphics, x, y, size, size),
                        () -> List.of(Component.translatable("gtotfq.glossary")), () -> new GlossaryScreen(null).openGui()),
                new GtoButton((graphics, x, y, size, usable) -> dimmed(Icons.SETTINGS, usable).draw(graphics, x, y, size, size),
                        () -> List.of(Component.translatable("gtotfq.configuration")), () -> TranslatorConfigButton.openSettings(null)));
    }

    private static Icon dimmed(Icon icon, boolean usable) {
        return usable ? icon : icon.withTint(Color4I.rgb(0x707070));
    }

    /** Draws the item's name in the title in the player's language. Returns where the title starts. */
    private float showTitle() {
        String text = open == null ? null : open.translatedTitle();
        ScreenText.Title title = null;
        if (text != null && window.title().size() == 1) {
            Font font = Minecraft.getInstance().font;
            // The book's own buttons take a little more room than those of the mod; the title stays in the middle.
            int room = Math.round(window.right() - window.left() - 2 * TITLE_BUTTONS);
            if (font.width(text) > room) text = font.plainSubstrByWidth(text, room - font.width("…")).strip() + "…";
            title = new ScreenText.Title(window.title().get(0), text);
        }
        ScreenText.translateTitle(title);
        return window == null ? 0 : window.titleLeft() + (title == null ? 0 : title.shift(Minecraft.getInstance().font));
    }

    private void drawButtons(GuiGraphics graphics, Screen current, List<Piece> pieces, float titleLeft) {
        // Right above GTO's own button at the bottom of its bar. The bar fills from the top, so there is room.
        int y = current.height - BAR_STEP / 2 - GtoButton.SIZE / 2 - 1 - barButtons.size() * BAR_STEP;
        for (GtoButton button : barButtons) {
            button.at(current.width - BAR_WIDTH / 2 - GtoButton.SIZE / 2, y);
            y += BAR_STEP;
        }
        barUsable = isBarUsable(pieces);
        for (GtoButton button : barButtons) button.draw(graphics, mouseX, mouseY, barUsable);

        List<GtoButton> windowButtons = windowButtons();
        if (!windowButtons.isEmpty()) {
            int width = windowButtons.size() * (GtoButton.SIZE + 1);
            boolean besideTitle = titleLeft >= window.left() + TITLE_OFFSET + width;
            // A title that fills its row leaves no place; the corner beside the centred headings is always free.
            int x = Math.round(window.left()) + (besideTitle ? TITLE_OFFSET : 4);
            int top = Math.round(besideTitle ? window.titleY() : window.headingY()) - 4;
            for (GtoButton button : windowButtons) {
                button.at(x, top).draw(graphics, mouseX, mouseY, true);
                x += GtoButton.SIZE + 1;
            }
            windowButtons.forEach(button -> button.drawTooltip(graphics, mouseX, mouseY));
        }
        if (barUsable) barButtons.forEach(button -> button.drawTooltip(graphics, mouseX, mouseY));
    }

    private List<GtoButton> windowButtons() {
        if (window == null || open == null) return List.of();
        List<GtoButton> result = new ArrayList<>();
        if (Config.ENABLE_TRANSLATE_BUTTON.get()) result.add(translateButton);
        if (Config.ENABLE_TTS_BUTTON.get()) result.add(speakButton);
        return result;
    }

    /** GTO's windows darken the bar and take its clicks. */
    private boolean isBarUsable(List<Piece> pieces) {
        if (window != null || refresh != null) return false;
        Set<String> drawn = new HashSet<>();
        pieces.forEach(piece -> drawn.add(piece.text().strip()));
        return List.of("screen.legend.locked", "screen.legend.startable").stream()
                .noneMatch(name -> label(name).stream().anyMatch(drawn::contains));
    }

    private void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!isBook(event.getScreen()) || barButtons == null) return;
        double x = event.getMouseX();
        double y = event.getMouseY();
        for (GtoButton button : barUsable ? barButtons : windowButtons()) {
            if (button.click(x, y, event.getButton())) {
                event.setCanceled(true);
                return;
            }
        }
        if (window == null && event.getButton() == 0) {
            clickX = x;
            clickY = y;
            clickedAt = System.currentTimeMillis();
        }
    }

    private static Component hint(String key, Object... arguments) {
        return Component.translatable(key, arguments).withStyle(ChatFormatting.GRAY);
    }

    private List<Component> batchTooltip() {
        GtoQuestBook.Progress progress = book.progress();
        return List.of(Component.translatable("gtotfq.batch.title"), hint("gtotfq.gto.progress", progress.translated(), progress.total()));
    }

    // ---------------------------------------------------------------- translating the open quest

    private Integer translateRing() {
        long now = System.currentTimeMillis();
        if (now < errorUntil) return StatusRings.ERROR;
        if (translating) return Config.ENABLE_TRANSLATING_ANIMATION.get() ? StatusRings.WORKING : null;
        return now < translatedUntil && Config.ENABLE_TRANSLATED_ANIMATION.get() ? StatusRings.DONE : null;
    }

    private List<Component> translateTooltip() {
        if (System.currentTimeMillis() < errorUntil) return List.of(error.copy().withStyle(ChatFormatting.RED));
        if (translating) return List.of(Component.translatable("gtotfq.translating").withStyle(ChatFormatting.YELLOW));
        if (open.isFinished() && open.showsTranslation()) {
            return List.of(Component.translatable("gtotfq.translated").withStyle(ChatFormatting.GREEN), hint("gtotfq.click_to_restore"));
        }
        return List.of(Component.translatable("gtotfq.translate"), Component.literal("(" + book.language() + ")").withStyle(ChatFormatting.GRAY));
    }

    private void toggleQuest() {
        if (open == null || translating) return;
        if (!open.isFinished()) {
            Component problem = GtoQuestBook.serviceProblem(book.language());
            if (problem != null) fail(problem);
            else translate();
        } else if (open.showsTranslation()) {
            open.show(false);
        } else {
            open.show(true);
            if (!open.showsTranslation()) fail(Component.translatable("gtotfq.gto.nothing_to_translate"));
        }
    }

    private void translate() {
        translating = true;
        errorUntil = 0;
        open.translate(failure -> {
            translating = false;
            if (failure != null) fail(Component.translatable("gtotfq.error.connection_desc"));
            else translatedUntil = System.currentTimeMillis() + Config.TRANSLATION_ANIMATION_DURATION.get();
        });
    }

    /**
     * A quest without a translation gets one when it is opened. This matters most on the map of a
     * translated chapter, which also shows quests of other chapters.
     */
    private void translateOpened() {
        if (open == null || translating || refresh != null || open.isFinished() || !open.isShownTranslated()) return;
        // The item's name in the title belongs to a translated quest, so it follows even if the player turned this off.
        if (!Config.TRANSLATE_OPENED_GTO_QUESTS.get() && !(open.areTextsFinished() && open.showsTranslation())) return;
        if (!book.mayTranslate(open.id())) return;
        diagnostics.note("Opened without a translation: " + open);
        translate();
    }

    private void fail(Component message) {
        error = message;
        errorUntil = System.currentTimeMillis() + MESSAGE_MS;
    }

    // ---------------------------------------------------------------- reading aloud

    private List<Component> speakTooltip() {
        TTSManager tts = TTSManager.getInstance();
        if (tts.hasError()) return List.of(Component.literal(tts.getLastError() == null ? "TTS Error" : tts.getLastError()).withStyle(ChatFormatting.RED));
        if (!tts.supportsLanguage(open.spokenLanguage())) return List.of(Component.translatable("gtotfq.tts.unsupported").withStyle(ChatFormatting.RED));
        return List.of(Component.translatable("gtotfq.tts.read"));
    }

    private void speak() {
        TTSManager tts = TTSManager.getInstance();
        if (tts.isPlaying() || tts.isLoading()) tts.stop();
        else if (open != null) tts.play(open.spokenText(), open.spokenLanguage());
    }
}
