package de.normacase.workflow.web;

import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import de.normacase.documents.CodingChange;
import de.normacase.documents.CodingChanges;
import de.normacase.documents.DocumentStore.HospitalCoding;
import de.normacase.grouping.Grouper;
import de.normacase.identity.Actor;
import de.normacase.identity.Roles;
import de.normacase.workflow.CodingService;
import de.normacase.workflow.CodingService.Comparison;
import de.normacase.workflow.WorkflowException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

/**
 * Kodiervergleich Krankenhaus gegen Medizinischen Dienst. Beträge und Relativgewichte gehen als Text mit Punkt
 * hinaus, damit nichts gerundet wird; die Oberfläche formatiert sie.
 */
@RestController
class CodingController {

    private final CodingService coding;

    CodingController(CodingService coding) {
        this.coding = coding;
    }

    @GetMapping(path = "/api/v1/processes/{id}/coding", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> get(@PathVariable UUID id, Authentication auth) {
        requireReader(auth);
        return json(write(coding.comparison(id).orElseThrow(CodingController::notFound)));
    }

    @PutMapping(path = "/api/v1/processes/{id}/coding/changes", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> changes(@PathVariable UUID id, @RequestBody String body, Authentication auth) {
        requireReader(auth);
        if (!has(auth, Roles.ASSESSOR)) {
            throw new AccessDeniedException("Rolle fehlt");
        }
        Obj request = StrictJson.parseObject(body).allow(Set.of("changes"));
        List<CodingChange> changes = request.list("changes", (n, p) -> {
            Obj o = Obj.of(n, p).allow(Set.of("kind", "target", "fromCode", "toCode"));
            CodingChange.Kind kind = o.optEnum("kind", CodingChange.Kind.class);
            CodingChange.Target target = o.optEnum("target", CodingChange.Target.class);
            if (kind == null || target == null) {
                throw new de.normacase.common.InvalidDocumentException(p, "Art und Ziel der Änderung fehlen");
            }
            return new CodingChange(kind, target, o.optString("fromCode"), o.optString("toCode"));
        });
        if (changes.size() > CodingChanges.MAX_CHANGES) {
            throw new de.normacase.common.InvalidDocumentException("$.changes", "Zu viele Änderungen");
        }
        return json(write(coding.saveChanges(id, changes, Actor.from(auth))));
    }

    static ObjectNode write(Comparison c) {
        ObjectNode o = StrictJson.object();
        o.put("editable", c.editable());
        Grouper.Info info = c.grouper();
        o.putObject("grouper").put("available", info.available()).put("id", info.grouperId())
                .put("releaseId", info.releaseId()).put("label", info.label())
                .put("validationLevel", info.validationLevel()).put("currency", info.currency());
        ObjectNode hospital = coding(o.putObject("hospital"), c.hospital());
        hospital.put("billedDrg", c.hospital().billedDrg());
        grouping(hospital.putObject("grouping"), c.hospitalGrouping());
        ObjectNode assessor = coding(o.putObject("assessor"), c.assessor());
        grouping(assessor.putObject("grouping"), c.assessorGrouping());
        ObjectNode scope = o.putObject("scope");
        c.scope().forEach((target, questions) -> questions.forEach(scope.putArray(target.name())::add));
        var outside = o.putArray("outsideScope");
        c.outsideScope().forEach(t -> outside.add(t.name()));
                var changes = o.putArray("changes");
        c.changes().forEach(ch -> changes.addObject().put("kind", ch.kind().name()).put("target", ch.target().name())
                .put("fromCode", ch.fromCode()).put("toCode", ch.toCode()));
        if (c.hasImpact()) {
            var h = c.hospitalGrouping();
            var a = c.assessorGrouping();
            o.putObject("impact").put("drgChanged", !h.drg().equals(a.drg()))
                    .put("relativeWeightDelta", a.relativeWeight().subtract(h.relativeWeight()).toPlainString())
                    .put("amountDelta", a.amount().subtract(h.amount()).toPlainString());
        } else {
            o.putNull("impact");
        }
        return o;
    }

    private static ObjectNode coding(ObjectNode o, HospitalCoding c) {
        o.put("mainDiagnosis", c.mainDiagnosis());
        c.secondaryDiagnoses().forEach(o.putArray("secondaryDiagnoses")::add);
        c.procedures().forEach(o.putArray("procedures")::add);
        return o;
    }

    private static void grouping(ObjectNode o, Grouper.Grouping g) {
        o.put("status", g.status().name()).put("drg", g.drg()).put("label", g.label())
                .put("relativeWeight", g.relativeWeight() == null ? null : g.relativeWeight().toPlainString())
                .put("amount", g.amount() == null ? null : g.amount().toPlainString());
    }

    private static void requireReader(Authentication auth) {
        if (!has(auth, Roles.ASSESSOR) && !has(auth, Roles.APPROVER)) {
            throw notFound();
        }
    }

    private static boolean has(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
    }

    private static WorkflowException notFound() {
        return new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Nicht gefunden");
    }

    private static ResponseEntity<String> json(tools.jackson.databind.JsonNode node) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore())
                .body(StrictJson.write(node));
    }
}
