package de.normacase.grouping.internal;

import de.normacase.grouping.Grouper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Grouper aus einer Tabelle im Knowledge-Verzeichnis ({@code grouper-table.json}). Die Tabelle ordnet ganze
 * Kodierungen exakt einer DRG zu; es gibt keine Gruppierungslogik. Ohne Tabelle meldet er sich als nicht verfügbar.
 */
@Component
class TableGrouper implements Grouper {

    private static final Logger log = LoggerFactory.getLogger(TableGrouper.class);

    private final GrouperTable table;

    TableGrouper(@Value("${normacase.knowledge.directory}") Path directory) {
        this.table = load(directory);
        if (table == null) {
            log.info("Kein Grouper konfiguriert");
        } else {
            log.info("Grouper geladen: {} ({}), {} Einträge", table.grouperId(), table.validationLevel(), table.entries().size());
        }
    }

    @Override
    public Info info() {
        return table == null ? new Info(null, null, null, null, null, false)
                : new Info(table.grouperId(), table.releaseId(), table.label(), table.validationLevel(), table.currency(), true);
    }

    @Override
    public Grouping group(Coding coding) {
        return table == null ? Grouping.unavailable() : table.group(coding);
    }

    static GrouperTable load(Path directory) {
        if (!Files.isDirectory(directory)) {
            return null;
        }
        List<Path> files;
        try (Stream<Path> walk = Files.walk(directory)) {
            files = walk.filter(p -> p.getFileName().toString().equals("grouper-table.json")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (files.isEmpty()) {
            return null;
        }
        if (files.size() > 1) {
            throw new IllegalStateException("Mehr als eine Grouper-Tabelle: " + files);
        }
        try {
            return GrouperTable.read(Files.readString(files.getFirst(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Grouper-Tabelle ungültig: " + files.getFirst() + ": " + e.getMessage(), e);
        }
    }
}
