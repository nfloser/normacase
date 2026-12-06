package de.normacase.documents;

/** document has a type that is not allowed, does not match its content or is too large */
public class InvalidDocumentContentException extends RuntimeException {

    private final String documentId;

    public InvalidDocumentContentException(String documentId, String message) {
        super(message);
        this.documentId = documentId;
    }

    public String documentId() {
        return documentId;
    }
}
