package de.normacase.intake.internal;

import de.normacase.assessment.AssessmentJson;
import de.normacase.assessment.ExternalReference;
import de.normacase.common.InvalidDocumentException;
import de.normacase.common.Problems;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import de.normacase.documents.DocumentStore;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.IncomingDocument;
import de.normacase.documents.DocumentStore.Question;
import de.normacase.documents.DocumentStore.Reference;
import de.normacase.documents.DocumentStore.RequestedDocument;
import de.normacase.knowledge.DossierProfile;
import de.normacase.knowledge.DossierProfiles;
import java.time.LocalDate;
import de.normacase.identity.Actor;
import de.normacase.workflow.WorkflowService;
import de.normacase.workflow.WorkflowService.OpenProcess;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

/**
 * Generischer Eingang für Fachsysteme. Idempotent über {@code Idempotency-Key}: eine Wiederholung mit gleichem Inhalt
 * liefert denselben Vorgang, ein anderer Inhalt unter gleichem Schlüssel wird abgelehnt.
 */
@RestController
class IntakeController {

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{8,128}");

    private final JdbcClient jdbc;
    private final WorkflowService workflow;
    private final Clock clock;
    private final DossierProfiles profiles;

    IntakeController(JdbcClient jdbc, WorkflowService workflow, Clock clock, DossierProfiles profiles) {
        this.jdbc = jdbc;
        this.workflow = workflow;
        this.clock = clock;
        this.profiles = profiles;
    }

    @PostMapping(path = "/api/v1/intake", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('integration')")
    @Transactional
    ResponseEntity<?> submit(@RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestHeader(name = "Prefer", required = false) String prefer, @RequestBody String body,
            Authentication authentication) {
        if (key == null || !KEY.matcher(key).matches()) {
            return ResponseEntity.badRequest().body(Problems.of(HttpStatus.BAD_REQUEST, "idempotency-key-required",
                    "Idempotency-Key fehlt", "Jede Einlieferung braucht einen Idempotency-Key (8–128 Zeichen)."));
        }
        Actor actor = Actor.from(authentication);
        String requestHash = sha256(body.getBytes(StandardCharsets.UTF_8));
        jdbc.sql("select pg_advisory_xact_lock(hashtext(:k))").param("k", actor.id() + "|" + key).query().singleRow();
        Optional<Receipt> previous = jdbc.sql("""
                select request_sha256, process_id from intake.receipt where submitted_by = :by and idempotency_key = :k""")
                .param("by", actor.id()).param("k", key)
                .query((rs, n) -> new Receipt(rs.getString(1), rs.getObject(2, UUID.class))).optional();
        if (previous.isPresent()) {
            if (!previous.get().requestSha256().equals(requestHash)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Problems.of(HttpStatus.CONFLICT,
                        "idempotency-key-reused", "Schlüssel bereits verwendet",
                        "Unter diesem Idempotency-Key wurde ein anderer Inhalt eingeliefert."));
            }
            return response(HttpStatus.OK, previous.get().processId(), true);
        }

        OpenProcess request = parse(body);
        if (request.order() != null) {
            checkProfile(request.order(), profiles);
            checkPreviousDocuments(request);
        }
        var ref = workflow.open(request, actor, lenient(prefer));
        jdbc.sql("""
                insert into intake.receipt (submitted_by, idempotency_key, request_sha256, process_id, received_at)
                values (:by, :k, :h, :p, :at)""")
                .param("by", actor.id()).param("k", key).param("h", requestHash).param("p", ref.processId())
                .param("at", Timestamp.from(clock.instant())).update();
        return response(HttpStatus.CREATED, ref.processId(), false);
    }

    /** Rückzug durch das Fachsystem: löscht den Vorgang sofort. Fremde Vorgänge sind nicht sichtbar (404). */
    @org.springframework.web.bind.annotation.DeleteMapping("/api/v1/intake/{processId}")
    @PreAuthorize("hasRole('integration')")
    ResponseEntity<Void> withdraw(@org.springframework.web.bind.annotation.PathVariable UUID processId, Authentication authentication) {
        workflow.withdraw(processId, Actor.from(authentication));
        return ResponseEntity.noContent().build();
    }

