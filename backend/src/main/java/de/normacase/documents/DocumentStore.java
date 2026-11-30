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

    /** Auftrag zur Akte (Aktenprofil, Fragen, Bezugszeitraum, angeforderte Unterlagen); einmal je Vorgang. */
    void storeOrder(UUID processId, DossierOrder order);

    Optional<DossierOrder> order(UUID processId);

    /**
     * Eingelieferter Inhalt; {@code pages} sind optionale PNG-Seitenvorschauen für PDFs. Für TIFF-Scans erzeugt
     * NormaCase die Vorschauen selbst. {@code category}, {@code issuedOn} und {@code references} ordnen die Fallakte
     * und belegen, auf welcher Seite eine Angabe steht.
     */
    record IncomingDocument(String id, String title, String mediaType, byte[] content, List<byte[]> pages,
            String category, LocalDate issuedOn, List<Reference> references, String documentClass) {
        public IncomingDocument {
            pages = List.copyOf(pages);
            category = category == null ? "OTHER" : category;
            references = List.copyOf(references);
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

    record DocumentContent(DocumentInfo info, byte[] content) {
    }

    /**
     * Auftrag zur Akte. {@code profileId} verweist auf ein Aktenprofil im Knowledge-Verzeichnis; Fragen tragen den
     * Prüfgegenstand ({@code topic}) aus diesem Profil.
     */
    record DossierOrder(String profileId, LocalDate periodFrom, LocalDate periodTo, List<Question> questions,
            List<RequestedDocument> requestedDocuments) {
        public DossierOrder {
            questions = List.copyOf(questions);
            requestedDocuments = List.copyOf(requestedDocuments);
        }
    }

    record Question(String id, String topic, String text) {
    }

    record RequestedDocument(String documentClass, LocalDate requestedOn, LocalDate dueOn) {
    }
}
