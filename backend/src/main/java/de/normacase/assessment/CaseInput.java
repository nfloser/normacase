package de.normacase.assessment;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

/** structured normalized input of an assessment, the reference date comes from the case, never from the clock */
public record CaseInput(LocalDate assessmentDate, Map<String, CaseValue> facts, Map<String, EvidenceStatus> evidence) {

    public CaseInput {
        facts = java.util.Collections.unmodifiableMap(new TreeMap<>(facts));
        evidence = java.util.Collections.unmodifiableMap(new TreeMap<>(evidence));
    }
}
