package de.normacase.assessment;

/** process ID in the leading host system, a pseudonym whose key stays there */
public record ExternalReference(String system, String caseId) {
}
