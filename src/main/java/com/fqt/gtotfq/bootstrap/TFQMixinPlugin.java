package com.fqt.gtotfq.bootstrap;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Check discovered mod metadata before Mixin even reads the FTB integration classes. */
public final class TFQMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("GTO-TFQ-Startup");
    private static final List<StartupDependencyReport.Requirement> REQUIREMENTS = List.of(
            new StartupDependencyReport.Requirement("ftbquests", "FTB Quests", "2001.4.0"),
            new StartupDependencyReport.Requirement("ftblibrary", "FTB Library", "2001.2.0"));
    private static final List<String> FTB_MIXINS = List.of("ViewQuestPanelMixin", "QuestMixin",
            "QuestObjectBaseMixin", "OtherButtonsPanelTopMixin");
    /** Needed for GTO's own book; they only touch the game itself. */
    private static final Set<String> BOOK_MIXINS = Set.of("ClientLanguageAccessor", "FontMixin", "I18nAccessor");
    /** The regular edition. Both would add the same buttons to the FTB Quests book. */
    private static final String TFQ = "ftbquesttransl";
    private boolean enabled;

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() {
        if (FMLLoader.getDist() != Dist.CLIENT) return List.of();
        var loading = FMLLoader.getLoadingModList();
        if (loading == null) {
            LOGGER.error("Mod discovery is not ready; skipping FTB integration");
            return List.of();
        }
        if (isTfqInstalled()) {
            LOGGER.warn("FTB Quest Translator is installed as well. It keeps the FTB Quests book, GTO-TFQ only translates GTO's own one. "
                    + "Remove FTB Quest Translator to get everything from GTO-TFQ");
            return List.of();
        }
        var installed = new HashMap<String, String>();
        for (var requirement : REQUIREMENTS) {
            // The sorted getMods() list can be empty after a dependency error. Read all discovered files.
            var file = loading.getModFileById(requirement.id());
            if (file != null) file.getMods().stream().filter(mod -> requirement.id().equals(mod.getModId()))
                    .findFirst().ifPresent(mod -> installed.put(requirement.id(), mod.getVersion().toString()));
        }
        var report = StartupDependencyReport.inspect("1.20.1", "Forge", REQUIREMENTS, installed,
                (version, minimum) -> new DefaultArtifactVersion(version).compareTo(new DefaultArtifactVersion(minimum)) >= 0);
        if (!report.compatible()) {
            StartupDependencyDialog.showAndExit(report, FMLLoader.getGamePath());
            return List.of();
        }
        enabled = true;
        return FTB_MIXINS;
    }

    private static boolean isTfqInstalled() {
        var loading = FMLLoader.getLoadingModList();
        return loading != null && loading.getModFileById(TFQ) != null;
    }

    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String name = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        if (BOOK_MIXINS.contains(name)) return true;
        return name.equals("LanguageEntryMixin") ? !isTfqInstalled() : enabled;
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
