package de.normacase.documents;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Dokumente eines Vorgangs für die Dauer der Bearbeitung. NormaCase interpretiert Dokumente nicht;
 * sie dienen der Gutachterin als Beleg in der Fallakte und werden mit dem Vorgang gelöscht.
 */
public interface DocumentStore {

    void store(UUID processId, List<IncomingDocument> documents);

    List<DocumentInfo> list(UUID processId);

    Optional<DocumentContent> content(UUID processId, String documentId);

    Optional<byte[]> page(UUID processId, String documentId, int page);

    void deleteAll(UUID processId);

    /** Zahl der Dokumente eines Vorgangs (für die Obergrenze bei Nachlieferungen). */
    int count(UUID processId);

    /**
     * Volltextsuche über den Text der Seiten (deutsche Wortstämme). Fundstellen mit Ausschnitt; die Treffer im
     * Ausschnitt stehen zwischen {@link #MARK_START} und {@link #MARK_END}. Höchstens {@code limit} Fundstellen.
     */
    Search search(UUID processId, String query, int limit);

    String MARK_START = "\u27E6";
    String MARK_END = "\u27E7";

    /** Ergebnis der Volltextsuche: wie viele Dokumente Text haben, und die Fundstellen nach Relevanz. */
    record Search(int searchableDocuments, int matchedDocuments, List<Hit> hits) {
    }

    record Hit(String documentId, int page, String snippet) {
    }

    /** Auftrag zur Akte (Aktenprofil, Fragen, Bezugszeitraum, angeforderte Unterlagen); einmal je Vorgang. */
    void storeOrder(UUID processId, DossierOrder order);

    Optional<DossierOrder> order(UUID processId);

    /**
     * Antwort des Gutachters auf eine Frage des Auftrags speichern (ersetzt die bisherige). Die Stellungnahme ist
     * Fallinhalt und wird mit dem Auftrag gelöscht. Prüft Frage, Länge und Belege gegen die Akte.
     */
    void saveAnswer(UUID processId, Answer answer);

    /** Antworten in der Reihenfolge der Fragen; nicht beantwortete Fragen fehlen. */
    List<Answer> answers(UUID processId);

    /** Höchstlänge der Stellungnahme je Frage in Zeichen. */
    int MAX_STATEMENT = 20_000;

    /** Höchstzahl der Belege je Frage. */
    int MAX_EVIDENCE = 50;

    /**
     * Eingelieferter Inhalt; {@code pages} sind optionale PNG-Seitenvorschauen für PDFs. Für TIFF-Scans erzeugt
     * NormaCase die Vorschauen selbst. {@code category}, {@code issuedOn} und {@code references} ordnen die Fallakte
     * und belegen, auf welcher Seite eine Angabe steht.
     */
    record IncomingDocument(String id, String title, String mediaType, byte[] content, List<byte[]> pages,
            String category, LocalDate issuedOn, List<Reference> references, String documentClass, List<String> textPages) {
        public IncomingDocument {
            pages = List.copyOf(pages);
            category = category == null ? "OTHER" : category;
            references = List.copyOf(references);
            textPages = textPages == null ? List.of() : List.copyOf(textPages);
        }

        public IncomingDocument(String id, String title, String mediaType, byte[] content, List<byte[]> pages,
                String category, LocalDate issuedOn, List<Reference> references, String documentClass) {
            this(id, title, mediaType, content, pages, category, issuedOn, references, documentClass, List.of());
        }

        public IncomingDocument(String id, String title, String mediaType, byte[] content, List<byte[]> pages,
                String category, LocalDate issuedOn, List<Reference> references) {
            this(id, title, mediaType, content, pages, category, issuedOn, references, null);
        }

        public IncomingDocument(String id, String title, String mediaType, byte[] content, List<byte[]> pages) {
            this(id, title, mediaType, content, pages, "OTHER", null, List.of());
        }
    }

    /** Angabe (Feld-ID des Regelwerks) und Seite, auf der sie im Dokument steht. */
    record Reference(String field, int page) {
    }

    record DocumentInfo(String id, String title, String mediaType, String sha256, int sizeBytes, int pageCount,
            String category, LocalDate issuedOn, List<Reference> references, String documentClass, Instant receivedAt) {
        public DocumentInfo {
            references = List.copyOf(references);
        }
    }

