package com.fqt.gtotfq.client.ui;

import com.fqt.gtotfq.Config;
import com.fqt.gtotfq.client.ui.MenuWidgets.Control;
import com.fqt.gtotfq.client.ui.MenuWidgets.FieldRow;
import com.fqt.gtotfq.client.ui.MenuWidgets.SectionHeader;
import com.fqt.gtotfq.client.ui.MenuWidgets.Style;
import com.fqt.gtotfq.gto.GtoBook;
import com.fqt.gtotfq.gto.GtoBook.Chapter;
import com.fqt.gtotfq.gto.GtoBook.Quest;
import com.fqt.gtotfq.gto.GtoQuestBook;
import com.fqt.gtotfq.translation.BatchTranslationStatus;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftblibrary.ui.BaseScreen;
import dev.ftb.mods.ftblibrary.ui.ContextMenu;
import dev.ftb.mods.ftblibrary.ui.ContextMenuItem;
import dev.ftb.mods.ftblibrary.ui.Panel;
import dev.ftb.mods.ftblibrary.ui.PanelScrollBar;
import dev.ftb.mods.ftblibrary.ui.Theme;
import dev.ftb.mods.ftblibrary.ui.Widget;
import dev.ftb.mods.ftblibrary.ui.WidgetType;
import dev.ftb.mods.ftblibrary.ui.input.Key;
import dev.ftb.mods.ftblibrary.ui.input.MouseButton;
import dev.ftb.mods.ftblibrary.util.TooltipList;
import dev.ftb.mods.ftbquests.client.gui.FTBQuestsTheme;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Translates whole chapters of GTO's own quest book; looks and works like TFQ's menu for FTB Quests. */
public final class GtoBookMenuScreen extends BaseScreen {
    private enum Tab { TRANSLATE, SAVED, SETTINGS }
    private static final int ROW = MenuWidgets.ROW;
    private static final int GAP = 4;

    /** What a chapter row shows; counting reads every line, so it happens only when something changed. */
    private record Progress(int translated, int total, boolean saved) {}

    private final GtoQuestBook book;
    private BatchTranslationStatus status;
    private BatchTranslationStatus.Phase shownPhase;
    private BatchMenuLayout layout;
    private Tab tab = Tab.TRANSLATE;
    private Panel content;
    private PanelScrollBar scrollBar;
    private Control closeButton, displaySwitch;
    private final List<Control> tabs = new ArrayList<>();
    private Map<String, Progress> progress = new HashMap<>();
    private int countedQuests = -1;
    /** Quests without a translation, and how many of them are in the queue already. */
    private int remaining, queued;
    private int ticks;
    private Component notice = Component.empty();
    private long noticeUntil;

    public GtoBookMenuScreen(GtoQuestBook book) {
        this.book = book;
        status = book.translator().status();
    }

    @Override public Theme getTheme() { return FTBQuestsTheme.INSTANCE; }
    @Override public Component getTitle() { return Component.translatable("gtotfq.gto.menu.title"); }
    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override public boolean onClosedByKey(Key key) {
        if (!key.escOrInventory()) return false;
        closeGui(true);
        return true;
    }
    @Override public void onBack() { closeGui(true); }

    @Override public boolean onInit() {
        layout = BatchMenuLayout.forWindow(getScreen().getGuiScaledWidth(), getScreen().getGuiScaledHeight());
        setSize(layout.width(), layout.height());
        count();
        return true;
    }

    @Override public void tick() {
        status = book.translator().status();
        if (tab == Tab.TRANSLATE && content != null && status.phase() != shownPhase) refreshList();
        if (++ticks >= 20) {
            ticks = 0;
            if (status.processed() != countedQuests) count();
        }
        super.tick();
    }

    private void count() {
        countedQuests = status.processed();
        String language = book.language();
        Map<String, Progress> counted = new HashMap<>();
        for (Chapter next : book.book().chapters()) {
            counted.put(next.id(), new Progress(book.translatedQuests(next, language), next.quests().size(), book.hasSaved(next, language)));
        }
        progress = counted;
        remaining = counted.values().stream().mapToInt(next -> next.total - next.translated).sum();
        queued = status.pending();
        if (content != null && tab == Tab.SAVED) refreshList();
    }

    // ---------------------------------------------------------------- widgets

