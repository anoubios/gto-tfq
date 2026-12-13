package com.fqt.gtotfq.gto;

import com.fqt.gtotfq.Config;
import com.fqt.gtotfq.GtoTfq;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Notes what the mod sees in GTO's book, for bug reports after a pack update: a text file and a few
 * pictures of the book in the config folder. Nothing is sent anywhere.
 */
final class GtoDiagnostics {
    private static final int MAX_FRAMES = 150;
    private static final int MAX_PICTURES_PER_KIND = 10;
    private static final long MIN_INTERVAL_MS = 700;

    private final Path folder = FMLPaths.CONFIGDIR.get().resolve(GtoTfq.CONFIG_FOLDER).resolve("diagnostics");
    private boolean started;
    private int frames;
    private final Map<String, Integer> pictures = new HashMap<>();
    private long lastFrame;
    private Set<String> lastTexts = Set.of();
    private String lastQuest = "";
    private final Set<String> unknown = new HashSet<>();

    boolean enabled() { return Config.DIAGNOSTICS.get(); }

    void note(String text) {
        if (!enabled()) return;
        GtoTfq.LOGGER.info("[GTO book] {}", text);
        try {
            Files.createDirectories(folder);
            Path file = folder.resolve("report.txt");
            if (!started) {
                started = true;
                Files.deleteIfExists(file);
            }
            Files.writeString(file, LocalTime.now().withNano(0) + "  " + text + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            GtoTfq.LOGGER.warn("Could not write diagnostics: {}", e.toString());
        }
    }

    /** A GTO screen that is not the quest book, or a book this version cannot recognise. */
    void unknownScreen(Screen screen, List<ScreenText.Piece> pieces, List<String> lookups) {
        if (!enabled() || !unknown.add(screen.getClass().getName())) return;
        StringBuilder report = new StringBuilder("Not the quest book: ").append(screen.getClass().getName());
        for (Class<?> type = screen.getClass().getSuperclass(); type != null && type != Object.class; type = type.getSuperclass()) {
            report.append(" < ").append(type.getName());
        }
        report.append("\n    title: ").append(screen.getTitle()).append("\n    quest texts read: ").append(lookups.stream().limit(12).toList())
                .append("\n    drawn: ").append(pieces.stream().limit(30).map(ScreenText.Piece::text).toList());
        note(report.toString());
    }

    /** Describes a frame that differs from the last described one. */
    void frame(Screen screen, GuiGraphics graphics, List<ScreenText.Piece> pieces, QuestWindow window, OpenQuest open) {
        if (!enabled() || frames >= MAX_FRAMES || System.currentTimeMillis() - lastFrame < MIN_INTERVAL_MS) return;
        Set<String> texts = new HashSet<>();
        pieces.forEach(piece -> texts.add(piece.text()));
        long added = texts.stream().filter(text -> !lastTexts.contains(text)).count();
        String quest = String.valueOf(open);
        if (added < 6 && quest.equals(lastQuest)) return;
        lastFrame = System.currentTimeMillis();
        lastTexts = texts;
        lastQuest = quest;
        frames++;

        StringBuilder report = new StringBuilder("FRAME ").append(frames).append(" screen ").append(screen.width).append('x').append(screen.height)
                .append(" texts=").append(pieces.size()).append(" quest=").append(quest).append("\n    ").append(window);
        pieces.stream().limit(220).forEach(piece -> report.append(String.format(Locale.ROOT, "%n    %7.1f %7.1f  x%.2f  %s",
                piece.x(), piece.y(), piece.scale(), piece.text())));
        note(report.toString());
        picture(graphics, window == null ? "map" : "quest");
    }

    void picture(GuiGraphics graphics, String kind) {
        if (!enabled()) return;
        int number = pictures.merge(kind, 1, Integer::sum);
        if (number > MAX_PICTURES_PER_KIND) return;
        String name = kind + "-" + number;
        graphics.flush();
        NativeImage image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
        Util.ioPool().execute(() -> {
            try (image) {
                Files.createDirectories(folder);
                image.writeToFile(folder.resolve(name + ".png"));
            } catch (Exception e) {
                GtoTfq.LOGGER.warn("Could not save a diagnostics picture: {}", e.toString());
            }
        });
    }
}
