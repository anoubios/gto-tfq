package com.fqt.gtotfq;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Players who used the regular FTB Quest Translator in this pack keep their settings, glossary and
 * translations: its files are copied once, on the first start of this edition. Nothing is moved or
 * deleted, so going back is possible.
 */
final class TfqImport {
    private record Copy(String from, String to) {}

    private static final List<Copy> FILES = List.of(
            new Copy("config/ftbquesttransl-client.toml", "config/gtotfq-client.toml"),
            new Copy("config/tfq_glossary.json", "config/gto-tfq/glossary.json"),
            new Copy("config/ftbqt-cache.json", "config/gto-tfq/cache.json"),
            new Copy("local/ftbquesttranslator-secrets.json", "local/gto-tfq-secrets.json"));
    private static final List<Copy> FOLDERS = List.of(
            new Copy("config/ftbqt-batch-packs", "config/gto-tfq/packs"),
            new Copy("config/tfq-batch-state", "config/gto-tfq/state"));

    private TfqImport() {}

    static void run(Path game) {
        // The folder exists from the second start on.
        if (Files.exists(game.resolve("config").resolve(GtoTfq.CONFIG_FOLDER))) return;
        int copied = 0;
        try {
            Files.createDirectories(game.resolve("config").resolve(GtoTfq.CONFIG_FOLDER));
            for (Copy file : FILES) copied += copy(game.resolve(file.from), game.resolve(file.to));
            for (Copy folder : FOLDERS) {
                Path source = game.resolve(folder.from);
                if (!Files.isDirectory(source)) continue;
                try (Stream<Path> files = Files.list(source)) {
                    for (Path file : files.toList()) copied += copy(file, game.resolve(folder.to).resolve(file.getFileName().toString()));
                }
            }
        } catch (IOException e) {
            GtoTfq.LOGGER.error("Could not copy all files of FTB Quest Translator", e);
        }
        if (copied > 0) GtoTfq.LOGGER.info("Copied {} files of FTB Quest Translator: settings, glossary and translations", copied);
    }

    private static int copy(Path source, Path target) throws IOException {
        if (!Files.isRegularFile(source) || Files.exists(target)) return 0;
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
        return 1;
    }
}
