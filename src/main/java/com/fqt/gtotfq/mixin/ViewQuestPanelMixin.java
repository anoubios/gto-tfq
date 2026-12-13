package com.fqt.gtotfq.mixin;

import com.fqt.gtotfq.Config;
import com.fqt.gtotfq.translation.QuestTranslationManager;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftblibrary.ui.*;
import dev.ftb.mods.ftblibrary.util.TooltipList;
import dev.ftb.mods.ftbquests.client.gui.quests.ViewQuestPanel;
import dev.ftb.mods.ftbquests.quest.Quest;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = ViewQuestPanel.class, remap = false)
public abstract class ViewQuestPanelMixin extends ModalPanel {

    @Shadow private Quest quest;
    @Shadow private BlankPanel panelContent;
    protected ViewQuestPanelMixin(Panel panel) { super(panel); }
    @Shadow public abstract Quest getViewedQuest();

    @Inject(method = "addWidgets", at = @At("TAIL"))
    private void gtotfq$addActionRow(CallbackInfo ci) {
        if (quest == null || panelContent == null) return;

        boolean showTranslate = Config.ENABLE_TRANSLATE_BUTTON.get();
        boolean showTts = Config.ENABLE_TTS_BUTTON.get();
        if (!showTranslate && !showTts) return;

        ViewQuestPanel self = (ViewQuestPanel) (Object) this;
        int iconSize = Math.min(16, self.getWidgets().stream()
                .filter(widget -> widget.getClass().getSimpleName().equals("QuestDescriptionField"))
                .mapToInt(widget -> widget.height).findFirst().orElse(12) + 2);
        int buttonCount = (showTranslate ? 1 : 0) + (showTts ? 1 : 0);

        // Preferred: beside FTB's pin and close buttons in the title bar (and its links button, when shown).
        int clusterWidth = buttonCount * iconSize + (buttonCount - 1) * 2;
        int clusterRight = self.width - iconSize * 2 - 6;
        for (Widget widget : self.getWidgets()) {
            if (widget.getClass().getSimpleName().equals("ViewQuestLinksButton") && widget.shouldDraw()) {
                clusterRight = Math.min(clusterRight, widget.posX - 2);
            }
        }
        int titleRight = (self.width + self.getGui().getTheme().getStringWidth(quest.getTitle())) / 2;
        if (titleRight + 4 <= clusterRight - clusterWidth) {
            gtotfq$addButtons(showTranslate, showTts, clusterRight - clusterWidth, 4, iconSize, 2);
            return;
        }

        // Long titles fill the title bar: use a slim row under it instead.
        int rowHeight = iconSize + 4;
        int rowY = panelContent.posY + 2;
        // Dependency arrows are siblings of panelContent, so move them as well.
        int oldContentY = panelContent.posY;
        for (Widget widget : self.getWidgets()) {
            if (widget.posY >= oldContentY) {
                widget.setY(widget.posY + rowHeight);
            }
        }
        int oldHeight = self.height;
        int maxHeight = Math.max(oldHeight, self.getParent().height - 10);
        int newHeight = Math.min(oldHeight + rowHeight, maxHeight);
        self.setHeight(newHeight);
        panelContent.setHeight(Math.max(0, panelContent.height + newHeight - oldHeight - rowHeight));
        self.setPos((self.getParent().width - self.width) / 2,
                (self.getParent().height - self.height) / 2);
        int rowWidth = buttonCount * iconSize + (buttonCount - 1) * 4;
        gtotfq$addButtons(showTranslate, showTts, (self.width - rowWidth) / 2, rowY, iconSize, 4);
    }

    @Unique
    private void gtotfq$addButtons(boolean showTranslate, boolean showTts, int x, int y, int iconSize, int gap) {
        if (showTranslate) {
            gtotfq$addTranslateButton(x, y, iconSize);
            x += iconSize + gap;
        }
        if (showTts) {
            gtotfq$addTTSButton(x, y, iconSize);
        }
    }

