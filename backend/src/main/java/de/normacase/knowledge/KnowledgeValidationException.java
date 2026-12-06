package de.normacase.knowledge;

import java.util.List;

/** knowledge pack is incomplete, contradictory or cannot be evaluated */
public class KnowledgeValidationException extends RuntimeException {

    private final List<Error> errors;

    public KnowledgeValidationException(List<Error> errors) {
        super(errors.size() == 1 ? errors.getFirst().toString() : errors.size() + " Validierungsfehler: " + errors);
        this.errors = List.copyOf(errors);
    }

    public List<Error> errors() {
        return errors;
    }

    /** stable code, technical message and JSON path */
    public record Error(String code, String message, String path) {
        @Override
        public String toString() {
            return code + " at " + path;
        }
    }
}
