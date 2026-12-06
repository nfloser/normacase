package de.normacase.documents;

import static org.assertj.core.api.Assertions.assertThat;

import de.normacase.documents.DocumentStore.DocumentInfo;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.Question;
import de.normacase.documents.DocumentStore.RequestedDocument;
import de.normacase.documents.DossierTriage.Entry;
import de.normacase.documents.DossierTriage.Level;
import de.normacase.documents.DossierTriage.ReasonKind;
import de.normacase.documents.DossierTriage.RequestState;
import de.normacase.knowledge.DossierProfile;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class DossierTriageTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    static final DossierProfile PROFILE = new DossierProfile("test.drg", "test-1", "Test", "SYNTHETIC",
            "NEEDS_DOMAIN_REVIEW", List.of(new DossierProfile.Source("S", "A", "T", null, null, null)),
            List.of(new DossierProfile.DocumentClass("AD010103", "Entlassungsbericht intern", "S"),
                    new DossierProfile.DocumentClass("AU190102", "Notaufnahmebericht", "S"),
                    new DossierProfile.DocumentClass("VL160106", "Pflegekurve", "S")),
            List.of(new DossierProfile.Topic("PRIMAERE_FEHLBELEGUNG", "Primäre Fehlbelegung", "S", List.of("AU190102", "AD010103"))));

    static final DossierOrder ORDER = new DossierOrder("test.drg", LocalDate.parse("2026-04-04"), LocalDate.parse("2026-04-06"),
            List.of(new Question("01", "PRIMAERE_FEHLBELEGUNG", "Bestand die Notwendigkeit der Aufnahme?")),
            List.of(new RequestedDocument("AD010103", LocalDate.parse("2026-10-15"), LocalDate.parse("2026-10-19")),
                    new RequestedDocument("AU190102", LocalDate.parse("2026-10-15"), LocalDate.parse("2026-10-19")),
                    new RequestedDocument("VL160106", LocalDate.parse("2026-10-15"), LocalDate.parse("2026-10-19"))));

    static DocumentInfo doc(String id, String documentClass, String issued, String sha, String received) {
        return new DocumentInfo(id, id, "application/pdf", sha, 100, 1, "MEDICAL",
                issued == null ? null : LocalDate.parse(issued), List.of(), documentClass,
                received == null ? null : Instant.parse(received));
    }

    static final List<DocumentInfo> AKTE = List.of(
            doc("entlassung", "AD010103", "2026-04-06", "sha256:a", "2026-10-20T21:30:00Z"),
            doc("entlassung-kopie", "AD010103", "2026-04-06", "sha256:a", "2026-10-20T22:00:00Z"),
            doc("kurve", "VL160106", "2026-04-05", "sha256:b", "2026-10-18T10:00:00Z"),
            doc("vorbefund", "AD010103", "2025-01-01", "sha256:c", "2026-10-17T10:00:00Z"),
            doc("ohne-angaben", null, null, "sha256:d", "2026-10-18T10:00:00Z"));

    private static Map<String, Entry> byId(DossierTriage.Result result) {
        return result.entries().stream().collect(Collectors.toMap(Entry::documentId, Function.identity()));
    }

    @Test
    void ordersByQuestionPeriodAndDuplicate() {
        var result = DossierTriage.triage(AKTE, ORDER, PROFILE, BERLIN);
        var entries = byId(result);

        assertThat(entries.get("entlassung").level()).isEqualTo(Level.QUESTION);
        assertThat(entries.get("entlassung").reasons()).extracting(DossierTriage.Reason::kind)
                .containsExactly(ReasonKind.QUESTION, ReasonKind.DOCUMENT_CLASS, ReasonKind.IN_PERIOD);
        assertThat(entries.get("kurve").level()).isEqualTo(Level.CASE);
        assertThat(entries.get("vorbefund").level()).isEqualTo(Level.OUTSIDE_PERIOD);
        assertThat(entries.get("vorbefund").reasons()).extracting(DossierTriage.Reason::kind).contains(ReasonKind.BEFORE_PERIOD);
        assertThat(entries.get("ohne-angaben").level()).isEqualTo(Level.UNASSIGNED);
        assertThat(entries.get("entlassung-kopie").level()).isEqualTo(Level.DUPLICATE);
        assertThat(entries.get("entlassung-kopie").duplicateOf()).isEqualTo("entlassung");
        assertThat(result.entries()).extracting(Entry::level).isSorted();
        assertThat(result.counts()).containsEntry(Level.QUESTION, 1).containsEntry(Level.DUPLICATE, 1);
    }

    @Test
    void requestedDocumentsAreReceivedLateOrMissingAndOutsidePeriodDoesNotCount() {
        var result = DossierTriage.triage(AKTE, ORDER, PROFILE, BERLIN);
        var requests = result.requests().stream()
                .collect(Collectors.toMap(DossierTriage.RequestStatus::documentClass, Function.identity()));

        // 21:30 UTC on 20.10 is still 20.10 in berlin and so after the deadline, the earlier finding from 2025 does not
        // count
        assertThat(requests.get("AD010103").state()).isEqualTo(RequestState.LATE);
        assertThat(requests.get("AD010103").documentId()).isEqualTo("entlassung");
        assertThat(requests.get("AD010103").receivedOn()).isEqualTo(LocalDate.parse("2026-10-20"));
        assertThat(requests.get("VL160106").state()).isEqualTo(RequestState.RECEIVED);
        assertThat(requests.get("AU190102").state()).isEqualTo(RequestState.MISSING);
        assertThat(result.questions()).singleElement()
                .satisfies(q -> assertThat(q.missingClasses()).containsExactly("AU190102"));
    }

    @Test
    void sameInputGivesSameOrderRegardlessOfInputOrder() {
        List<DocumentInfo> shuffled = new ArrayList<>(AKTE);
        Collections.reverse(shuffled);
        assertThat(DossierTriage.triage(shuffled, ORDER, PROFILE, BERLIN))
                .isEqualTo(DossierTriage.triage(AKTE, ORDER, PROFILE, BERLIN));
    }

    @Test
    void withoutOrderNothingIsQuestionRelatedButDuplicatesAreFound() {
        var result = DossierTriage.triage(AKTE, null, null, BERLIN);
        assertThat(result.entries()).extracting(Entry::level).doesNotContain(Level.QUESTION, Level.OUTSIDE_PERIOD);
        assertThat(byId(result).get("entlassung-kopie").level()).isEqualTo(Level.DUPLICATE);
        assertThat(result.requests()).isEmpty();
        assertThat(result.questions()).isEmpty();
    }

    @Test
    void unknownTopicInProfileMakesNoDocumentQuestionRelated() {
        var order = new DossierOrder("test.drg", null, null, List.of(new Question("01", "KODIERPRUEFUNG", "Kodierung?")), List.of());
        var result = DossierTriage.triage(AKTE, order, PROFILE, BERLIN);
        assertThat(result.entries()).extracting(Entry::level).doesNotContain(Level.QUESTION);
        assertThat(result.questions()).singleElement().satisfies(q -> assertThat(q.documentClasses()).isEmpty());
    }

    @Test
    void documentsFromThePreviousOrderAreNamedButNotReordered() {
        var followUp = new DossierOrder("test.drg", ORDER.periodFrom(), ORDER.periodTo(), ORDER.questions(),
                ORDER.requestedDocuments(), null, "FOLGEAUFTRAG",
                new DocumentStore.PreviousOrder("DRG-2026-300214-1", LocalDate.parse("2026-10-30"), List.of("entlassung", "kurve")));
        var plain = byId(DossierTriage.triage(AKTE, ORDER, PROFILE, BERLIN));
        var result = byId(DossierTriage.triage(AKTE, followUp, PROFILE, BERLIN));

        assertThat(result.get("entlassung").level()).isEqualTo(plain.get("entlassung").level());
        assertThat(result.get("entlassung").reasons()).last()
                .isEqualTo(new DossierTriage.Reason(ReasonKind.PREVIOUS_ORDER, "DRG-2026-300214-1"));
        assertThat(result.get("kurve").reasons()).extracting(DossierTriage.Reason::kind).contains(ReasonKind.PREVIOUS_ORDER);
        assertThat(result.get("vorbefund").reasons()).extracting(DossierTriage.Reason::kind).doesNotContain(ReasonKind.PREVIOUS_ORDER);
    }
}