    @Unique
    private com.fqt.gtotfq.translation.QuestSpeechText gtotfq$getSpeechTranslation() {
        QuestTranslationManager singleManager = QuestTranslationManager.getInstance();
        com.fqt.gtotfq.translation.BatchTranslationManager batchManager = com.fqt.gtotfq.translation.BatchTranslationManager.getInstance();
        com.fqt.gtotfq.translation.QuestSpeechText batch = null;
        if (quest.getQuestChapter() != null) {
            String selectedLanguage = batchManager.getSelectedLangForChapter(quest.getQuestChapter().id);
            if (selectedLanguage != null) {
                var entry = com.fqt.gtotfq.translation.BatchTranslationCache.getInstance()
                        .getQuest(quest.getQuestChapter().id, selectedLanguage, quest.id);
                if (entry != null) {
                    batch = new com.fqt.gtotfq.translation.QuestSpeechText(selectedLanguage, entry.title, entry.subtitle, entry.description);
                }
            }
        }
        com.fqt.gtotfq.translation.QuestSpeechText single = singleManager.isActiveFor(quest.id)
                ? new com.fqt.gtotfq.translation.QuestSpeechText(singleManager.getTargetLanguage(),
                        singleManager.getTranslatedTitle(), singleManager.getTranslatedSubtitle(), singleManager.getTranslatedDescription())
                : null;
        return com.fqt.gtotfq.translation.QuestSpeechText.resolve(
                new com.fqt.gtotfq.translation.QuestSpeechText("en", null, null, null), batch, single);
    }

