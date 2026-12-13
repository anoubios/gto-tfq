package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.Config;
import com.fqt.gtotfq.GtoTfq;
import com.fqt.gtotfq.SecretsConfig;
import com.fqt.gtotfq.gto.GtoBook.Chapter;
import com.fqt.gtotfq.gto.GtoBook.Line;
import com.fqt.gtotfq.gto.GtoBook.Quest;
import com.fqt.gtotfq.translation.BatchTranslationStatus;
import com.fqt.gtotfq.translation.GlossaryManager;
import com.fqt.gtotfq.translation.GlossaryManager.GlossaryTerm;
import com.fqt.gtotfq.translation.LanguageMapper;
import com.fqt.gtotfq.translation.QuestTranslationManager;
import com.fqt.gtotfq.translation.TranslationProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Everything TFQ does with GTO's own quest book. Absent when the pack's core mod is not installed. */
public final class GtoQuestBook implements GtoTranslator.Host {
    private static final String GTO_MOD = "gtocore";
    /** The pack keeps the Chinese originals in one namespace and the other languages in another. */
    private static final List<String> NAMESPACES = List.of("gtocore", "gtocore_quest");
    private static final long REFRESH_INTERVAL_MS = 2000;
    private static GtoQuestBook instance;

    private final GtoTranslations store = new GtoTranslations(
            FMLPaths.CONFIGDIR.get().resolve(GtoTfq.CONFIG_FOLDER).resolve("gto-book").toFile());
    private final GtoTranslator translator = new GtoTranslator(store, this);
    private final GtoOverlay overlay = new GtoOverlay();
    private volatile GtoBook book = GtoBook.EMPTY;
    private volatile boolean outdated = true;
    private long lastRefresh;
    private long revision;
    private Progress progress;
    private long countedAt;
    private volatile String language = "";
    private boolean shown = true;
    /** Quests the player switched by hand, against the main switch. Kept until the game is closed. */
    private final Map<String, Boolean> choices = new HashMap<>();
    /** Single quests the service has answered for. Lines it left out are not asked for on every click. */
    private final Set<String> answered = new HashSet<>();
    /** What was translated without being asked for, so a failure is not repeated over and over. */
    private final Set<String> attempted = new HashSet<>();

    private GtoQuestBook() {}

    /** Null without GTOCore. */
    public static GtoQuestBook get() { return instance; }

