package de.normacase.workflow;

import de.normacase.documents.CodingChange;
import de.normacase.documents.CodingChanges;
import de.normacase.documents.CodingScope;
import de.normacase.documents.DocumentStore;
import de.normacase.documents.DocumentStore.HospitalCoding;
import de.normacase.grouping.Grouper;
import de.normacase.grouping.Grouper.Grouping;
import de.normacase.identity.Actor;
import de.normacase.knowledge.DossierProfiles;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * coding comparison with hospital coding, assessor changes and the resulting MD coding, both grouped
 * grouping is computed on every call and not stored
 */
@Service
public class CodingService {

    private final WorkflowService workflow;
    private final DocumentStore documents;
    private final Grouper grouper;
    private final DossierProfiles profiles;
    private final Clock clock;

    CodingService(WorkflowService workflow, DocumentStore documents, Grouper grouper, DossierProfiles profiles, Clock clock) {
        this.workflow = workflow;
        this.documents = documents;
        this.grouper = grouper;
        this.profiles = profiles;
        this.clock = clock;
    }

    /**
     * {@code impact} only when both sides are grouped
     * {@code scope} lists per coding part the questions that ask about it, {@code outsideScope} changed parts without a
     * question
     */
    public record Comparison(HospitalCoding hospital, Grouping hospitalGrouping, List<CodingChange> changes,
            HospitalCoding assessor, Grouping assessorGrouping, Grouper.Info grouper, boolean editable,
            Map<CodingChange.Target, List<String>> scope, List<CodingChange.Target> outsideScope) {

        public boolean hasImpact() {
            return hospitalGrouping.status() == Grouper.Status.GROUPED && assessorGrouping.status() == Grouper.Status.GROUPED;
        }
    }

    /** empty when the order has no hospital coding */
    public Optional<Comparison> comparison(UUID processId) {
        WorkflowService.Row row = workflow.find(processId)
                .orElseThrow(() -> new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Vorgang nicht gefunden"));
        return documents.order(processId).filter(o -> o.hospitalCoding() != null).map(order -> {
            HospitalCoding hospital = order.hospitalCoding();
            List<CodingChange> changes = documents.codingChanges(processId);
            HospitalCoding assessor = CodingChanges.apply(hospital, changes);
            var profile = profiles.profile(order.profileId()).orElse(null);
            return new Comparison(hospital, group(hospital), changes, assessor, group(assessor), grouper.info(),
                    WorkflowService.statementEditable(row), CodingScope.coverage(order, profile),
                    CodingScope.outside(order, profile, changes));
        });
    }

    /** replaces the changes, invalid ones like a wrong code, a duplicate or a wrong kind are rejected */
    @Transactional
    public Comparison saveChanges(UUID processId, List<CodingChange> changes, Actor actor) {
        WorkflowService.Row row = workflow.lock(processId);
        if (!WorkflowService.statementEditable(row)) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Stellungnahme ist nicht in Bearbeitung");
        }
        documents.saveCodingChanges(processId, changes, actor.id(), clock.instant());
        return comparison(processId).orElseThrow();
    }

    private Grouping group(HospitalCoding coding) {
        return grouper.group(new Grouper.Coding(coding.mainDiagnosis(), coding.secondaryDiagnoses(), coding.procedures()));
    }
}
