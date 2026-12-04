package de.normacase.workflow.web;

import de.normacase.common.InvalidDocumentException;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import de.normacase.documents.DocumentStore;
import de.normacase.documents.DocumentStore.Answer;
import de.normacase.documents.DocumentStore.Evidence;
import de.normacase.documents.StatementCheck;
import de.normacase.identity.Actor;
import de.normacase.identity.Roles;
import de.normacase.workflow.WorkflowException;
import de.normacase.workflow.WorkflowService;
import de.normacase.workflow.WorkflowService.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Stellungnahme je Frage des Auftrags. Jede Antwort liefert den neuen Stand der Vollständigkeit mit, damit die
 * Oberfläche fehlende Angaben sofort zeigt statt erst beim Abschließen. Stellungnahmen sind Fallinhalt: sie stehen
 * nicht in Logs, Metriken oder Fehlermeldungen.
 */
@RestController
class StatementController {

    private final WorkflowService workflow;

    StatementController(WorkflowService workflow) {
        this.workflow = workflow;
    }

    @GetMapping(path = "/api/v1/processes/{id}/statement", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> statement(@PathVariable UUID id, Authentication auth) {
        requireReader(auth);
        Statement statement = workflow.statement(id).orElseThrow(StatementController::notFound);
        return json(write(statement));
    }

    @PutMapping(path = "/api/v1/processes/{id}/statement/questions/{questionId}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> answer(@PathVariable UUID id, @PathVariable String questionId, @RequestBody String body,
            Authentication auth) {
        requireRole(auth, Roles.ASSESSOR);
        Obj request = StrictJson.parseObject(body).allow(Set.of("finding", "statement", "evidence"));
        String statement = request.optString("statement");
        List<Evidence> evidence = request.list("evidence", (n, p) -> {
            Obj o = Obj.of(n, p).allow(Set.of("documentId", "page"));
            return new Evidence(o.string("documentId"), o.integer("page"));
        });
        if (evidence.size() > DocumentStore.MAX_EVIDENCE) {
            throw new InvalidDocumentException("$.evidence", "Zu viele Belege");
        }
        Statement result = workflow.saveAnswer(id, questionId, request.optString("finding"),
                statement == null ? "" : statement, evidence, Actor.from(auth));
        return json(write(result));
    }

    @PostMapping("/api/v1/processes/{id}/statement/completion")
    ResponseEntity<Void> complete(@PathVariable UUID id, Authentication auth) {
        requireRole(auth, Roles.ASSESSOR);
        workflow.completeStatement(id, Actor.from(auth));
        return ResponseEntity.noContent().build();
    }

    static ObjectNode write(Statement s) {
        ObjectNode o = StrictJson.object();
        o.put("editable", s.editable());
        o.put("complete", s.check().complete());
        o.put("blocking", s.check().blocking());
        o.put("profileReviewState", s.profile() == null ? null : s.profile().reviewState());
        ObjectNode classes = o.putObject("documentClasses");
        ObjectNode topics = o.putObject("topics");
        if (s.profile() != null) {
            s.profile().classLabels().forEach(classes::put);
            s.profile().topics().forEach(t -> topics.put(t.id(), t.label()));
        }
        ArrayNode findings = o.putArray("findings");
        if (s.profile() != null) {
            s.profile().findings().forEach(f -> findings.addObject().put("id", f.id()).put("label", f.label())
                    .put("requiresEvidence", f.requiresEvidence())
                    .put("onlyWhenDocumentsMissing", f.onlyWhenDocumentsMissing()));
        }
        Map<String, Answer> answers = new HashMap<>();
        s.answers().forEach(a -> answers.put(a.questionId(), a));
        ArrayNode questions = o.putArray("questions");
        for (int i = 0; i < s.order().questions().size(); i++) {
            var q = s.order().questions().get(i);
            ObjectNode qn = questions.addObject().put("id", q.id()).put("topic", q.topic()).put("text", q.text());
            ArrayNode codingScope = qn.putArray("codingScope");
            q.codingScope().forEach(t -> codingScope.add(t.name()));
            ArrayNode missing = qn.putArray("missingClasses");
            s.triage().questions().stream().filter(st -> st.questionId().equals(q.id())).findFirst()
                    .ifPresent(st -> st.missingClasses().forEach(missing::add));
            Answer a = answers.get(q.id());
            if (a == null) {
                qn.putNull("answer");
            } else {
                ObjectNode an = qn.putObject("answer").put("finding", a.finding()).put("statement", a.statement())
                        .put("updatedBy", a.updatedBy()).put("updatedAt", a.updatedAt().toString());
                ArrayNode ev = an.putArray("evidence");
                a.evidence().forEach(e -> ev.addObject().put("documentId", e.documentId()).put("page", e.page()));
            }
        }
        o.set("issues", issues(s.check()));
        return o;
    }

    static ArrayNode issues(StatementCheck.Result check) {
        ArrayNode issues = StrictJson.MAPPER.createArrayNode();
        check.issues().forEach(i -> {
            ObjectNode n = issues.addObject().put("questionId", i.questionId()).put("code", i.code().name())
                    .put("severity", i.severity().name())
                    .put("field", i.code().field() == null ? null : i.code().field().name());
            ArrayNode values = n.putArray("values");
            i.values().forEach(values::add);
        });
        return issues;
    }

    private static void requireReader(Authentication auth) {
        if (!has(auth, Roles.ASSESSOR) && !has(auth, Roles.APPROVER)) {
            throw notFound();
        }
    }

    private static void requireRole(Authentication auth, String role) {
        requireReader(auth);
        if (!has(auth, role)) {
            throw new AccessDeniedException("Rolle fehlt");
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
