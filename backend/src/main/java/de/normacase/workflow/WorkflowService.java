package de.normacase.workflow;

import de.normacase.assessment.AssessmentJson;
import de.normacase.assessment.AssessmentService;
import de.normacase.assessment.AssessmentService.Assessment;
import de.normacase.assessment.CaseInput;
import de.normacase.assessment.ExternalReference;
import de.normacase.assessment.InvalidCaseInputException;
import de.normacase.assessment.UnknownReleaseException;
import de.normacase.common.StrictJson;
import de.normacase.documents.DocumentStore;
import de.normacase.documents.DocumentStore.Answer;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.IncomingDocument;
import de.normacase.documents.DossierTriage;
import de.normacase.documents.StatementCheck;
import de.normacase.knowledge.DossierProfile;
import de.normacase.knowledge.DossierProfiles;
import de.normacase.identity.Actor;
import de.normacase.knowledge.AssessmentOutcome;
import de.normacase.outbound.OutboundAcknowledged;
import de.normacase.outbound.OutboundQueue;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

/**
 * Vorgänge von der Einlieferung bis zur Rückgabe: Bewertung, Routing in Körbe, Bestätigung, Vier-Augen-Freigabe,
 * Rückgabe und Löschung. Fallinhalte sind befristet; nach Quittung des Fachsystems bleiben nur Metadaten.
 */
@Service
public class WorkflowService {

    private final JdbcClient jdbc;
    private final AssessmentService assessments;
    private final DocumentStore documents;
    private final DossierProfiles profiles;
    private final de.normacase.grouping.Grouper grouper;
    private final OutboundQueue outbound;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Duration openRetention;
    private final Duration closedRetention;

    WorkflowService(JdbcClient jdbc, AssessmentService assessments, DocumentStore documents, DossierProfiles profiles,
            de.normacase.grouping.Grouper grouper, OutboundQueue outbound, ApplicationEventPublisher events, Clock clock,
            @Value("${normacase.workflow.open-retention:P30D}") Duration openRetention,
            @Value("${normacase.workflow.closed-retention:P7D}") Duration closedRetention) {
        this.jdbc = jdbc;
        this.assessments = assessments;
        this.documents = documents;
        this.profiles = profiles;
        this.grouper = grouper;
        this.outbound = outbound;
        this.events = events;
        this.clock = clock;
        this.openRetention = openRetention;
        this.closedRetention = closedRetention;
    }

    /** {@code order} ist der optionale Auftrag zur Akte (Fragen, Zeitraum, angeforderte Unterlagen). */
    public record OpenProcess(String knowledgeRelease, ExternalReference reference, String displayName, CaseInput input,
            List<IncomingDocument> documents, DossierOrder order) {

        public OpenProcess(String knowledgeRelease, ExternalReference reference, String displayName, CaseInput input,
                List<IncomingDocument> documents) {
            this(knowledgeRelease, reference, displayName, input, documents, null);
        }
    }

    /** {@code outcome} ist ein {@link AssessmentOutcome} oder {@link #NOT_ASSESSED}. */
    public record ProcessRef(UUID processId, ProcessState state, String outcome, UUID evidenceId) {
    }

    /** Ergebnis für Vorgänge ohne Bewertung (Unterlagensichtung, technische Klärung). */
    public static final String NOT_ASSESSED = "NOT_ASSESSED";

    /** Fehlercodes der technischen Klärung; technische Bezeichner ohne Fallinhalt. */
    public static final String UNKNOWN_RELEASE = "UNKNOWN_RELEASE";
    public static final String INVALID_CASE_INPUT = "INVALID_CASE_INPUT";

    @Transactional
    public ProcessRef open(OpenProcess request, Actor actor) {
        return open(request, actor, false);
    }

