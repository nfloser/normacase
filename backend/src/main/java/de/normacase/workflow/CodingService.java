package de.normacase.workflow;

import de.normacase.documents.CodingChange;
import de.normacase.documents.CodingChanges;
import de.normacase.documents.DocumentStore;
import de.normacase.documents.DocumentStore.HospitalCoding;
import de.normacase.grouping.Grouper;
import de.normacase.grouping.Grouper.Grouping;
import de.normacase.identity.Actor;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kodiervergleich: Kodierung des Krankenhauses, Änderungen des Gutachters und die daraus folgende Kodierung des
 * Medizinischen Dienstes, beide gruppiert. Die Gruppierung wird bei jedem Abruf neu berechnet und nicht gespeichert.
 */
@Service
public class CodingService {

    private final WorkflowService workflow;
    private final DocumentStore documents;
    private final Grouper grouper;
    private final Clock clock;

    CodingService(WorkflowService workflow, DocumentStore documents, Grouper grouper, Clock clock) {
        this.workflow = workflow;
        this.documents = documents;
        this.grouper = grouper;
        this.clock = clock;
    }

    /** {@code impact} nur, wenn beide Seiten gruppiert sind. */
    public record Comparison(HospitalCoding hospital, Grouping hospitalGrouping, List<CodingChange> changes,
            HospitalCoding assessor, Grouping assessorGrouping, Grouper.Info grouper, boolean editable) {

        public boolean hasImpact() {
            return hospitalGrouping.status() == Grouper.Status.GROUPED && assessorGrouping.status() == Grouper.Status.GROUPED;
        }
    }

    /** Leer, wenn der Auftrag keine Kodierung des Krankenhauses enthält. */
    public Optional<Comparison> comparison(UUID processId) {
        WorkflowService.Row row = workflow.find(processId)
                .orElseThrow(() -> new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Vorgang nicht gefunden"));
        return documents.order(processId).map(DocumentStore.DossierOrder::hospitalCoding).map(hospital -> {
            List<CodingChange> changes = documents.codingChanges(processId);
            HospitalCoding assessor = CodingChanges.apply(hospital, changes);
            return new Comparison(hospital, group(hospital), changes, assessor, group(assessor), grouper.info(),
                    WorkflowService.statementEditable(row));
        });
    }

    /** Ersetzt die Änderungen; ungültige Änderungen (falscher Kode, doppelt, falsche Art) werden abgelehnt. */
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
