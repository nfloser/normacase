package de.normacase.documents;

import static org.assertj.core.api.Assertions.assertThat;

import de.normacase.documents.DocumentStore.Answer;
import de.normacase.documents.DocumentStore.DocumentInfo;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.Evidence;
import de.normacase.documents.DocumentStore.Question;
import de.normacase.documents.StatementCheck.Code;
import de.normacase.documents.StatementCheck.Issue;
import de.normacase.documents.StatementCheck.Result;
import de.normacase.knowledge.DossierProfile;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatementCheckTest {

    static final DossierProfile.Source SOURCE = new DossierProfile.Source("S", "A", "T", null, null, null);

    static final DossierProfile PROFILE = new DossierProfile("test.drg", "test-1", "Test", "SYNTHETIC",
            "NEEDS_DOMAIN_REVIEW", List.of(SOURCE),
            List.of(new DossierProfile.DocumentClass("AD010103", "Entlassungsbericht intern", "S"),
                    new DossierProfile.DocumentClass("AU190102", "Notaufnahmebericht", "S")),
            List.of(new DossierProfile.Topic("PRIMAERE_FEHLBELEGUNG", "Primäre Fehlbelegung", "S", List.of("AD010103")),
                    new DossierProfile.Topic("KODIERPRUEFUNG", "Kodierprüfung", "S", List.of("AU190102"))),
            List.of(new DossierProfile.Finding("BESTAETIGT", "Bestätigt", "S", true, false),
                    new DossierProfile.Finding("NICHT_BEURTEILBAR", "Nicht beurteilbar", "S", false, true)));

    /** Frage 01 hat ihren Entlassungsbericht, für Frage 02 fehlt der Notaufnahmebericht. */
    static final DossierOrder ORDER = new DossierOrder("test.drg", LocalDate.parse("2026-04-04"),
            LocalDate.parse("2026-04-06"),
            List.of(new Question("01", "PRIMAERE_FEHLBELEGUNG", "Aufnahme notwendig?"),
                    new Question("02", "KODIERPRUEFUNG", "Hauptdiagnose korrekt?")),
            List.of(new DocumentStore.RequestedDocument("AU190102", null, null)));

    static DocumentInfo doc(String id, String documentClass, String issued, String sha) {
        return new DocumentInfo(id, id, "application/pdf", sha, 100, 3, "MEDICAL", LocalDate.parse(issued), List.of(),
                documentClass, Instant.parse("2026-10-20T10:00:00Z"));
    }

    static final List<DocumentInfo> AKTE = List.of(
            doc("entlassung", "AD010103", "2026-04-06", "sha256:a"),
            doc("kopie", "AD010103", "2026-04-06", "sha256:a"),
            doc("vorbefund", "AD010103", "2025-01-01", "sha256:c"));

    static Result check(List<Answer> answers) {
        var triage = DossierTriage.triage(AKTE, ORDER, PROFILE, ZoneId.of("Europe/Berlin"));
        return StatementCheck.check(ORDER, PROFILE, triage, answers);
    }

    static Answer answer(String q, String finding, String text, Evidence... evidence) {
        return new Answer(q, finding, text, List.of(evidence), "gutachterin.a", Instant.parse("2026-11-29T10:00:00Z"));
    }

    static List<Code> codes(Result r, String questionId) {
        return r.issues().stream().filter(i -> java.util.Objects.equals(i.questionId(), questionId)).map(Issue::code).toList();
    }

    @Test
    void nothingAnsweredListsEveryMissingFieldInQuestionOrder() {
        Result r = check(List.of());
        assertThat(r.complete()).isFalse();
        assertThat(codes(r, "01")).containsExactly(Code.FINDING_MISSING, Code.STATEMENT_MISSING);
        assertThat(codes(r, "02")).containsExactly(Code.FINDING_MISSING, Code.STATEMENT_MISSING);
        assertThat(r.issues().getFirst().questionId()).isEqualTo("01");
        assertThat(r.issues().getLast().code()).isEqualTo(Code.REQUESTED_DOCUMENTS_MISSING);
        assertThat(r.issues().getLast().values()).containsExactly("AU190102");
        assertThat(r.blocking()).isEqualTo(4);
    }

    @Test
    void confirmedFindingNeedsEvidence() {
        Result r = check(List.of(answer("01", "BESTAETIGT", "Aufnahme war notwendig.")));
        assertThat(codes(r, "01")).containsExactly(Code.EVIDENCE_MISSING);
    }

    @Test
    void notAssessableOnlyWhenDocumentsForTheQuestionAreMissing() {
        Result r = check(List.of(
                answer("01", "NICHT_BEURTEILBAR", "Unterlagen fehlen."),
                answer("02", "NICHT_BEURTEILBAR", "Notaufnahmebericht fehlt.")));
        assertThat(codes(r, "01")).containsExactly(Code.FINDING_NEEDS_MISSING_DOCUMENTS);
        assertThat(codes(r, "02")).isEmpty();
        assertThat(r.complete()).isFalse();
    }

    @Test
    void choosingAResultDespiteMissingDocumentsIsOnlyAHint() {
        Result r = check(List.of(
                answer("01", "BESTAETIGT", "Laut Entlassungsbericht notwendig.", new Evidence("entlassung", 2)),
                answer("02", "BESTAETIGT", "Kodierung passt.", new Evidence("entlassung", 1))));
        assertThat(codes(r, "02")).containsExactly(Code.DOCUMENTS_MISSING_FOR_QUESTION);
        assertThat(r.issues().stream().filter(i -> i.code() == Code.DOCUMENTS_MISSING_FOR_QUESTION).findFirst()
                .orElseThrow().values()).containsExactly("AU190102");
        assertThat(r.complete()).isTrue();
        assertThat(r.blocking()).isZero();
    }

    @Test
    void evidenceOutsidePeriodOrDuplicateIsAHint() {
        Result r = check(List.of(
                answer("01", "BESTAETIGT", "Belegt.", new Evidence("vorbefund", 1), new Evidence("kopie", 1)),
                answer("02", "NICHT_BEURTEILBAR", "Fehlt.")));
        assertThat(codes(r, "01")).containsExactly(Code.EVIDENCE_OUTSIDE_PERIOD, Code.EVIDENCE_DUPLICATE);
        assertThat(r.complete()).isTrue();
    }

    @Test
    void unknownFindingAndBlankStatementBlock() {
        Result r = check(List.of(answer("01", "ERFUNDEN", "   "), answer("02", "NICHT_BEURTEILBAR", "Fehlt.")));
        assertThat(codes(r, "01")).containsExactly(Code.FINDING_UNKNOWN, Code.STATEMENT_MISSING);
        assertThat(r.complete()).isFalse();
    }

    @Test
    void profileWithoutFindingsCannotBeCompleted() {
        DossierProfile bare = new DossierProfile("test.drg", "test-1", "Test", "SYNTHETIC", "NEEDS_DOMAIN_REVIEW",
                List.of(SOURCE), PROFILE.documentClasses(), PROFILE.topics());
        var triage = DossierTriage.triage(AKTE, ORDER, bare, ZoneId.of("Europe/Berlin"));
        Result r = StatementCheck.check(ORDER, bare, triage, List.of());
        assertThat(r.complete()).isFalse();
        assertThat(r.issues()).extracting(Issue::code).containsExactly(Code.PROFILE_WITHOUT_FINDINGS);
    }

    @Test
    void sameInputGivesSameIssues() {
        List<Answer> answers = List.of(answer("01", "BESTAETIGT", "x", new Evidence("kopie", 1)));
        assertThat(check(answers)).isEqualTo(check(answers));
    }
}
