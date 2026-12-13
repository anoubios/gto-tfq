package com.fqt.gtotfq;

import com.fqt.gtotfq.gto.GtoQuestBook;
import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

/** FTB Quest Translator for the GregTech Odyssey modpack. */
@Mod(GtoTfq.MODID)
public class GtoTfq {
    public static final String MODID = "gtotfq";
    /** The mod's files in the game's config folder. */
    public static final String CONFIG_FOLDER = "gto-tfq";
    /** Built with -PtestBuild: records what it sees in GTO's book unless the player turns it off. */
    static final boolean TEST_BUILD = GtoTfq.class.getResource("/META-INF/gtotfq-test-build") != null;
    public static final Logger LOGGER = LogUtils.getLogger();

    public GtoTfq() {
        boolean client = FMLEnvironment.dist == Dist.CLIENT;
        if (client) TfqImport.run(FMLPaths.GAMEDIR.get()); // before Forge reads the settings
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, Config.SPEC);
        if (client) GtoQuestBook.init(FMLJavaModLoadingContext.get().getModEventBus());
        LOGGER.info("GTO-TFQ loaded");
    }
}