    @Override public void addWidgets() {
        tabs.clear();
        closeButton = new Control(this, Style.ICON, Component::empty, () -> closeGui(true))
                .icon(Icons.CLOSE).tooltip(() -> text("back"), null);
        add(closeButton);
        displaySwitch = new Control(this, Style.SWITCH, () -> text("display"), () -> book.showTranslations(!book.showsTranslations()))
                .checked(book::showsTranslations)
                .icon(() -> book.showsTranslations() ? Icons.ACCEPT : Icons.ACCEPT_GRAY)
                .value(() -> text(book.showsTranslations() ? "on" : "off"), () -> book.showsTranslations() ? FtbStyle.ON : FtbStyle.OFF)
                .tooltip(() -> text("display"), () -> Component.translatable("gtotfq.gto.menu.display_tooltip"));
        add(displaySwitch);
        for (Tab value : Tab.values()) {
            Control button = new Control(this, Style.TAB, () -> tabLabel(value), () -> switchTab(value)).checked(() -> tab == value);
            tabs.add(button);
            add(button);
        }
        content = new Panel(this) {
            @Override public void addWidgets() {
                switch (tab) {
                    case TRANSLATE -> addTranslateTab(this);
                    case SAVED -> book.book().chapters().forEach(next -> add(new ChapterRow(this, next)));
                    case SETTINGS -> addSettingsTab(this);
                }
            }
            @Override public void alignWidgets() {
                int y = 0;
                for (Widget widget : getWidgets()) {
                    widget.setPosAndSize(0, y, width, widget.height);
                    if (widget instanceof Panel panel) panel.alignWidgets();
                    y += widget.height + (widget instanceof ChapterRow ? 1 : GAP);
                }
            }
        };
        content.setOnlyRenderWidgetsInside(true);
        content.setOnlyInteractWithWidgetsInside(true);
        add(content);
        scrollBar = new PanelScrollBar(this, content);
        scrollBar.setScrollStep(ROW + GAP);
        add(scrollBar);
    }

    private Component tabLabel(Tab value) {
        return switch (value) {
            case TRANSLATE -> text("tab.translate");
            case SAVED -> Component.translatable("gtotfq.gto.menu.tab.chapters");
            case SETTINGS -> text("tab.settings");
        };
    }

    private void addTranslateTab(Panel panel) {
        shownPhase = status.phase();
        int labelWidth = Math.min(layout.contentWidth() / 3, 10 + getTheme().getStringWidth(text("field.language").getString()));
        panel.add(new FieldRow(panel, labelWidth, () -> text("field.language"), row -> new Control(row, Style.DROPDOWN,
                () -> Component.literal(LanguageSelectorScreen.languageName(book.language())), this::chooseLanguage)
                .icon(Icons.GLOBE).value(() -> Component.literal(book.language()), () -> FtbStyle.MUTED)
                .enabled(() -> !status.running())
                .tooltip(() -> text("field.language"), () -> text(status.running() ? "start_locked" : "language_tooltip"))));
        panel.add(new Control(panel, Style.PRIMARY, () -> Component.translatable(remaining > 0 ? "gtotfq.gto.menu.whole_book" : "gtotfq.gto.menu.all_translated", remaining),
                () -> start(book.book().chapters()))
                .enabled(() -> remaining > queued && GtoQuestBook.serviceProblem(book.language()) == null).height(20)
                .tooltip(() -> Component.translatable("gtotfq.gto.menu.whole_book", remaining), this::startHint));
        panel.add(new Control(panel, Style.BUTTON, () -> Component.translatable("gtotfq.gto.menu.one_chapter"), this::chooseChapter)
                .enabled(() -> remaining > 0)
                .tooltip(() -> Component.translatable("gtotfq.gto.menu.one_chapter"), () -> Component.translatable("gtotfq.gto.menu.one_chapter_tooltip")));
        panel.add(new Control(panel, Style.CHECK, () -> Component.translatable("gtotfq.configuration.translateOpenedGtoQuests"),
                () -> Config.TRANSLATE_OPENED_GTO_QUESTS.set(!Config.TRANSLATE_OPENED_GTO_QUESTS.get()))
                .checked(Config.TRANSLATE_OPENED_GTO_QUESTS::get).active(book::showsTranslations).height(14)
                .tooltip(() -> Component.translatable("gtotfq.configuration.translateOpenedGtoQuests"),
                        () -> Component.translatable("gtotfq.configuration.translateOpenedGtoQuests.tooltip")));
        if (status.phase() != BatchTranslationStatus.Phase.IDLE) {
            panel.add(new SectionHeader(panel, text("progress")));
            panel.add(new ProgressBlock(panel));
        }
    }