    /**
     * Öffnet einen Vorgang. Ohne Regelwerk geht er in die Unterlagensichtung. Mit {@code lenient} landen Vorgänge,
     * die vor der Bewertung scheitern, in der technischen Klärung statt abgelehnt zu werden (RFC 7240,
     * {@code Prefer: handling=lenient}). Die Vorprüfung schreibt nichts und markiert keine Transaktion.
     */
    @Transactional
    public ProcessRef open(OpenProcess request, Actor actor, boolean lenient) {
        if (request.knowledgeRelease() == null) {
            return insert(request, actor, ProcessState.DOCUMENT_REVIEW, NOT_ASSESSED, null, null, null);
        }
        if (lenient) {
            String error = null;
            try {
                assessments.replay(request.knowledgeRelease(), request.input());
            } catch (UnknownReleaseException e) {
                error = UNKNOWN_RELEASE;
            } catch (InvalidCaseInputException e) {
                error = INVALID_CASE_INPUT;
            }
            if (error != null) {
                return insert(request, actor, ProcessState.TECHNICAL_CLARIFICATION, NOT_ASSESSED, null, null, error);
            }
        }
        Assessment assessment = assessments.assess(request.knowledgeRelease(), request.input(), request.reference(), actor);
        return insert(request, actor, route(assessment.result().outcome()), assessment.result().outcome().name(),
                StrictJson.write(assessment.document()), assessment.evidenceId(), null);
    }

    private ProcessRef insert(OpenProcess request, Actor actor, ProcessState state, String outcome, String assessmentJson,
            UUID evidenceId, String technicalError) {
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        jdbc.sql("""
                insert into workflow.process (process_id, external_system, external_case_id, submitted_by, knowledge_release,
                    state, queue, outcome, case_input, assessment, evidence_id, technical_error, received_at, updated_at,
                    expires_at)
                values (:id, :system, :caseId, :by, :release, :state, :queue, :outcome, cast(:input as jsonb),
                    cast(:assessment as jsonb), :evidence, :error, :now, :now, :expires)""")
                .param("id", id).param("system", request.reference().system()).param("caseId", request.reference().caseId())
                .param("by", actor.id()).param("release", request.knowledgeRelease()).param("state", state.name())
                .param("queue", state.queue().id()).param("outcome", outcome)
                .param("input", request.input() == null ? null : StrictJson.write(AssessmentJson.caseInput(request.input())))
                .param("assessment", assessmentJson)
                .param("evidence", evidenceId).param("error", technicalError).param("now", Timestamp.from(now))
                .param("expires", Timestamp.from(now.plus(openRetention))).update();
        jdbc.sql("insert into workflow.process_subject (process_id, display_name) values (:id, :name)")
                .param("id", id).param("name", request.displayName()).update();
        documents.store(id, request.documents());
        if (request.order() != null) {
            documents.storeOrder(id, request.order());
        }
        record(id, request.reference(), ProcessEvent.Action.RECEIVED, actor.id(), outcome, technicalError);
        return new ProcessRef(id, state, outcome, evidenceId);
    }

