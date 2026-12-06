package de.normacase.documents;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * documents of a process for the time it is being worked on
 * normacase does not interpret documents, they serve the assessor as evidence and are deleted with the process
 */
public interface DocumentStore {

    void store(UUID processId, List<IncomingDocument> documents);

    List<DocumentInfo> list(UUID processId);

    Optional<DocumentContent> content(UUID processId, String documentId);

    Optional<byte[]> page(UUID processId, String documentId, int page);

    void deleteAll(UUID processId);

    /** number of documents of a process, for the limit on follow up deliveries */
    int count(UUID processId);

    /**
     * full text search over page text with german stems
     * hits come with a snippet, matches are wrapped in {@link #MARK_START} and {@link #MARK_END}, at most {@code limit}
     * hits
     */
    Search search(UUID processId, String query, int limit);

    String MARK_START = "\u27E6";
    String MARK_END = "\u27E7";

    /** full text search result, how many documents have text and the hits by relevance */
    record Search(int searchableDocuments, int matchedDocuments, List<Hit> hits) {
    }

    record Hit(String documentId, int page, String snippet) {
    }

    /** order for the dossier with profile, questions, period and requested documents, once per process */
    void storeOrder(UUID processId, DossierOrder order);

    Optional<DossierOrder> order(UUID processId);

    /**
     * stores the assessor answer to a question of the order and replaces the previous one
     * the statement is case content and is deleted with the order, question, length and evidence are checked against
     * the dossier
     */
    void saveAnswer(UUID processId, Answer answer);

    /** answers in question order, unanswered questions are missing */
    List<Answer> answers(UUID processId);

    /** maximum statement length per question in characters */
    int MAX_STATEMENT = 20_000;

    /** maximum evidence items per question */
    int MAX_EVIDENCE = 50;

    /**
     * delivered content, {@code pages} are optional PNG previews for PDFs, normacase renders TIFF scans itself
     * {@code category}, {@code issuedOn} and {@code references} order the case file and show on which page a value is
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

    /** value as ruleset field ID and the page that shows it */
    record Reference(String field, int page) {
    }

    record DocumentInfo(String id, String title, String mediaType, String sha256, int sizeBytes, int pageCount,
            String category, LocalDate issuedOn, List<Reference> references, String documentClass, Instant receivedAt) {
        public DocumentInfo {
            references = List.copyOf(references);
        }
    }

    /**
     * word trigrams per document, see {@link TextFingerprint}, documents with too little text are missing
     * for the dossier view only so saving and fetching the statement do not load them
     */
    java.util.Map<String, int[]> textShingles(UUID processId);

    record DocumentContent(DocumentInfo info, byte[] content) {
    }

    /**
     * order for the dossier, {@code profileId} points to a dossier profile in the knowledge directory
     * questions carry their {@code topic} from that profile, {@code orderType} is an order type from the profile or
     * {@code null}
     * {@code previousOrder} only for a follow up order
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
     * coding as billed by the hospital
     * {@code billedDrg} is the billed DRG as the host system sends it, normacase only checks its format
     */
    record HospitalCoding(String billedDrg, String mainDiagnosis, List<String> secondaryDiagnoses, List<String> procedures) {
        public HospitalCoding {
            secondaryDiagnoses = List.copyOf(secondaryDiagnoses);
            procedures = List.copyOf(procedures);
        }
    }

    /** assessor changes to the coding, replaces the previous list, only when the order has a coding */
    void saveCodingChanges(UUID processId, List<CodingChange> changes, String updatedBy, Instant updatedAt);

    List<CodingChange> codingChanges(UUID processId);

    /**
     * question of the order, {@code codingScope} lists the coding parts the question asks about
     * empty means unrestricted, a coding question then covers the whole coding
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
     * previous order of a follow up order with its host system ID, completion date and the documents of this delivery
     * that were already part of it
     * normacase keeps nothing of the previous order, the host system sends its documents again with the follow up
     */
    record PreviousOrder(String reference, LocalDate completedOn, List<String> documentIds) {
        public PreviousOrder {
            documentIds = documentIds == null ? List.of() : List.copyOf(documentIds);
        }
    }

    /** {@code finding} is a result ID from the dossier profile or {@code null} while nothing is chosen */
    record Answer(String questionId, String finding, String statement, List<Evidence> evidence, String updatedBy,
            Instant updatedAt) {
        public Answer {
            statement = statement == null ? "" : statement;
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }

    /** evidence item, one page of a document in the dossier */
    record Evidence(String documentId, int page) {
    }
}
