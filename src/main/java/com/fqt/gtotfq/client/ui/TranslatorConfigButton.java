package com.fqt.gtotfq.client.ui;

import com.fqt.gtotfq.Config;
import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftblibrary.config.NameMap;
import dev.ftb.mods.ftblibrary.config.ui.EditConfigScreen;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftblibrary.ui.Panel;
import dev.ftb.mods.ftblibrary.ui.input.MouseButton;
import dev.ftb.mods.ftbquests.client.gui.quests.TabButton;
import net.minecraft.network.chat.Component;

public class TranslatorConfigButton extends TabButton {
    public TranslatorConfigButton(Panel panel) {
        super(panel, Component.translatable("gtotfq.configuration"), Icons.SETTINGS);
    }

    @Override
    public void onClicked(MouseButton button) {
        playClickSound();

        openSettings(getGui());
    }

    public static void openSettings(dev.ftb.mods.ftblibrary.ui.BaseScreen previousScreen) {
        ConfigGroup group = new ConfigGroup("gtotfq.settings", accepted -> {
            if (accepted) {
                var manager = com.fqt.gtotfq.translation.BatchTranslationManager.getInstance();
                manager.setRememberStateConfigured(manager.isRememberStateConfigured());
            }
            if (previousScreen != null) {
                previousScreen.refreshWidgets();
                previousScreen.openGui();
            }
        });
        group.setNameKey("gtotfq.settings");

        group.addString("targetLanguage", Config.TARGET_LANGUAGE.get(), Config.TARGET_LANGUAGE::set, "auto")
             .setNameKey("gtotfq.configuration.targetLanguage");

        NameMap<Config.TranslationProvider> providerNameMap = NameMap.of(Config.TranslationProvider.AUTO, Config.TranslationProvider.values())
             .nameKey(v -> v.name())
             .create();

        group.addEnum("translationProvider", Config.TRANSLATION_PROVIDER.get(), Config.TRANSLATION_PROVIDER::set, providerNameMap, Config.TranslationProvider.AUTO)
             .setNameKey("gtotfq.configuration.translationProvider");

        group.addString("deepLApiKey", com.fqt.gtotfq.SecretsConfig.getDeepLApiKey(), com.fqt.gtotfq.SecretsConfig::setDeepLApiKey, "")
             .setNameKey("gtotfq.configuration.deepLApiKey");

        group.addBool("enableLargeTextWarning", Config.ENABLE_LARGE_TEXT_WARNING.get(), Config.ENABLE_LARGE_TEXT_WARNING::set, true)
             .setNameKey("gtotfq.configuration.enableLargeTextWarning");

        group.addString("largeTextThreshold", String.valueOf(Config.LARGE_TEXT_THRESHOLD.get()), v -> {
            try {
                if (!v.isEmpty()) {
                    int val = Integer.parseInt(v.replaceAll("[^0-9]", ""));
                    Config.LARGE_TEXT_THRESHOLD.set(val);
                }
            } catch (Exception ignored) {}
        }, "2000", java.util.regex.Pattern.compile("^[0-9]*$"))
             .setNameKey("gtotfq.configuration.largeTextThreshold");

        group.addBool("enableTranslatingAnimation", Config.ENABLE_TRANSLATING_ANIMATION.get(), Config.ENABLE_TRANSLATING_ANIMATION::set, true)
             .setNameKey("gtotfq.configuration.enableTranslatingAnimation");

        group.addBool("enableTranslatedAnimation", Config.ENABLE_TRANSLATED_ANIMATION.get(), Config.ENABLE_TRANSLATED_ANIMATION::set, true)
             .setNameKey("gtotfq.configuration.enableTranslatedAnimation");

        group.addBool("enableTtsLoadingAnimation", Config.ENABLE_TTS_LOADING_ANIMATION.get(), Config.ENABLE_TTS_LOADING_ANIMATION::set, true)
             .setNameKey("gtotfq.configuration.enableTtsLoadingAnimation");

        group.addBool("enableTtsPlayingAnimation", Config.ENABLE_TTS_PLAYING_ANIMATION.get(), Config.ENABLE_TTS_PLAYING_ANIMATION::set, true)
             .setNameKey("gtotfq.configuration.enableTtsPlayingAnimation");

        group.addBool("enableTranslateButton", Config.ENABLE_TRANSLATE_BUTTON.get(), Config.ENABLE_TRANSLATE_BUTTON::set, true)
             .setNameKey("gtotfq.configuration.enableTranslateButton");

        group.addBool("enableTtsButton", Config.ENABLE_TTS_BUTTON.get(), Config.ENABLE_TTS_BUTTON::set, true)
             .setNameKey("gtotfq.configuration.enableTtsButton");

        group.addString("translationAnimationDuration", String.valueOf(Config.TRANSLATION_ANIMATION_DURATION.get()), v -> {
            try { int val = Integer.parseInt(v.replaceAll("[^0-9-]", "")); if(val > 30000 || val < 0) throw new IllegalArgumentException(); Config.TRANSLATION_ANIMATION_DURATION.set(Math.max(500, val)); } catch (Exception ignored) {}
        }, "5000", java.util.regex.Pattern.compile("^[0-9]*$")).setNameKey("gtotfq.configuration.translationAnimationDuration");

        group.addString("ttsPitch", String.valueOf(Config.TTS_PITCH.get()), v -> {
            try { double val = Double.parseDouble(v); if(val > 5.0 || val < 0.1) throw new IllegalArgumentException(); Config.TTS_PITCH.set(val); } catch (Exception ignored) {}
        }, "1.0", java.util.regex.Pattern.compile("^[0-9]*\\.?[0-9]*$")).setNameKey("gtotfq.configuration.ttsPitch");

        group.addString("ttsRate", String.valueOf(Config.TTS_RATE.get()), v -> {
            try { double val = Double.parseDouble(v); if(val > 5.0 || val < 0.1) throw new IllegalArgumentException(); Config.TTS_RATE.set(val); } catch (Exception ignored) {}
        }, "1.0", java.util.regex.Pattern.compile("^[0-9]*\\.?[0-9]*$")).setNameKey("gtotfq.configuration.ttsRate");

        group.addBool("rememberBatchTranslationState", Config.REMEMBER_BATCH_TRANSLATION_STATE.get(), Config.REMEMBER_BATCH_TRANSLATION_STATE::set, true)
             .setNameKey("gtotfq.configuration.rememberBatchTranslationState");

        if (com.fqt.gtotfq.gto.GtoQuestBook.get() != null) {
            group.addBool("translateOpenedGtoQuests", Config.TRANSLATE_OPENED_GTO_QUESTS.get(), Config.TRANSLATE_OPENED_GTO_QUESTS::set, true)
                 .setNameKey("gtotfq.configuration.translateOpenedGtoQuests");
            group.addBool("diagnostics", Config.DIAGNOSTICS.get(), Config.DIAGNOSTICS::set, false)
                 .setNameKey("gtotfq.configuration.diagnostics");
        }

        new EditConfigScreen(group).setAutoclose(previousScreen == null).openGui();
    }

    @Override
    public void draw(net.minecraft.client.gui.GuiGraphics graphics, dev.ftb.mods.ftblibrary.ui.Theme theme, int x, int y, int w, int h) {
        super.draw(graphics, theme, x, y, w, h);
        dev.ftb.mods.ftblibrary.icon.Icon.getIcon("gtotfq:textures/gui/translate.png").draw(graphics, x + w - 8, y + h - 8, 8, 8);
    }
}