    @Unique
    private void gtotfq$addTTSButton(int buttonX, int buttonY, int iconSize) {
        ViewQuestPanel self = (ViewQuestPanel) (Object) this;
        dev.ftb.mods.ftblibrary.icon.Icon ttsFrame1 = Icon.getIcon("gtotfq:textures/gui/tts_1.png");
        dev.ftb.mods.ftblibrary.icon.Icon ttsFrame2 = Icon.getIcon("gtotfq:textures/gui/tts_2.png");
        dev.ftb.mods.ftblibrary.icon.Icon ttsFrame3 = Icon.getIcon("gtotfq:textures/gui/tts_3.png");
        dev.ftb.mods.ftblibrary.icon.Icon[] ttsFrames = {ttsFrame1, ttsFrame2, ttsFrame3};
        dev.ftb.mods.ftblibrary.ui.Button ttsButton = new dev.ftb.mods.ftblibrary.ui.SimpleButton(self, Component.translatable("gtotfq.tts.read"), ttsFrame3, (widget, button) -> {
            com.fqt.gtotfq.translation.QuestSpeechText speech = gtotfq$getSpeechTranslation();
            String langCode = speech.language();
            String titleT = speech.title();
            String subtitleT = speech.subtitle();
            java.util.List<String> descT = speech.description();
            if (titleT == null || titleT.isEmpty()) {
                titleT = quest.getRawTitle();
                if (titleT.isEmpty()) titleT = quest.getTitle().getString();
                titleT = gtotfq$resolveText(titleT);
            }
            if (subtitleT == null || subtitleT.isEmpty()) {
                subtitleT = quest.getRawSubtitle();
                if (subtitleT.isEmpty() && quest.getSubtitle() != null) subtitleT = quest.getSubtitle().getString();
                subtitleT = gtotfq$resolveText(subtitleT);
            }
            if (descT == null) {
                descT = new java.util.ArrayList<>();
                for (String line : quest.getRawDescription()) descT.add(gtotfq$resolveText(line));
            }

            String textToRead = titleT != null ? com.fqt.gtotfq.translation.TextFormatUtils.stripAllFormatting(titleT).trim() : "";
            if (subtitleT != null && !subtitleT.trim().isEmpty()) {
                String subStr = com.fqt.gtotfq.translation.TextFormatUtils.stripAllFormatting(subtitleT).trim();
                if (!subStr.isEmpty()) textToRead += (textToRead.isEmpty() ? "" : (textToRead.matches(".*[.!?]$") ? " " : ". ")) + subStr;
            }
            if (descT != null && !descT.isEmpty()) {
                String dStr = com.fqt.gtotfq.translation.TextFormatUtils.stripAllFormatting(String.join(" ", descT)).trim();
                if (!dStr.isEmpty()) textToRead += (textToRead.isEmpty() ? "" : (textToRead.matches(".*[.!?]$") ? " " : ". ")) + dStr;
            }
            if (com.fqt.gtotfq.translation.TTSManager.getInstance().isPlaying() || com.fqt.gtotfq.translation.TTSManager.getInstance().isLoading()) { com.fqt.gtotfq.translation.TTSManager.getInstance().stop(); return; }
            com.fqt.gtotfq.translation.TTSManager.getInstance().play(textToRead, langCode);
        }) {
            @Override public void draw(GuiGraphics graphics, Theme theme, int x, int y, int w, int h) {
                String currentLang = gtotfq$getSpeechTranslation().language();
                if (!com.fqt.gtotfq.translation.TTSManager.getInstance().supportsLanguage(currentLang) || com.fqt.gtotfq.translation.TTSManager.getInstance().hasError()) {
                    if (Config.ENABLE_TTS_PLAYING_ANIMATION.get()) {
                        float time = (System.currentTimeMillis() % 1500) / 1500f;
                        for (int ring = 0; ring < 3; ring++) { float progress = (time + ring / 3f) % 1f; int radius = 4 + (int) (progress * 8); int alpha = (int) ((1f - progress) * 120); gtotfq$drawRing(graphics, x + w/2, y + h/2, radius, 2, 0xCC0000, alpha); }
                    }
                    ttsFrame3.draw(graphics, x + 1, y + 1, w - 2, h - 2);
                } else if (com.fqt.gtotfq.translation.TTSManager.getInstance().isLoading()) {
                    if (Config.ENABLE_TTS_LOADING_ANIMATION.get()) {
                        float time = (System.currentTimeMillis() % 1500) / 1500f;
                        for (int ring = 0; ring < 3; ring++) { float progress = (time + ring / 3f) % 1f; int radius = 4 + (int) (progress * 8); int alpha = (int) ((1f - progress) * 120); gtotfq$drawRing(graphics, x + w/2, y + h/2, radius, 2, 0xFFCC00, alpha); }
                    }
                    ttsFrame3.draw(graphics, x + 1, y + 1, w - 2, h - 2);
                } else if (com.fqt.gtotfq.translation.TTSManager.getInstance().isPlaying()) {
                    if (Config.ENABLE_TTS_PLAYING_ANIMATION.get()) {
                        int frameIndex = (int) ((System.currentTimeMillis() / 400) % 3); ttsFrames[frameIndex].draw(graphics, x + 1, y + 1, w - 2, h - 2);
                    } else {
                        ttsFrame3.draw(graphics, x + 1, y + 1, w - 2, h - 2);
                    }
                } else { ttsFrame3.draw(graphics, x + 1, y + 1, w - 2, h - 2); }
            }
            @Override public void addMouseOverText(TooltipList list) {
                String currentLang = gtotfq$getSpeechTranslation().language();
                if (!com.fqt.gtotfq.translation.TTSManager.getInstance().supportsLanguage(currentLang)) { list.add(Component.translatable("gtotfq.tts.unsupported").withStyle(ChatFormatting.RED));
                } else if (com.fqt.gtotfq.translation.TTSManager.getInstance().hasError()) { String err = com.fqt.gtotfq.translation.TTSManager.getInstance().getLastError(); list.add(Component.literal(err != null ? err : "TTS Error").withStyle(ChatFormatting.RED));
                } else { list.add(Component.translatable("gtotfq.tts.read").withStyle(ChatFormatting.WHITE)); }
            }
        };
        ttsButton.setPosAndSize(buttonX, buttonY, iconSize, iconSize);
        self.add(ttsButton);
    }