    /**
     * Nachlieferung von Unterlagen zu einem eigenen, noch offenen Vorgang. Idempotent über {@code Idempotency-Key} wie
     * die Einlieferung; je Aufruf höchstens 100 Dokumente.
     */
    @PostMapping(path = "/api/v1/intake/{processId}/documents", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('integration')")
    @Transactional
    ResponseEntity<?> addDocuments(@org.springframework.web.bind.annotation.PathVariable UUID processId,
            @RequestHeader(name = "Idempotency-Key", required = false) String key, @RequestBody String body,
            Authentication authentication) {
        if (key == null || !KEY.matcher(key).matches()) {
            return ResponseEntity.badRequest().body(Problems.of(HttpStatus.BAD_REQUEST, "idempotency-key-required",
                    "Idempotency-Key fehlt", "Jede Einlieferung braucht einen Idempotency-Key (8–128 Zeichen)."));
        }
        Actor actor = Actor.from(authentication);
        String requestHash = sha256((processId + "|" + body).getBytes(StandardCharsets.UTF_8));
        jdbc.sql("select pg_advisory_xact_lock(hashtext(:k))").param("k", actor.id() + "|" + key).query().singleRow();
        Optional<Receipt> previous = jdbc.sql("""
                select request_sha256, process_id from intake.receipt where submitted_by = :by and idempotency_key = :k""")
                .param("by", actor.id()).param("k", key)
                .query((rs, n) -> new Receipt(rs.getString(1), rs.getObject(2, UUID.class))).optional();
        if (previous.isPresent()) {
            if (!previous.get().requestSha256().equals(requestHash)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Problems.of(HttpStatus.CONFLICT,
                        "idempotency-key-reused", "Schlüssel bereits verwendet",
                        "Unter diesem Idempotency-Key wurde ein anderer Inhalt eingeliefert."));
            }
            return response(HttpStatus.OK, processId, true);
        }
        Obj root = StrictJson.parseObject(body).allow(Set.of("documents"));
        List<IncomingDocument> documents = documents(root);
        if (documents.isEmpty()) {
            throw new InvalidDocumentException(root.path() + ".documents", "Mindestens ein Dokument erwartet");
        }
        workflow.addDocuments(processId, documents, actor);
        jdbc.sql("""
                insert into intake.receipt (submitted_by, idempotency_key, request_sha256, process_id, received_at)
                values (:by, :k, :h, :p, :at)""")
                .param("by", actor.id()).param("k", key).param("h", requestHash).param("p", processId)
                .param("at", Timestamp.from(clock.instant())).update();
        return response(HttpStatus.CREATED, processId, false);
    }

    /** Dokumente des Vorauftrags müssen in derselben Einlieferung stehen. */
    static void checkPreviousDocuments(OpenProcess request) {
        var previous = request.order().previousOrder();
        if (previous == null) {
            return;
        }
        Set<String> ids = new java.util.HashSet<>();
        request.documents().forEach(d -> ids.add(d.id()));
        for (String id : previous.documentIds()) {
            if (!ids.contains(id)) {
                throw new InvalidDocumentException("$.order.previousOrder.documentIds",
                        "Dokument des Vorauftrags fehlt in der Einlieferung");
            }
        }
    }

