package de.normacase.workflow;

/** fixed reasons instead of free text so remarks hold no health data */
public enum RejectionReason {
    CRITERIA_UNCLEAR,
    EVIDENCE_INSUFFICIENT,
    WRONG_KNOWLEDGE_RELEASE,
    OTHER
}
