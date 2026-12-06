package de.normacase.assessment;

import java.util.List;

/** input does not fit the ruleset, unknown fields, wrong types or unknown evidence */
public class InvalidCaseInputException extends RuntimeException {

    private final List<String> fields;

    public InvalidCaseInputException(String message, List<String> fields) {
        super(message + ": " + String.join(", ", fields));
        this.fields = List.copyOf(fields);
    }

    /** affected field IDs, technical names without values */
    public List<String> fields() {
        return fields;
    }
}
