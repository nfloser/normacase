package de.normacase.assessment;

import de.normacase.identity.Actor;
import de.normacase.knowledge.AssessmentOutcome;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * application event after every assessment
 * holds evidence data only, hashes, versions, rule IDs and partial results
 * no values, no free text, no personal data of the case
 */
public record AssessmentCompleted(UUID evidenceId, Instant recordedAt, ExternalReference externalReference,
        String inputSha256, String platformVersion, String knowledgeRelease, String knowledgeSha256,
        LocalDate assessmentDate, String ruleId, Integer ruleVersion, AssessmentOutcome outcome,
        List<Criterion> criteria, Actor actor) {

    public AssessmentCompleted {
        criteria = List.copyOf(criteria);
    }

    /** one node of the decision path without the actual input value */
    public record Criterion(String path, String kind, String field, String evidenceRequirementId, String result,
            String evidenceStatus) {
    }
}