    private void addSettingsTab(Panel panel) {
        panel.add(new SectionHeader(panel, text("group.service")));
        panel.add(new Control(panel, Style.ROW, () -> text("service"), this::chooseProvider)
                .value(() -> Component.literal(BatchMenuSettings.provider() + " ▼"), () -> FtbStyle.HEADER)
                .enabled(() -> !status.running()).height(14)
                .tooltip(() -> text("service"), () -> text(status.running() ? "start_locked" : "provider_tooltip")));
        panel.add(new Control(panel, Style.ROW, () -> Component.translatable("gtotfq.glossary"), () -> new GlossaryScreen(this).openGui())
                .value(() -> Component.literal("›"), () -> FtbStyle.HEADER).height(14)
                .tooltip(() -> Component.translatable("gtotfq.glossary"), () -> Component.translatable("gtotfq.glossary.info.desc")));
        panel.add(new Control(panel, Style.ROW, () -> text("all_settings"), () -> TranslatorConfigButton.openSettings(this))
                .value(() -> Component.literal("›"), () -> FtbStyle.HEADER).height(14)
                .tooltip(() -> text("all_settings"), () -> text("more_hint")));
    }

    @Override public void alignWidgets() {
        int pad = BatchMenuLayout.PAD;
        closeButton.setPosAndSize(width - 17, 2, 14, 14);
        displaySwitch.setPosAndSize(pad, layout.switchTop(), width - pad * 2, BatchMenuLayout.SWITCH);
        int tabWidth = (width - pad * 2 - 4) / 3;
        for (int i = 0; i < tabs.size(); i++) {
            int x = pad + i * (tabWidth + 2);
            tabs.get(i).setPosAndSize(x, layout.tabsTop(), i == tabs.size() - 1 ? width - pad - x : tabWidth, BatchMenuLayout.TABS);
        }
        content.setPosAndSize(pad, layout.contentTop(false), layout.contentWidth(), layout.contentHeight(false));
        scrollBar.setPosAndSize(width - pad - BatchMenuLayout.SCROLLBAR, layout.contentTop(false), BatchMenuLayout.SCROLLBAR, content.height);
        content.alignWidgets();
    }

    @Override public void drawBackground(GuiGraphics graphics, Theme theme, int x, int y, int w, int h) {
        super.drawBackground(graphics, theme, x, y, w, h);
        FtbStyle.strip(graphics, x, y, w, BatchMenuLayout.TITLE, true);
        Icons.GLOBE.draw(graphics, x + 4, y + 2, 13, 13);
        FtbStyle.text(graphics, theme, getTitle().copy().withStyle(ChatFormatting.BOLD), x + 21, FtbStyle.textY(y, BatchMenuLayout.TITLE),
                w - 42, theme.getContentColor(WidgetType.NORMAL));
        int footer = y + layout.footerTop();
        FtbStyle.strip(graphics, x, footer, w, BatchMenuLayout.FOOTER, false);
        boolean noticeVisible = System.currentTimeMillis() < noticeUntil;
        FtbStyle.text(graphics, theme, noticeVisible ? notice : footerHint(), x + 5, FtbStyle.textY(footer, BatchMenuLayout.FOOTER),
                w - 10, noticeVisible ? FtbStyle.WARNING : FtbStyle.MUTED);
    }

    @Override public void drawForeground(GuiGraphics graphics, Theme theme, int x, int y, int w, int h) {
        FtbStyle.frame(graphics, x, y, w, h);
        super.drawForeground(graphics, theme, x, y, w, h);
    }

    private Component footerHint() {
        if (status.running() && tab != Tab.TRANSLATE) return text("footer_running", status.processed(), status.total());
        GtoQuestBook.Progress whole = book.progress();
        Component done = Component.translatable("gtotfq.gto.progress", whole.translated(), whole.total());
        return switch (tab) {
            case TRANSLATE -> done;
            case SAVED -> done.copy().append(" · ").append(Component.translatable("gtotfq.gto.menu.chapters_hint"));
            case SETTINGS -> text("saved_immediately");
        };
    }

    // ---------------------------------------------------------------- actions

    private void switchTab(Tab value) {
        if (tab == value) return;
        tab = value;
        content = null;
        count();
        refreshWidgets();
    }

    private void refreshList() {
        double scroll = scrollBar.getValue();
        content.refreshWidgets();
        content.alignWidgets();
        scrollBar.setValue(Math.max(0, Math.min(scroll, scrollBar.getMaxValue())));
    }