    @Unique
    private void gtotfq$addTranslateButton(int buttonX, int buttonY, int iconSize) {
        ViewQuestPanel self = (ViewQuestPanel) (Object) this;
        QuestTranslationManager.getInstance().checkConnectionInBackground();
        Icon translateIcon = Icon.getIcon("gtotfq:textures/gui/translate.png");
        Button translateButton = new SimpleButton(self, QuestTranslationManager.getInstance().getStatusComponent(), translateIcon, (widget, button) -> gtotfq$onTranslateClicked()) {
            @Override public void draw(GuiGraphics graphics, Theme theme, int x, int y, int w, int h) {
                QuestTranslationManager mgr = QuestTranslationManager.getInstance();
                int cx = x + w / 2; int cy = y + h / 2;
                boolean isSupported = mgr.getActiveProvider().supportsLanguage(mgr.getTargetLanguage());
                boolean isMissingDeepLApi = Config.TRANSLATION_PROVIDER.get() == Config.TranslationProvider.DEEPL && (com.fqt.gtotfq.SecretsConfig.getDeepLApiKey() == null || com.fqt.gtotfq.SecretsConfig.getDeepLApiKey().trim().isEmpty());
                if (isMissingDeepLApi || mgr.hasConnectionError() || !isSupported) {
                    float time = (System.currentTimeMillis() % 1500) / 1500f;
                    for (int ring = 0; ring < 3; ring++) { float progress = (time + ring / 3f) % 1f; int radius = 4 + (int) (progress * 8); int alpha = (int) ((1f - progress) * 120); gtotfq$drawRing(graphics, cx, cy, radius, 2, 0xCC0000, alpha); }
                } else if (mgr.isTranslating()) {
                    if (Config.ENABLE_TRANSLATING_ANIMATION.get()) { float time = (System.currentTimeMillis() % 1500) / 1500f; for (int ring = 0; ring < 3; ring++) { float progress = (time + ring / 3f) % 1f; int radius = 4 + (int) (progress * 8); int alpha = (int) ((1f - progress) * 120); gtotfq$drawRing(graphics, cx, cy, radius, 2, 0xFFCC00, alpha); } }
                } else if (mgr.isActiveFor(quest.id) && (System.currentTimeMillis() - mgr.getTranslationTime() < Config.TRANSLATION_ANIMATION_DURATION.get())) {
                    if (Config.ENABLE_TRANSLATED_ANIMATION.get()) { float time = (System.currentTimeMillis() % 1500) / 1500f; for (int ring = 0; ring < 3; ring++) { float progress = (time + ring / 3f) % 1f; int radius = 4 + (int) (progress * 8); int alpha = (int) ((1f - progress) * 120); gtotfq$drawRing(graphics, cx, cy, radius, 2, 0x00B850, alpha); } }
                }
                translateIcon.draw(graphics, x + 1, y + 1, w - 2, h - 2);
            }
            @Override public void addMouseOverText(TooltipList list) {
                QuestTranslationManager mgr = QuestTranslationManager.getInstance();
                boolean isSupported = mgr.getActiveProvider().supportsLanguage(mgr.getTargetLanguage());
                boolean isMissingDeepLApi = Config.TRANSLATION_PROVIDER.get() == Config.TranslationProvider.DEEPL && (com.fqt.gtotfq.SecretsConfig.getDeepLApiKey() == null || com.fqt.gtotfq.SecretsConfig.getDeepLApiKey().trim().isEmpty());
                if (isMissingDeepLApi) { list.add(Component.translatable("gtotfq.error.missing_api").withStyle(ChatFormatting.RED)); list.add(Component.translatable("gtotfq.error.missing_api_desc").withStyle(ChatFormatting.GRAY));
                } else if (mgr.hasConnectionError()) { list.add(Component.translatable("gtotfq.error.connection").withStyle(ChatFormatting.RED)); list.add(Component.translatable("gtotfq.error.connection_desc").withStyle(ChatFormatting.GRAY));
                } else if (!isSupported) { list.add(Component.translatable("gtotfq.error.unsupported").withStyle(ChatFormatting.RED)); list.add(Component.translatable("gtotfq.error.unsupported_desc").withStyle(ChatFormatting.GRAY));
                } else if (mgr.isTranslating()) { list.add(Component.translatable("gtotfq.translating").withStyle(ChatFormatting.YELLOW));
                } else if (mgr.isActiveFor(quest.id)) { list.add(Component.translatable("gtotfq.translated").withStyle(ChatFormatting.GREEN)); list.add(Component.translatable("gtotfq.click_to_restore").withStyle(ChatFormatting.GRAY));
                } else { list.add(Component.translatable("gtotfq.translate").withStyle(ChatFormatting.WHITE)); list.add(Component.literal("(" + mgr.getTargetLanguage() + ")").withStyle(ChatFormatting.GRAY)); }
            }
        };
        translateButton.setPosAndSize(buttonX, buttonY, iconSize, iconSize);
        self.add(translateButton);
    }



    @Inject(method = "onClosed", at = @At("HEAD"))
    private void gtotfq$onClosed(CallbackInfo ci) { QuestTranslationManager.getInstance().clearTranslation(); com.fqt.gtotfq.translation.TTSManager.getInstance().stop(); }