    /** Profil, Auftragsart und Prüfgegenstände des Auftrags müssen im Knowledge-Verzeichnis bekannt sein. */
    static void checkProfile(DossierOrder order, DossierProfiles profiles) {
        DossierProfile profile = profiles.profile(order.profileId())
                .orElseThrow(() -> new InvalidDocumentException("$.order.profile", "Unbekanntes Aktenprofil"));
        boolean followUp = false;
        if (order.orderType() != null) {
            followUp = profile.orderType(order.orderType())
                    .orElseThrow(() -> new InvalidDocumentException("$.order.orderType", "Auftragsart nicht im Aktenprofil"))
                    .followUp();
        }
        if (followUp != (order.previousOrder() != null)) {
            throw new InvalidDocumentException("$.order.previousOrder",
                    followUp ? "Folgeauftrag ohne Vorauftrag" : "Vorauftrag nur bei einem Folgeauftrag");
        }
        for (Question q : order.questions()) {
            if (profile.topic(q.topic()).isEmpty()) {
                throw new InvalidDocumentException("$.order.questions", "Prüfgegenstand nicht im Aktenprofil: " + q.topic());
            }
            if (!q.codingScope().isEmpty() && !profile.topic(q.topic()).orElseThrow().coding()) {
                throw new InvalidDocumentException("$.order.questions",
                        "Prüfumfang der Kodierung nur bei einem Prüfgegenstand zur Kodierung: " + q.id());
            }
        }
    }