    private void start(List<Chapter> chapters) {
        Component problem = GtoQuestBook.serviceProblem(book.language());
        if (problem != null) {
            notice(problem);
            return;
        }
        boolean running = status.running();
        int added = book.translator().start(book.language(), chapters.stream().flatMap(next -> book.contents(next).stream()).toList());
        status = book.translator().status();
        count();
        if (added == 0) notice(Component.translatable("gtotfq.gto.menu.all_translated"));
        else if (running && chapters.size() == 1) notice(Component.translatable("gtotfq.gto.menu.goes_first", book.title(chapters.get(0))));
    }
    private Component startHint() {
        Component problem = GtoQuestBook.serviceProblem(book.language());
        return problem == null ? Component.translatable("gtotfq.gto.menu.start_tooltip") : problem;
    }

    private void pauseOrResume() {
        if (status.running()) book.translator().pause();
        else book.translator().resume();
        status = book.translator().status();
    }

    private void cancel() {
        openYesNo(text("confirm_cancel"), text("confirm_cancel_desc"), () -> {
            book.translator().cancel();
            status = book.translator().status();
        });
    }

    private void delete(Chapter target) {
        if (status.running()) return;
        openYesNo(Component.translatable("gtotfq.gto.menu.confirm_delete", book.title(target)), text("confirm_delete_desc"), () -> {
            book.delete(List.of(target), book.language());
            count();
            notice(text("deleted"));
        });
    }

    private void chooseLanguage() {
        if (!status.running()) new LanguageSelectorScreen(this, language -> {
            BatchMenuSettings.setLanguage(language);
            count();
        }, true).openGui();
    }

    private void chooseChapter() { new ChapterPicker(this).openGui(); }

    private void chooseProvider() {
        List<ContextMenuItem> items = new ArrayList<>();
        for (String provider : List.of("AUTO", "GOOGLE", "MYMEMORY", "DEEPL")) {
            items.add(new ContextMenuItem(Component.literal(provider), provider.equals(BatchMenuSettings.provider()) ? Icons.ACCEPT : Icons.GLOBE,
                    button -> BatchMenuSettings.setProvider(provider)));
        }
        openContextMenu(new ContextMenu(this, items));
    }

    private void notice(Component message) {
        notice = message;
        noticeUntil = System.currentTimeMillis() + 7000;
    }

    private static Component text(String key, Object... arguments) {
        return Component.translatable("gtotfq.batch.menu." + key, arguments);
    }

    private static Icon iconOf(Chapter chapter) { return chapter.id().equals(GtoBook.INTERFACE) ? Icons.SETTINGS : Icons.BOOK; }

    // ---------------------------------------------------------------- list entries

    private final class ProgressBlock extends Panel {
        private final List<Control> actions = new ArrayList<>();

        ProgressBlock(Panel parent) {
            super(parent);
            setHeight(switch (status.phase()) { case RUNNING, PAUSED, COMPLETED_WITH_ERRORS -> 64; default -> 44; });
        }

        @Override public void addWidgets() {
            actions.clear();
            switch (status.phase()) {
                case RUNNING, PAUSED -> {
                    action(() -> text(status.running() ? "pause" : "resume"), GtoBookMenuScreen.this::pauseOrResume, "pause_tooltip");
                    action(() -> text("cancel"), GtoBookMenuScreen.this::cancel, "cancel_tooltip");
                }
                case COMPLETED_WITH_ERRORS -> action(() -> text("retry"), () -> book.translator().retryFailed(), "retry_tooltip");
                default -> {}
            }
        }

        private void action(Supplier<Component> label, Runnable run, String tooltip) {
            Control button = new Control(this, Style.BUTTON, label, run).tooltip(label, () -> text(tooltip));
            actions.add(button);
            add(button);
        }

        @Override public void alignWidgets() {
            if (actions.isEmpty()) return;
            int buttonWidth = Math.min(110, (width - (actions.size() - 1) * GAP) / actions.size());
            for (int i = 0; i < actions.size(); i++) actions.get(i).setPosAndSize(i * (buttonWidth + GAP), height - ROW, buttonWidth, ROW);
        }

