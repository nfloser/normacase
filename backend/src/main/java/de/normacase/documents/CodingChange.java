package de.normacase.documents;

/**
 * a change by the assessor to the hospital coding
 * replace, add and remove are separate on purpose, a code is never silently replaced when add was meant or the other
 * way round
 *
 * @param fromCode hospital code for replace and remove, otherwise {@code null}
 * @param toCode   new code for replace and add, otherwise {@code null}
 */
public record CodingChange(Kind kind, Target target, String fromCode, String toCode) {

    public enum Kind { REPLACE, ADD, REMOVE }

    public enum Target { MAIN_DIAGNOSIS, SECONDARY_DIAGNOSIS, PROCEDURE }
}
