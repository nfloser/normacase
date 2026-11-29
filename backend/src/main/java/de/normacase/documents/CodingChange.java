package de.normacase.documents;

/**
 * Eine Änderung des Gutachters an der Kodierung des Krankenhauses. Ersetzen, Hinzufügen und Streichen sind bewusst
 * getrennt: ein Kode wird nie stillschweigend ersetzt, wenn hinzugefügt gemeint war, oder umgekehrt.
 *
 * @param fromCode Kode des Krankenhauses (bei Ersetzen und Streichen), sonst {@code null}
 * @param toCode   neuer Kode (bei Ersetzen und Hinzufügen), sonst {@code null}
 */
public record CodingChange(Kind kind, Target target, String fromCode, String toCode) {

    public enum Kind { REPLACE, ADD, REMOVE }

    public enum Target { MAIN_DIAGNOSIS, SECONDARY_DIAGNOSIS, PROCEDURE }
}