    @Transactional
    public ProcessRef clarify(UUID processId, CaseInput input, Actor actor) {
        Row row = require(processId);
        if (!clarifiable(row)) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Vorgang ist nicht in Bearbeitung");
        }
        Assessment assessment = assessments.assess(row.knowledgeRelease(), input, row.reference(), actor);
        ProcessState state = route(assessment.result().outcome());
        transition(row, state, """
                case_input = cast(:input as jsonb), assessment = cast(:assessment as jsonb), outcome = :outcome,
                evidence_id = :evidence, confirmed_by = null, technical_error = null""", q -> q
                .param("input", StrictJson.write(AssessmentJson.caseInput(input)))
                .param("assessment", StrictJson.write(assessment.document()))
                .param("outcome", assessment.result().outcome().name())
                .param("evidence", assessment.evidenceId()));
        record(processId, row.reference(), ProcessEvent.Action.CLARIFIED, actor.id(), assessment.result().outcome().name(), null);
        return new ProcessRef(processId, state, assessment.result().outcome().name(), assessment.evidenceId());
    }

    /** Angaben ergänzen ist möglich, solange bewertet werden kann und noch nicht bestätigt wurde. */
    public static boolean clarifiable(Row row) {
        return switch (row.state()) {
            case IN_CLARIFICATION, IN_CONFLICT_REVIEW, IN_REVIEW -> true;
            case TECHNICAL_CLARIFICATION -> INVALID_CASE_INPUT.equals(row.technicalError());
            default -> false;
        };
    }

    @Transactional
    public void confirm(UUID processId, Actor actor) {
        Row row = require(processId);
        expect(row, ProcessState.IN_REVIEW);
        transition(row, ProcessState.AWAITING_APPROVAL, "confirmed_by = :by", q -> q.param("by", actor.id()));
        record(processId, row.reference(), ProcessEvent.Action.CONFIRMED, actor.id(), row.outcome(), null);
    }

    @Transactional
    public void approve(UUID processId, Actor actor) {
        Row row = require(processId);
        expect(row, ProcessState.AWAITING_APPROVAL);
        if (actor.id().equals(row.confirmedBy())) {
            throw new WorkflowException(WorkflowException.Kind.FOUR_EYES, "Freigabe durch eine zweite Person erforderlich");
        }
        transition(row, ProcessState.DISPATCHED, null, q -> q);
        ObjectNode payload = StrictJson.object();
        payload.put("processId", processId.toString());
        payload.put("outcome", row.outcome());
        payload.put("confirmedBy", row.confirmedBy());
        payload.put("approvedBy", actor.id());
        payload.put("evidenceId", row.evidenceId() == null ? null : row.evidenceId().toString());
        if (row.assessmentJson() == null) {
            payload.putNull("assessment");
        } else {
            payload.set("assessment", StrictJson.parseObject(row.assessmentJson()).node());
        }
        if (row.knowledgeRelease() == null) {
            payload.set("statement", statementPayload(processId));
        }
        outbound.enqueue(processId, row.submittedBy(), row.reference(), payload);
        record(processId, row.reference(), ProcessEvent.Action.APPROVED, actor.id(), row.outcome(), null);
    }

    @Transactional
    public void reject(UUID processId, RejectionReason reason, Actor actor) {
        Row row = require(processId);
        expect(row, ProcessState.AWAITING_APPROVAL);
        // Ohne Regelwerk kam der Vorgang aus der Sichtung mit Stellungnahme und geht dorthin zurück.
        ProcessState back = row.knowledgeRelease() == null ? ProcessState.DOCUMENT_REVIEW : ProcessState.IN_REVIEW;
        transition(row, back, "confirmed_by = null", q -> q);
        record(processId, row.reference(), ProcessEvent.Action.REJECTED, actor.id(), row.outcome(), reason.name());
    }

    /** Stand der Stellungnahme: Auftrag, Profil, Sichtung, Antworten und Vollständigkeit aus einem Guss. */
    public record Statement(DossierOrder order, DossierProfile profile, DossierTriage.Result triage, List<Answer> answers,
            StatementCheck.Result check, boolean editable) {
    }

    /** Fristen gelten in deutscher Zeit, wie in der Aktensichtung. */
    static final java.time.ZoneId DEADLINE_ZONE = java.time.ZoneId.of("Europe/Berlin");

    /** Stellungnahme lesen; leer, wenn der Vorgang keinen Auftrag zur Akte hat. */
    public Optional<Statement> statement(UUID processId) {
        Row row = require(processId);
        return documents.order(processId).map(order -> {
            DossierProfile profile = profiles.profile(order.profileId()).orElse(null);
            DossierTriage.Result triage = DossierTriage.triage(documents.list(processId), order, profile, DEADLINE_ZONE);
            List<Answer> answers = documents.answers(processId);
            return new Statement(order, profile, triage, answers,
                    StatementCheck.check(order, profile, triage, answers, codingState(processId, order)),
                    statementEditable(row));
        });
    }

    private StatementCheck.CodingState codingState(UUID processId, DossierOrder order) {
        DocumentStore.HospitalCoding hospital = order.hospitalCoding();
        if (hospital == null) {
            return null;
        }
        var changes = documents.codingChanges(processId);
        var assessor = de.normacase.documents.CodingChanges.apply(hospital, changes);
        var grouping = grouper.group(new de.normacase.grouping.Grouper.Coding(assessor.mainDiagnosis(),
                assessor.secondaryDiagnoses(), assessor.procedures()));
        return new StatementCheck.CodingState(changes.size(), grouping.status() != de.normacase.grouping.Grouper.Status.UNKNOWN,
                de.normacase.documents.CodingScope.outside(order, profiles.profile(order.profileId()).orElse(null), changes));
    }

    /** Antworten lassen sich nur in der Sichtung ändern, nicht während der Freigabe. */
    public static boolean statementEditable(Row row) {
        return row.state() == ProcessState.DOCUMENT_REVIEW && row.knowledgeRelease() == null;
    }

    /**
     * Antwort auf eine Frage speichern. Das Ergebnis muss im Aktenprofil stehen; ob es zur Akte passt, meldet die
     * Vollständigkeitsprüfung, nicht das Speichern, damit der Gutachter in beliebiger Reihenfolge arbeiten kann.
     */
    @Transactional
    public Statement saveAnswer(UUID processId, String questionId, String finding, String statement,
            List<DocumentStore.Evidence> evidence, Actor actor) {
        Row row = lock(processId);
        if (!statementEditable(row)) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Stellungnahme ist nicht in Bearbeitung");
        }
        DossierOrder order = documents.order(processId)
                .orElseThrow(() -> new WorkflowException(WorkflowException.Kind.CONFLICT, "Vorgang hat keinen Auftrag"));
        DossierProfile profile = profiles.profile(order.profileId()).orElse(null);
        if (finding != null && (profile == null || profile.finding(finding).isEmpty())) {
            throw new de.normacase.documents.InvalidDocumentContentException(questionId, "Ergebnis nicht im Aktenprofil");
        }
        documents.saveAnswer(processId, new Answer(questionId, finding, statement, evidence, actor.id(), clock.instant()));
        return statement(processId).orElseThrow();
    }

    /**
     * Stellungnahme abschließen: nur ohne blockierende Punkte. Der Vorgang geht in die Vier-Augen-Freigabe; wer
     * abschließt, gilt als bestätigende Person und darf nicht selbst freigeben.
     */
    @Transactional
    public void completeStatement(UUID processId, Actor actor) {
        Row row = lock(processId);
        if (!statementEditable(row)) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Stellungnahme ist nicht in Bearbeitung");
        }
        Statement statement = statement(processId)
                .orElseThrow(() -> new WorkflowException(WorkflowException.Kind.CONFLICT, "Vorgang hat keinen Auftrag"));
        if (!statement.check().complete()) {
            throw new StatementIncompleteException(statement.check());
        }
        transition(row, ProcessState.AWAITING_APPROVAL, "confirmed_by = :by", q -> q.param("by", actor.id()));
        record(processId, row.reference(), ProcessEvent.Action.CONFIRMED, actor.id(), row.outcome(), null);
    }

    private ObjectNode statementPayload(UUID processId) {
        Statement statement = statement(processId).orElse(null);
        ObjectNode o = StrictJson.object();
        if (statement == null) {
            return o;
        }
        o.put("profile", statement.order().profileId());
        o.put("profileRelease", statement.profile() == null ? null : statement.profile().releaseId());
        var answers = o.putArray("answers");
        var byQuestion = new java.util.HashMap<String, Answer>();
        statement.answers().forEach(a -> byQuestion.put(a.questionId(), a));
        for (var q : statement.order().questions()) {
            Answer a = byQuestion.get(q.id());
            ObjectNode n = answers.addObject().put("questionId", q.id()).put("topic", q.topic())
                    .put("finding", a == null ? null : a.finding()).put("statement", a == null ? "" : a.statement());
            var ev = n.putArray("evidence");
            if (a != null) {
                a.evidence().forEach(e -> ev.addObject().put("documentId", e.documentId()).put("page", e.page()));
            }
        }
        DocumentStore.HospitalCoding hospital = statement.order().hospitalCoding();
        if (hospital != null) {
            var changes = documents.codingChanges(processId);
            var assessor = de.normacase.documents.CodingChanges.apply(hospital, changes);
            ObjectNode coding = o.putObject("coding");
            var list = coding.putArray("changes");
            changes.forEach(c -> list.addObject().put("kind", c.kind().name()).put("target", c.target().name())
                    .put("fromCode", c.fromCode()).put("toCode", c.toCode()));
            ObjectNode md = coding.putObject("assessorCoding").put("mainDiagnosis", assessor.mainDiagnosis());
            assessor.secondaryDiagnoses().forEach(md.putArray("secondaryDiagnoses")::add);
            assessor.procedures().forEach(md.putArray("procedures")::add);
            var info = grouper.info();
            coding.put("grouper", info.grouperId()).put("grouperRelease", info.releaseId())
                    .put("grouperValidationLevel", info.validationLevel());
            var g = grouper.group(new de.normacase.grouping.Grouper.Coding(assessor.mainDiagnosis(),
                    assessor.secondaryDiagnoses(), assessor.procedures()));
            coding.put("assessorGrouping", g.status().name()).put("assessorDrg", g.drg());
        }
        return o;
    }

    Row lock(UUID processId) {
        require(processId);
        jdbc.sql("select process_id from workflow.process where process_id = :id for update").param("id", processId)
                .query(UUID.class).single();
        return require(processId);
    }

    /** Nach Quittung durch das Fachsystem: Fallinhalte, Identifikationsdaten und Dokumente sofort löschen. */
    @EventListener
    void on(OutboundAcknowledged event) {
        Row row = require(event.processId());
        expect(row, ProcessState.DISPATCHED);
        transition(row, ProcessState.CLOSED, "case_input = null, assessment = null, expires_at = :expires",
                q -> q.param("expires", Timestamp.from(clock.instant().plus(closedRetention))));
        jdbc.sql("delete from workflow.process_subject where process_id = :id").param("id", row.processId()).update();
        // Notizen in „Meine Ablage“ sind Freitext und gehen mit den Fallinhalten; Ordner, Farbe und Lesezeichen bleiben.
        jdbc.sql("update workflow.personal_mark set note = null where process_id = :id").param("id", row.processId()).update();
        documents.deleteAll(row.processId());
        record(row.processId(), row.reference(), ProcessEvent.Action.ACKNOWLEDGED, event.acknowledgedBy(), row.outcome(), null);
    }

    /**
     * Nachlieferung von Unterlagen durch das einliefernde Fachsystem, solange der Vorgang nicht zurückgegeben ist.
     * Große Akten kommen so in Teilen an; jede Unterlage trägt ihren eigenen Eingangszeitpunkt.
     */
    @Transactional
    public int addDocuments(UUID processId, List<IncomingDocument> incoming, Actor actor) {
        Row row = find(processId).filter(r -> r.submittedBy().equals(actor.id()))
                .orElseThrow(() -> new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Vorgang nicht gefunden"));
        if (row.state() == ProcessState.DISPATCHED || row.state() == ProcessState.CLOSED) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Vorgang ist bereits zurückgegeben");
        }
        jdbc.sql("select process_id from workflow.process where process_id = :id for update").param("id", processId)
                .query(UUID.class).single();
        documents.store(processId, incoming);
        record(processId, row.reference(), ProcessEvent.Action.DOCUMENTS_ADDED, actor.id(), row.outcome(),
                null);
        return documents.count(processId);
    }

    /**
     * Das einliefernde Fachsystem zieht einen Vorgang zurück (Intervenierbarkeit): Inhalte, Identifikationsdaten,
     * Dokumente und nicht abgeholte Ergebnisse werden sofort gelöscht; der Nachweis bleibt.
     */
    @Transactional
    public void withdraw(UUID processId, Actor actor) {
        Row row = find(processId).filter(r -> r.submittedBy().equals(actor.id()))
                .orElseThrow(() -> new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Vorgang nicht gefunden"));
        documents.deleteAll(processId);
        outbound.discard(processId);
        jdbc.sql("delete from workflow.process where process_id = :id").param("id", processId).update();
        record(processId, row.reference(), ProcessEvent.Action.WITHDRAWN, actor.id(), row.outcome(), null);
    }

    /** Löscht abgelaufene Vorgänge vollständig. Mehrere Instanzen sperren sich gegenseitig zeilenweise aus. */
    @Transactional
    public int purgeExpired(Instant now) {
        List<Row> expired = jdbc.sql(SELECT + " where expires_at <= :now order by expires_at limit 500 for update skip locked")
                .param("now", Timestamp.from(now)).query(WorkflowService::row).list();
        for (Row row : expired) {
            documents.deleteAll(row.processId());
            outbound.discard(row.processId());
            jdbc.sql("delete from workflow.process where process_id = :id").param("id", row.processId()).update();
            if (row.state() != ProcessState.CLOSED) {
                record(row.processId(), row.reference(), ProcessEvent.Action.EXPIRED, "system", row.outcome(), null);
            }
        }
        return expired.size();
    }

    public Optional<Row> find(UUID processId) {
        return jdbc.sql(SELECT + " where process_id = :id").param("id", processId).query(WorkflowService::row).optional();
    }

    private Row require(UUID processId) {
        return find(processId).orElseThrow(() -> new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Vorgang nicht gefunden"));
    }

    private static void expect(Row row, ProcessState state) {
        if (row.state() != state) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Aktion im aktuellen Zustand nicht möglich");
        }
    }

    private static ProcessState route(AssessmentOutcome outcome) {
        return switch (outcome) {
            case INCOMPLETE -> ProcessState.IN_CLARIFICATION;
            case HUMAN_REVIEW -> ProcessState.IN_CONFLICT_REVIEW;
            case SUPPORTED, NOT_SUPPORTED, NOT_APPLICABLE -> ProcessState.IN_REVIEW;
        };
    }

    private void transition(Row row, ProcessState to, String extraSet,
            java.util.function.UnaryOperator<JdbcClient.StatementSpec> params) {
        String sql = "update workflow.process set state = :to, queue = :queue, updated_at = :now, version = version + 1"
                + (extraSet == null ? "" : ", " + extraSet)
                + " where process_id = :id and version = :version";
        int updated = params.apply(jdbc.sql(sql)
                        .param("to", to.name()).param("queue", to.queue().id()).param("now", Timestamp.from(clock.instant()))
                        .param("id", row.processId()).param("version", row.version()))
                .update();
        if (updated != 1) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Vorgang wurde zwischenzeitlich geändert");
        }
    }

    private void record(UUID processId, ExternalReference reference, ProcessEvent.Action action, String actor, String outcome,
            String reason) {
        if (action != ProcessEvent.Action.EXPIRED && action != ProcessEvent.Action.WITHDRAWN) {
            jdbc.sql("""
                    insert into workflow.review_event (process_id, at, actor, action, reason)
                    values (:id, :at, :actor, :action, :reason)""")
                    .param("id", processId).param("at", Timestamp.from(clock.instant())).param("actor", actor)
                    .param("action", action.name()).param("reason", reason).update();
        }
        events.publishEvent(new ProcessEvent(processId, reference, action, actor, outcome, reason, clock.instant()));
    }

    static final String SELECT = """
            select process_id, external_system, external_case_id, submitted_by, knowledge_release, state, outcome,
                   assessment::text, evidence_id, confirmed_by, version, received_at, expires_at, technical_error
            from workflow.process""";

    static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(rs.getObject(1, UUID.class), new ExternalReference(rs.getString(2), rs.getString(3)), rs.getString(4),
                rs.getString(5), ProcessState.valueOf(rs.getString(6)), rs.getString(7), rs.getString(8),
                rs.getObject(9, UUID.class), rs.getString(10), rs.getInt(11), rs.getTimestamp(12).toInstant(),
                rs.getTimestamp(13).toInstant(), rs.getString(14));
    }

    /** Interne Sicht auf einen Vorgang. {@code assessmentJson} ist nach Abschluss {@code null}. */
    public record Row(UUID processId, ExternalReference reference, String submittedBy, String knowledgeRelease,
            ProcessState state, String outcome, String assessmentJson, UUID evidenceId, String confirmedBy, int version,
            Instant receivedAt, Instant expiresAt, String technicalError) {
    }
}
