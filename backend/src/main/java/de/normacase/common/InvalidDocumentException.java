package de.normacase.common;

/** an exchange document is syntactically or structurally invalid, message without content values */
public class InvalidDocumentException extends RuntimeException {

    private final String path;

    public InvalidDocumentException(String path, String message) {
        super(message + " (" + path + ")");
        this.path = path;
    }

    public String path() {
        return path;
    }
}
