package de.normacase.knowledge;

import java.util.List;
import java.util.Optional;

/** Geladene Aktenprofile ({@code dossier-profile.json} im Knowledge-Verzeichnis). */
public interface DossierProfiles {

    Optional<DossierProfile> profile(String profileId);

    List<DossierProfile> profiles();
}