    public static void init(IEventBus modBus) {
        if (!ModList.get().isLoaded(GTO_MOD)) {
            GtoTfq.LOGGER.info("GTOCore is not installed: only the FTB Quests book can be translated");
            return;
        }
        instance = new GtoQuestBook();
        // The event classes are named because finding them from a lambda depends on the Java version.
        modBus.addListener(EventPriority.NORMAL, false, RegisterClientReloadListenersEvent.class,
                event -> event.registerReloadListener(instance.new TextLoader()));
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, event -> {
            if (event.phase == TickEvent.Phase.END) instance.tick();
        });
        GtoScreenHooks.init(instance);
        Runtime.getRuntime().addShutdownHook(new Thread(instance.store::flush, "GTO-TFQ-Shutdown"));
    }

    /** Reads the book's texts in every language the pack has, like the game reads its own. */
    private final class TextLoader extends SimplePreparableReloadListener<GtoBook> {
        @Override protected GtoBook prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<String, Map<String, String>> languages = new HashMap<>();
            Map<ResourceLocation, List<Resource>> files = manager.listResourceStacks("lang",
                    id -> NAMESPACES.contains(id.getNamespace()) && id.getPath().endsWith(".json"));
            files.forEach((id, stack) -> {
                String code = id.getPath().substring("lang/".length(), id.getPath().length() - ".json".length());
                Map<String, String> texts = languages.computeIfAbsent(code, key -> new HashMap<>());
                for (Resource resource : stack) {
                    try (InputStream stream = resource.open()) {
                        Language.loadFromJson(stream, (key, text) -> {
                            if (key.startsWith(GtoBook.QUEST_PREFIX) || key.startsWith(GtoBook.INTERFACE_PREFIX)) texts.put(key, text);
                        });
                    } catch (Exception e) {
                        GtoTfq.LOGGER.warn("Could not read {} from {}", id, resource.sourcePackId(), e);
                    }
                }
            });
            return new GtoBook(languages);
        }

        @Override protected void apply(GtoBook loaded, ResourceManager manager, ProfilerFiller profiler) {
            book = loaded;
            outdated = true;
            GtoTfq.LOGGER.info("GTO quest book: {} lines in {} chapters", loaded.lines().size(), loaded.chapters().size());
        }
    }

    private void tick() {
        if (book.isEmpty() || !Config.SPEC.isLoaded()) return;
        boolean otherLanguage = !language.equals(QuestTranslationManager.getInstance().getTargetLanguage());
        boolean otherState = shown != Config.SHOW_GTO_TRANSLATIONS.get();
        if (!overlay.isApplied() || otherLanguage || otherState
                || outdated && System.currentTimeMillis() - lastRefresh >= REFRESH_INTERVAL_MS) refresh();
    }

    /** Applies saved translations to the game's language. Client thread only. */
    void refresh() {
        outdated = false;
        lastRefresh = System.currentTimeMillis();
        language = QuestTranslationManager.getInstance().getTargetLanguage();
        shown = Config.SHOW_GTO_TRANSLATIONS.get();
        Map<String, String> texts = new HashMap<>();
        for (Quest quest : book.quests()) {
            if (!isShownTranslated(quest)) continue;
            for (Line line : quest.lines()) {
                String text = translation(line);
                if (text != null) texts.put(line.key(), text);
            }
        }
        overlay.apply(texts);
        revision++;
    }

    /** The saved or the pack's own translation; null if there is none or the game already shows it. */
    private String translation(Line line) {
        String text = store.get(language, line.key());
        if (text == null) text = book.official(language, line.key());
        return text == null || text.equals(overlay.original(line.key())) ? null : text;
    }

    private boolean isShownTranslated(Quest quest) { return isShownTranslated(quest.id()); }
    /** False if the player wants the original: of this quest, or of the whole book. */
    boolean isShownTranslated(String id) { return choices.getOrDefault(id, shown); }

    // ---------------------------------------------------------------- state for the interface

    public GtoTranslator translator() { return translator; }
    public String language() { return QuestTranslationManager.getInstance().getTargetLanguage(); }
    /** Changes whenever other texts may be on the screen. */
    long revision() { return revision; }
    GtoOverlay overlay() { return overlay; }

    /** True when the quest has translated lines and they are on the screen. */
    public boolean showsTranslation(Quest quest) { return isShownTranslated(quest) && hasTranslation(quest); }

    private boolean hasTranslation(Quest quest) { return quest.lines().stream().anyMatch(line -> translation(line) != null); }

    /** The text the player sees for this line now. */
    public String displayed(Line line) {
        Quest quest = book.quest(line.chapter() + "/" + line.quest());
        String text = quest == null || isShownTranslated(quest) ? translation(line) : null;
        if (text == null) text = overlay.original(line.key());
        return text == null ? book.official("zh-CN", line.key()) : text;
    }

    /** Every text the line may have on the screen right now or had a moment ago. */
    Collection<String> versions(Line line) {
        List<String> result = new ArrayList<>();
        for (String text : new String[]{translation(line), overlay.original(line.key()), book.official("zh-CN", line.key()), line.text()}) {
            if (text != null && !result.contains(text)) result.add(text);
        }
        return result;
    }

    public Component title(Chapter chapter) {
        if (chapter.id().equals(GtoBook.INTERFACE)) return Component.translatable("gtotfq.gto.interface");
        return Component.literal(chapter.title() == null ? chapter.id() : String.join(" ", GtoLine.visibleParts(displayed(chapter.title()))));
    }

    /** Quests of the real chapters. */
    public record Progress(int translated, int total) {}

    /** How much of the whole book can be read in the chosen language; counted again every two seconds at most. */
    public Progress progress() {
        long now = System.currentTimeMillis();
        if (progress == null || now - countedAt > REFRESH_INTERVAL_MS) {
            String target = language();
            int translated = 0;
            int total = 0;
            for (Chapter chapter : book.chapters()) {
                if (chapter.id().equals(GtoBook.INTERFACE)) continue;
                translated += translatedQuests(chapter, target);
                total += chapter.quests().size();
            }
            progress = new Progress(translated, total);
            countedAt = now;
        }
        return progress;
    }

    public int translatedQuests(Chapter chapter, String language) {
        return (int) chapter.quests().stream().filter(quest -> translator.isComplete(quest, language)).count();
    }

    /** True if anything of this chapter was translated by the service and can be deleted. */
    public boolean hasSaved(Chapter chapter, String language) {
        return contents(chapter).stream().flatMap(quest -> quest.lines().stream()).anyMatch(line -> store.get(language, line.key()) != null);
    }

    /** The quests of a chapter together with its own title. */
    public List<Quest> contents(Chapter chapter) {
        List<Quest> result = new ArrayList<>();
        if (chapter.heading() != null) result.add(chapter.heading());
        result.addAll(chapter.quests());
        return result;
    }

    public void delete(Collection<Chapter> chapters, String language) {
        List<String> keys = chapters.stream().flatMap(chapter -> contents(chapter).stream())
                .flatMap(quest -> quest.lines().stream()).map(Line::key).toList();
        store.remove(language, keys);
        attempted.clear();
        refresh();
    }

    public void showTranslations(boolean show) {
        choices.clear();
        Config.SHOW_GTO_TRANSLATIONS.set(show);
        refresh();
    }

    public boolean showsTranslations() { return shown; }

    void show(Collection<String> quests, boolean translated) {
        quests.forEach(id -> choices.put(id, translated));
        refresh();
    }

    /** Translates and saves what is missing. The answer arrives on the client thread. */
    void translate(Collection<Quest> quests, Collection<Line> titles, Consumer<Throwable> finished) {
        String target = language();
        translator.translateNow(quests, titles, target, error -> Minecraft.getInstance().execute(() -> {
            if (error == null) quests.forEach(quest -> answered.add(target + quest.id()));
            finished.accept(error);
        }));
    }

    /** True if every line is translated, or as many as the service can do. */
    boolean isFinished(Quest quest) {
        String target = language();
        return translator.isComplete(quest, target) || answered.contains(target + quest.id()) && hasTranslation(quest);
    }

    /** True if the mod may translate this by itself now: once per session, with a service that works. */
    boolean mayTranslate(String id) { return serviceProblem(language()) == null && attempted.add(language() + id); }

    /** The names of chapters and the book's own labels, which the player sees before opening any quest. */
    void translateInterface() {
        Chapter labels = book.chapter(GtoBook.INTERFACE);
        if (labels == null || !mayTranslate(labels.id())) return;
        List<Quest> missing = labels.quests().stream().filter(quest -> !isFinished(quest)).toList();
        if (!missing.isEmpty()) translate(missing, List.of(), error -> refresh());
    }

    /** The saved translation of an item's name in a title, or null. */
    String savedTitle(Line title) { return store.get(language(), title.key()); }

    /** The language the line is spoken in: the translation's, or the one the pack shows. */
    String spokenLanguage(Collection<Line> lines) {
        for (Line line : lines) {
            Quest quest = book.quest(line.chapter() + "/" + line.quest());
            if (quest != null && isShownTranslated(quest) && translation(line) != null) return language;
        }
        String shownText = lines.stream().map(this::displayed).reduce("", String::concat);
        if (com.fqt.gtotfq.translation.OrderedText.hasChinese(shownText)) return "zh-CN";
        String game = LanguageMapper.getApiLanguageCode(Minecraft.getInstance().options.languageCode);
        boolean official = lines.stream().anyMatch(line -> book.official(game, line.key()) != null);
        return official ? game : "en";
    }

    /** Why the chosen service cannot translate now, or null. */
    public static Component serviceProblem(String language) {
        if (Config.TRANSLATION_PROVIDER.get() == Config.TranslationProvider.DEEPL && SecretsConfig.getDeepLApiKey().isBlank()) {
            return Component.translatable("gtotfq.error.missing_api_desc");
        }
        return QuestTranslationManager.getInstance().getActiveProvider().supportsLanguage(language) ? null
                : Component.translatable("gtotfq.error.unsupported_desc");
    }

    // ---------------------------------------------------------------- what the translator needs

    @Override public GtoBook book() { return book; }
    @Override public TranslationProvider provider() { return QuestTranslationManager.getInstance().getActiveProvider(); }
    @Override public CompletableFuture<List<String>> request(List<String> texts, String source, String language) {
        return QuestTranslationManager.getInstance().request(texts, source, language);
    }
    @Override public List<GlossaryTerm> glossary() { return List.copyOf(GlossaryManager.getInstance().getGlossary()); }
    @Override public void changed() { outdated = true; }

    @Override public void batchEvent(GtoTranslator.Event event, BatchTranslationStatus status) {
        Minecraft.getInstance().execute(() -> {
            outdated = true;
            progress = null;
            if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.displayClientMessage(message(event, status), false);
        });
    }

    private Component message(GtoTranslator.Event event, BatchTranslationStatus status) {
        return switch (event) {
            case STARTED -> Component.translatable("gtotfq.batch.chat_started", status.language(), status.pending());
            case PROGRESS -> Component.translatable("gtotfq.batch.chat_progress", (int) (status.fraction() * 100), status.processed(), status.total());
            // One finished chapter is not the whole book, so the message says how far the book is.
            case COMPLETED -> status.failed() == 0
                    ? Component.translatable("gtotfq.gto.chat_completed", status.total(), progress().translated(), progress().total())
                    : Component.translatable("gtotfq.batch.chat_completed_errors", status.failed());
            case PAUSED_BY_ERRORS -> Component.translatable("gtotfq.batch.chat_paused_errors");
            case STOPPED -> Component.translatable("gtotfq.batch.chat_stopped");
        };
    }
}