        @Override public void drawBackground(GuiGraphics g, Theme theme, int x, int y, int w, int h) {
            Color4I phaseColor = switch (status.phase()) {
                case COMPLETED -> FtbStyle.ON;
                case COMPLETED_WITH_ERRORS -> FtbStyle.OFF;
                case PAUSED -> FtbStyle.WARNING;
                default -> theme.getContentColor(WidgetType.NORMAL);
            };
            int percent = (int) Math.floor(status.fraction() * 100);
            int right = FtbStyle.textRight(g, theme, Component.literal(status.processed() + "/" + status.total() + " · " + percent + "%"),
                    x + w - 2, y + 1, w / 2, FtbStyle.MUTED);
            FtbStyle.text(g, theme, text("status." + status.phase().name().toLowerCase(Locale.ROOT)), x + 2, y + 1, w - right - 10, phaseColor);
            FtbStyle.progress(g, x, y + 12, w, 7, status.fraction(), status.failed() > 0 ? FtbStyle.WARNING : FtbStyle.ON);
            FtbStyle.text(g, theme, text("counts", status.successful(), status.failed(), status.pending()), x + 2, y + 23, w - 4, FtbStyle.MUTED);
            Quest current = book.translator().current();
            Chapter currentChapter = current == null ? null : book.book().chapter(current.chapter());
            Component detail = currentChapter == null ? text("job_language", LanguageSelectorScreen.languageName(status.language()), status.provider())
                    : text("current_quest", book.title(currentChapter));
            FtbStyle.text(g, theme, detail, x + 2, y + 34, w - 4, FtbStyle.MUTED);
        }
    }

    /** A chapter with its translated quests: a click translates it, the bin deletes its translation. */
    private final class ChapterRow extends Panel {
        private final Chapter target;
        private Control trash;

        ChapterRow(Panel parent, Chapter target) {
            super(parent);
            this.target = target;
            setHeight(18);
        }

        private Progress state() { return progress.getOrDefault(target.id(), new Progress(0, target.quests().size(), false)); }

        @Override public void addWidgets() {
            if (!state().saved) return;
            trash = new Control(this, Style.ICON, Component::empty, () -> delete(target)).icon(Icons.BIN).enabled(() -> !status.running())
                    .tooltip(() -> text("delete"), () -> text(status.running() ? "delete_locked" : "delete_one"));
            add(trash);
        }

        @Override public void alignWidgets() { if (trash != null) trash.setPosAndSize(width - 16, 2, 14, 14); }

        private boolean overRow() { return isMouseOver() && (trash == null || !trash.isMouseOver()); }

        @Override public boolean mousePressed(MouseButton button) {
            if (super.mousePressed(button)) return true;
            if (!button.isLeft() || !overRow()) return false;
            playClickSound();
            start(List.of(target));
            if (status.running()) switchTab(Tab.TRANSLATE);
            return true;
        }

        @Override public void drawBackground(GuiGraphics g, Theme theme, int x, int y, int w, int h) {
            Progress state = state();
            boolean hovered = overRow();
            boolean finished = state.translated >= state.total;
            if (hovered) FtbStyle.hover(g, x, y, w, h);
            (finished ? Icons.ACCEPT : iconOf(target)).draw(g, x + 2, y + 2, 14, 14);
            int textY = FtbStyle.textY(y, h);
            int right = x + w - 20;
            right -= FtbStyle.textRight(g, theme, Component.literal(state.translated + "/" + state.total), right, textY, 60,
                    finished ? FtbStyle.ON : state.translated > 0 ? FtbStyle.WARNING : FtbStyle.MUTED) + 6;
            FtbStyle.text(g, theme, book.title(target), x + 20, textY, right - x - 20, theme.getContentColor(WidgetType.mouseOver(hovered)));
        }

        @Override public void addMouseOverText(TooltipList list) {
            if (!overRow()) {
                super.addMouseOverText(list);
                return;
            }
            Progress state = state();
            list.add(book.title(target));
            list.add(text("row_quests", state.translated, state.total).copy().withStyle(ChatFormatting.GRAY));
            FtbStyle.tooltip(list, null, Component.translatable("gtotfq.gto.menu.row_hint"));
        }
    }

    /** Translates the chosen chapter; finished ones are ticked. */
    private final class ChapterPicker extends PickerScreen {
        ChapterPicker(BaseScreen parent) { super(parent); }

        @Override public Component getTitle() { return text("chapter_picker_title"); }
        @Override protected Component searchHint() { return text("chapter_search"); }

        @Override protected void addRows(Panel list, String query) {
            for (Chapter next : book.book().chapters()) {
                Component title = book.title(next);
                if (!matches(query, title.getString(), next.id())) continue;
                Progress state = progress.getOrDefault(next.id(), new Progress(0, next.quests().size(), false));
                list.add(new Row(list, iconOf(next), title, Component.literal(state.translated + "/" + state.total), state.translated >= state.total,
                        () -> start(List.of(next))));
            }
        }
    }
}
