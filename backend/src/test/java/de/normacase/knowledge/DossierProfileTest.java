package de.normacase.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.normacase.common.InvalidDocumentException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DossierProfileTest {

    static String drg() throws Exception {
        return Files.readString(Path.of("../knowledge/public-reference/drg-akte/dossier-profile.json"), StandardCharsets.UTF_8);
    }

    @Test
    void readsTheDrgProfileAsUnapprovedPublicReference() throws Exception {
        DossierProfile profile = DossierProfile.read(drg());
        assertThat(profile.profileId()).isEqualTo("public-reference.drg-akte");
        assertThat(profile.validationLevel()).isEqualTo("PUBLIC_REFERENCE");
        assertThat(profile.reviewState()).isEqualTo("NEEDS_DOMAIN_REVIEW");
        assertThat(profile.classLabels()).containsEntry("AD010103", "Entlassungsbericht intern");
        assertThat(profile.topic("PRIMAERE_FEHLBELEGUNG")).get()
                .satisfies(t -> assertThat(t.documentClasses()).contains("AU190102", "AD010103"));
    }

    @Test
    void rejectsUnknownClassInTopic() throws Exception {
        String broken = drg().replace("\"AU050101\", \"AU190101\"", "\"AU050101\", \"ZZ999999\"");
        assertThatThrownBy(() -> DossierProfile.read(broken)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void rejectsApprovedPublicReference() throws Exception {
        String broken = drg().replace("\"NEEDS_DOMAIN_REVIEW\"", "\"APPROVED\"");
        assertThatThrownBy(() -> DossierProfile.read(broken)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void rejectsUnknownProperties() throws Exception {
        String broken = drg().replace("\"formatVersion\": 1,", "\"formatVersion\": 1, \"script\": \"x\",");
        assertThatThrownBy(() -> DossierProfile.read(broken)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void readsFindingsWithTheirConditions() throws Exception {
        DossierProfile profile = DossierProfile.read(drg());
        assertThat(profile.findings()).extracting(DossierProfile.Finding::id)
                .containsExactly("BESTAETIGT", "NICHT_BESTAETIGT", "NICHT_BEURTEILBAR");
        assertThat(profile.finding("BESTAETIGT")).get().satisfies(f -> assertThat(f.requiresEvidence()).isTrue());
        assertThat(profile.finding("NICHT_BEURTEILBAR")).get()
                .satisfies(f -> assertThat(f.onlyWhenDocumentsMissing()).isTrue());
        assertThat(profile.finding("BESTAETIGT")).get().satisfies(f -> assertThat(f.agreesWithHospital()).isTrue());
        assertThat(profile.finding("NICHT_BESTAETIGT")).get().satisfies(f -> assertThat(f.agreesWithHospital()).isFalse());
        assertThat(profile.topic("KODIERPRUEFUNG")).get().satisfies(t -> assertThat(t.coding()).isTrue());
        assertThat(profile.topic("PRIMAERE_FEHLBELEGUNG")).get().satisfies(t -> assertThat(t.coding()).isFalse());
    }

    @Test
    void rejectsFindingThatNeedsEvidenceAndMissingDocumentsAtOnce() throws Exception {
        String broken = drg().replace("\"requiresEvidence\": false, \"onlyWhenDocumentsMissing\": true",
                "\"requiresEvidence\": true, \"onlyWhenDocumentsMissing\": true");
        assertThat(broken).isNotEqualTo(drg());
        assertThatThrownBy(() -> DossierProfile.read(broken)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void readsOrderTypesAndRejectsUnknownSource() throws Exception {
        DossierProfile profile = DossierProfile.read(drg());
        assertThat(profile.orderType("ERSTAUFTRAG").orElseThrow().followUp()).isFalse();
        assertThat(profile.orderType("FOLGEAUFTRAG").orElseThrow().followUp()).isTrue();
        String broken = drg().replace("\"label\": \"Folgeauftrag\", \"sourceId\": \"NC-DRG-AKTE-ENTWURF-1\"",
                "\"label\": \"Folgeauftrag\", \"sourceId\": \"UNBEKANNT\"");
        assertThat(broken).isNotEqualTo(drg());
        assertThatThrownBy(() -> DossierProfile.read(broken)).isInstanceOf(InvalidDocumentException.class);
    }
}
