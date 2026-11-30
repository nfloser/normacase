package de.normacase.knowledge.internal;

import de.normacase.knowledge.DossierProfile;
import de.normacase.knowledge.DossierProfiles;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Lädt beim Start alle {@code dossier-profile.json}. Eine doppelte Profil-ID verhindert den Start. */
@Component
class FileDossierProfiles implements DossierProfiles {

    private static final Logger log = LoggerFactory.getLogger(FileDossierProfiles.class);

    private final Map<String, DossierProfile> profiles;

    FileDossierProfiles(@Value("${normacase.knowledge.directory}") Path directory) {
        this.profiles = load(directory);
        log.info("Aktenprofile geladen: {}", profiles.keySet());
    }

    @Override
    public Optional<DossierProfile> profile(String profileId) {
        return Optional.ofNullable(profiles.get(profileId));
    }

    @Override
    public List<DossierProfile> profiles() {
        return List.copyOf(profiles.values());
    }

    static Map<String, DossierProfile> load(Path directory) {
        Map<String, DossierProfile> result = new TreeMap<>();
        if (!Files.isDirectory(directory)) {
            return Map.of();
        }
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.filter(p -> p.getFileName().toString().equals("dossier-profile.json"))
                    .sorted(Comparator.naturalOrder()).toList()) {
                DossierProfile profile;
                try {
                    profile = DossierProfile.read(Files.readString(file, StandardCharsets.UTF_8));
                } catch (RuntimeException e) {
                    throw new IllegalStateException("Aktenprofil ungültig: " + file + ": " + e.getMessage(), e);
                }
                if (result.putIfAbsent(profile.profileId(), profile) != null) {
                    throw new IllegalStateException("Profil-ID doppelt vorhanden: " + profile.profileId());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(result);
    }
}
