package de.normacase.knowledge;

import java.util.List;
import java.util.Optional;

/** loaded dossier profiles, {@code dossier-profile.json} in the knowledge directory */
public interface DossierProfiles {

    Optional<DossierProfile> profile(String profileId);

    List<DossierProfile> profiles();
}