    private void gtotfq$onTranslateClicked() {
        if (quest == null) return;
        QuestTranslationManager manager = QuestTranslationManager.getInstance();
        if (Config.TRANSLATION_PROVIDER.get() == Config.TranslationProvider.DEEPL && (com.fqt.gtotfq.SecretsConfig.getDeepLApiKey() == null || com.fqt.gtotfq.SecretsConfig.getDeepLApiKey().trim().isEmpty())) return;
        if (!manager.getActiveProvider().supportsLanguage(manager.getTargetLanguage())) return;
        ViewQuestPanel self = (ViewQuestPanel) (Object) this;
        String rawT = quest.getRawTitle(); if (rawT.isEmpty()) rawT = quest.getTitle().getString(); String title = gtotfq$resolveText(rawT);
        String rawS = quest.getRawSubtitle(); if (rawS.isEmpty() && quest.getSubtitle() != null) rawS = quest.getSubtitle().getString(); String subtitle = gtotfq$resolveText(rawS);
        List<String> rawDescription = quest.getRawDescription(); List<String> description = new java.util.ArrayList<>(); for (String line : rawDescription) description.add(gtotfq$resolveText(line));
        long totalChars = 0; if (title != null) totalChars += title.length(); if (subtitle != null) totalChars += subtitle.length(); for (String s : description) if (s != null) totalChars += s.length();
        if (!manager.isActiveFor(quest.id) && Config.ENABLE_LARGE_TEXT_WARNING.get() && totalChars >= Config.LARGE_TEXT_THRESHOLD.get()) {
            List<ContextMenuItem> items = new java.util.ArrayList<>();
            items.add(ContextMenuItem.title(Component.translatable("gtotfq.warning.large_quest", totalChars)).setCloseMenu(false));
            items.add(new ContextMenuItem(Component.translatable("gui.yes"), Icons.ACCEPT, b -> { manager.toggleTranslation(quest.id, title, subtitle, description, () -> { quest.clearCachedData(); self.refreshWidgets(); }); b.getGui().closeContextMenu(); quest.clearCachedData(); self.refreshWidgets(); }));
            items.add(new ContextMenuItem(Component.translatable("gui.no"), Icons.CANCEL, b -> { b.getGui().closeContextMenu(); }));
            self.getGui().openContextMenu(new ContextMenu(self.getGui(), items)); return;
        }
        manager.toggleTranslation(quest.id, title, subtitle, description, () -> { quest.clearCachedData(); self.refreshWidgets(); });
        quest.clearCachedData(); self.refreshWidgets();
    }

    @Unique private static String gtotfq$resolveText(String raw) {
        if (raw == null || raw.isEmpty()) return raw;
        String trimmed = raw.trim();
        if (trimmed.startsWith("{") && trimmed.endsWith("}") && trimmed.length() > 2) {
            String inner = trimmed.substring(1, trimmed.length() - 1);
            if (inner.startsWith("@") || inner.contains(":")) return raw;
            if (inner.startsWith("\"") || inner.startsWith("[")) return raw;
            String resolved = net.minecraft.client.resources.language.I18n.get(inner);
            if (!resolved.equals(inner)) return resolved;
        }
        return raw;
    }

    @Unique private static void gtotfq$drawRing(GuiGraphics graphics, int cx, int cy, int radius, int thickness, int color, int alpha) {
        // Callers pass 4..12 px; the buttons sit next to FTB's own title buttons, so keep the pulse close to the icon.
        radius = 3 + Math.max(0, radius - 4) * 5 / 8;
        if (alpha <= 0 || radius <= 0) return;
        int argb = (Math.min(alpha, 255) << 24) | (color & 0xFFFFFF);
        int outer = radius + thickness / 2; int inner = Math.max(0, radius - (thickness + 1) / 2);
        for (int dy = -outer; dy <= outer; dy++) {
            if (dy * dy > outer * outer) continue;
            int outerDx = (int) Math.sqrt((double) outer * outer - (double) dy * dy);
            if (inner > 0 && Math.abs(dy) < inner) { int innerDx = (int) Math.sqrt((double) inner * inner - (double) dy * dy); graphics.fill(cx - outerDx, cy + dy, cx - innerDx, cy + dy + 1, argb); graphics.fill(cx + innerDx + 1, cy + dy, cx + outerDx + 1, cy + dy + 1, argb);
            } else { graphics.fill(cx - outerDx, cy + dy, cx + outerDx + 1, cy + dy + 1, argb); }
        }
    }
}