    /**
     * Wort-Dreiergruppen je Dokument ({@link TextFingerprint}); Dokumente ohne genug Text fehlen. Nur für die
     * Aktensichtung, damit Speichern und Abholen der Stellungnahme sie nicht mitladen.
     */
    java.util.Map<String, int[]> textShingles(UUID processId);

    record DocumentContent(DocumentInfo info, byte[] content) {
    }

    /**
     * Auftrag zur Akte. {@code profileId} verweist auf ein Aktenprofil im Knowledge-Verzeichnis; Fragen tragen den
     * Prüfgegenstand ({@code topic}) aus diesem Profil. {@code orderType} ist eine Auftragsart aus dem Profil oder
     * {@code null}; {@code previousOrder} nur bei einem Folgeauftrag.
     */
    record DossierOrder(String profileId, LocalDate periodFrom, LocalDate periodTo, List<Question> questions,
            List<RequestedDocument> requestedDocuments, HospitalCoding hospitalCoding, String orderType,
            PreviousOrder previousOrder) {
        public DossierOrder {
            questions = List.copyOf(questions);
            requestedDocuments = List.copyOf(requestedDocuments);
        }

        public DossierOrder(String profileId, LocalDate periodFrom, LocalDate periodTo, List<Question> questions,
                List<RequestedDocument> requestedDocuments, HospitalCoding hospitalCoding) {
            this(profileId, periodFrom, periodTo, questions, requestedDocuments, hospitalCoding, null, null);
        }

        public DossierOrder(String profileId, LocalDate periodFrom, LocalDate periodTo, List<Question> questions,
                List<RequestedDocument> requestedDocuments) {
            this(profileId, periodFrom, periodTo, questions, requestedDocuments, null);
        }
    }

    /**
     * Kodierung, wie das Krankenhaus abgerechnet hat. {@code billedDrg} ist die abgerechnete DRG, so wie das Fachsystem
     * sie übermittelt; NormaCase prüft nur ihr Format.
     */
    record HospitalCoding(String billedDrg, String mainDiagnosis, List<String> secondaryDiagnoses, List<String> procedures) {
        public HospitalCoding {
            secondaryDiagnoses = List.copyOf(secondaryDiagnoses);
            procedures = List.copyOf(procedures);
        }
    }

    /** Änderungen des Gutachters an der Kodierung; ersetzt die bisherige Liste. Nur mit Kodierung im Auftrag. */
    void saveCodingChanges(UUID processId, List<CodingChange> changes, String updatedBy, Instant updatedAt);

    List<CodingChange> codingChanges(UUID processId);

    /**
     * Frage des Auftrags. {@code codingScope}: Bereiche der Kodierung, nach denen die Frage fragt (Prüfumfang). Leer
     * heißt: nicht eingeschränkt; bei einem Prüfgegenstand zur Kodierung gilt dann die ganze Kodierung als beauftragt.
     */
    record Question(String id, String topic, String text, List<CodingChange.Target> codingScope) {
        public Question {
            codingScope = codingScope == null ? List.of() : List.copyOf(codingScope);
        }

        public Question(String id, String topic, String text) {
            this(id, topic, text, List.of());
        }
    }

    record RequestedDocument(String documentClass, LocalDate requestedOn, LocalDate dueOn) {
    }

    /**
     * Vorauftrag eines Folgeauftrags: Kennung im Fachsystem, Tag des Abschlusses und die Dokumente dieser Einlieferung,
     * die schon im Vorauftrag vorlagen. NormaCase hält den Vorauftrag selbst nicht vor; das Fachsystem liefert seine
     * Unterlagen mit dem Folgeauftrag erneut.
     */
    record PreviousOrder(String reference, LocalDate completedOn, List<String> documentIds) {
        public PreviousOrder {
            documentIds = documentIds == null ? List.of() : List.copyOf(documentIds);
        }
    }

    /** {@code finding} ist eine Ergebnis-ID aus dem Aktenprofil oder {@code null}, solange nichts gewählt ist. */
    record Answer(String questionId, String finding, String statement, List<Evidence> evidence, String updatedBy,
            Instant updatedAt) {
        public Answer {
            statement = statement == null ? "" : statement;
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }

    /** Beleg: Blatt eines Dokuments der Akte. */
    record Evidence(String documentId, int page) {
    }
}