    private ResponseEntity<String> response(HttpStatus status, UUID processId, boolean replayed) {
        var row = workflow.find(processId);
        ObjectNode o = StrictJson.object();
        o.put("processId", processId.toString());
        o.put("replayed", replayed);
        row.ifPresent(r -> {
            o.put("state", r.state().name());
            o.put("outcome", r.outcome());
            o.put("evidenceId", r.evidenceId() == null ? null : r.evidenceId().toString());
        });
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore())
                .body(StrictJson.write(o));
    }

    /** RFC 7240: {@code Prefer: handling=lenient} leitet Vorgänge, die vor der Bewertung scheitern, in die technische Klärung. */
    static boolean lenient(String prefer) {
        if (prefer == null) {
            return false;
        }
        for (String part : prefer.split(",")) {
            if (part.trim().replace(" ", "").equalsIgnoreCase("handling=lenient")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ohne {@code knowledgeRelease} ist der Vorgang eine reine Unterlagensichtung; dann darf kein {@code case} folgen.
     * Mit Regelwerk ist {@code case} Pflicht.
     */
    static OpenProcess parse(String body) {
        Obj root = StrictJson.parseObject(body)
                .allow(Set.of("knowledgeRelease", "externalReference", "subject", "case", "documents", "order"));
        Obj ref = root.object("externalReference").allow(Set.of("system", "caseId"));
        Obj subject = root.object("subject").allow(Set.of("displayName"));
        String displayName = subject.string("displayName");
        if (displayName.isBlank() || displayName.length() > 200) {
            throw new InvalidDocumentException(subject.path() + ".displayName", "Anzeigename fehlt oder ist zu lang");
        }
        List<IncomingDocument> documents = documents(root);
        DossierOrder order = root.has("order") ? order(root.object("order")) : null;
        String release = root.optString("knowledgeRelease");
        if (release == null && root.has("case")) {
            throw new InvalidDocumentException(root.path() + ".case", "Ohne Regelwerk keine Falldaten (Unterlagensichtung)");
        }
        if (release == null && documents.isEmpty()) {
            throw new InvalidDocumentException(root.path() + ".documents", "Unterlagensichtung braucht mindestens ein Dokument");
        }
        return new OpenProcess(release, new ExternalReference(ref.string("system"), ref.string("caseId")), displayName,
                release == null ? null : AssessmentJson.readCase(root.object("case")), documents, order);
    }

    static List<IncomingDocument> documents(Obj root) {
        return root.list("documents", (node, path) -> {
            Obj d = Obj.of(node, path).allow(Set.of("id", "title", "mediaType", "contentBase64", "pagesBase64",
                    "category", "issuedOn", "references", "documentClass", "textPages"));
            String issued = d.optString("issuedOn");
            LocalDate issuedOn;
            try {
                issuedOn = issued == null ? null : LocalDate.parse(issued);
            } catch (java.time.format.DateTimeParseException e) {
                throw new InvalidDocumentException(path + ".issuedOn", "Datum als JJJJ-MM-TT erwartet");
            }
            List<Reference> references = d.has("references") ? d.list("references", (r, rp) -> {
                Obj source = Obj.of(r, rp).allow(Set.of("field", "page"));
                return new Reference(source.string("field"), source.integer("page"));
            }) : List.of();
            return new IncomingDocument(d.string("id"), d.string("title"), d.string("mediaType"),
                    base64(d.string("contentBase64"), path + ".contentBase64"),
                    d.has("pagesBase64") ? d.list("pagesBase64", (p, pp) -> base64(p.isString() ? p.stringValue() : null, pp)) : List.of(),
                    d.has("category") ? d.string("category") : "OTHER", issuedOn, references, d.optString("documentClass"),
                    d.has("textPages") ? d.list("textPages", (t, tp) -> {
                        if (!t.isString()) {
                            throw new InvalidDocumentException(tp, "Text je Seite erwartet");
                        }
                        return t.stringValue();
                    }) : List.of());
        });
    }

    /** Auftrag zur Akte: Aktenprofil, Bezugszeitraum, Fragen mit Prüfgegenstand, angeforderte Unterlagen. */
    static DossierOrder order(Obj o) {
        o.allow(Set.of("profile", "period", "questions", "requestedDocuments", "hospitalCoding", "orderType", "previousOrder"));
        Obj period = o.optObject("period");
        if (period != null) {
            period.allow(Set.of("from", "to"));
        }
        return new DossierOrder(o.string("profile"), period == null ? null : period.optDate("from"),
                period == null ? null : period.optDate("to"),
                o.list("questions", (n, p) -> {
                    Obj q = Obj.of(n, p).allow(Set.of("id", "topic", "text", "codingScope"));
                    return new Question(q.string("id"), q.string("topic"), q.string("text"),
                            q.list("codingScope", IntakeController::codingTarget));
                }),
                o.list("requestedDocuments", (n, p) -> {
                    Obj r = Obj.of(n, p).allow(Set.of("documentClass", "requestedOn", "dueOn"));
                    return new RequestedDocument(r.string("documentClass"), r.optDate("requestedOn"), r.optDate("dueOn"));
                }),
                hospitalCoding(o.optObject("hospitalCoding")), o.optString("orderType"),
                previousOrder(o.optObject("previousOrder")));
    }

    /** Vorauftrag eines Folgeauftrags: Kennung im Fachsystem, Abschlusstag, Dokumente dieser Einlieferung von dort. */
    static DocumentStore.PreviousOrder previousOrder(Obj o) {
        if (o == null) {
            return null;
        }
        o.allow(Set.of("reference", "completedOn", "documentIds"));
        return new DocumentStore.PreviousOrder(o.string("reference"), o.optDate("completedOn"),
                o.list("documentIds", IntakeController::code));
    }

    /** Kodierung des Krankenhauses: abgerechnete DRG, Haupt- und Nebendiagnosen (ICD-10-GM), Prozeduren (OPS). */
    static DocumentStore.HospitalCoding hospitalCoding(Obj o) {
        if (o == null) {
            return null;
        }
        o.allow(Set.of("billedDrg", "mainDiagnosis", "secondaryDiagnoses", "procedures"));
        return new DocumentStore.HospitalCoding(o.optString("billedDrg"), o.string("mainDiagnosis"),
                o.list("secondaryDiagnoses", IntakeController::code), o.list("procedures", IntakeController::code));
    }

    private static de.normacase.documents.CodingChange.Target codingTarget(tools.jackson.databind.JsonNode n, String path) {
        try {
            return de.normacase.documents.CodingChange.Target.valueOf(code(n, path));
        } catch (IllegalArgumentException e) {
            throw new InvalidDocumentException(path, "Unbekannter Bereich der Kodierung");
        }
    }

        private static String code(tools.jackson.databind.JsonNode n, String path) {
        if (n == null || !n.isString()) {
            throw new InvalidDocumentException(path, "Text erwartet");
        }
        return n.stringValue();
    }

    private static byte[] base64(String value, String path) {
        try {
            return Base64.getDecoder().decode(value == null ? "" : value);
        } catch (IllegalArgumentException e) {
            throw new InvalidDocumentException(path, "Base64 erwartet");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    record Receipt(String requestSha256, UUID processId) {
    }
}
