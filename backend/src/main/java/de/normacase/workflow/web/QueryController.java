package de.normacase.workflow.web;

import de.normacase.common.InvalidDocumentException;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import de.normacase.identity.Actor;
import de.normacase.identity.Roles;
import de.normacase.workflow.WorkflowException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gespeicherte Abfragen der Prüfwerkstatt je Konto. Eine Abfrage kann für eine Rolle geteilt werden, die die anlegende
 * Person selbst hat; dann sehen alle Konten mit dieser Rolle sie, ändern und löschen kann sie nur die anlegende Person.
 * Abfragen ordnen nur die Fallliste und enthalten keine Fallinhalte ({@link QueryDefinition}).
 */
@RestController
class QueryController {

    static final int MAX_OWN = 50;
    private static final Set<String> SHAREABLE = Set.of(Roles.ASSESSOR, Roles.APPROVER);

    private final JdbcClient jdbc;
    private final Clock clock;

    QueryController(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private record Row(UUID id, String owner, String name, String sharedWith, String definition, Timestamp updatedAt) {
    }

    /** Eigene Abfragen und die für eine eigene Rolle geteilten Abfragen anderer, jeweils nach Name. */
    @GetMapping(path = "/api/v1/queries", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> list(Authentication auth) {
        String owner = reader(auth);
        List<String> roles = roles(auth);
        ObjectNode o = StrictJson.object();
        ArrayNode own = o.putArray("own");
        rows("where owner = :o", owner, roles).forEach(r -> write(own.addObject(), r, true));
        ArrayNode shared = o.putArray("shared");
        if (!roles.isEmpty()) {
            rows("where owner <> :o and shared_with in (:roles)", owner, roles).forEach(r -> write(shared.addObject(), r, false));
        }
        return json(HttpStatus.OK, o);
    }

    @Transactional
    @PostMapping(path = "/api/v1/queries", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> create(@RequestBody String body, Authentication auth) {
        String owner = reader(auth);
        Request request = request(body, auth);
        int count = jdbc.sql("select count(*) from workflow.saved_query where owner = :o").param("o", owner)
                .query(Integer.class).single();
        if (count >= MAX_OWN) {
            throw new InvalidDocumentException("$", "Höchstens " + MAX_OWN + " Abfragen");
        }
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(clock.instant());
        try {
            jdbc.sql("""
                    insert into workflow.saved_query (query_id, owner, name, shared_with, definition, created_at, updated_at)
                    values (:id, :o, :n, :s, cast(:d as jsonb), :at, :at)""")
                    .param("id", id).param("o", owner).param("n", request.name()).param("s", request.sharedWith())
                    .param("d", request.definition()).param("at", now).update();
        } catch (DuplicateKeyException e) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Eine Abfrage mit diesem Namen gibt es schon");
        }
        return json(HttpStatus.CREATED, write(StrictJson.object(), row(id), true));
    }

    @Transactional
    @PutMapping(path = "/api/v1/queries/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> update(@PathVariable UUID id, @RequestBody String body, Authentication auth) {
        String owner = reader(auth);
        requireOwn(id, owner);
        Request request = request(body, auth);
        try {
            jdbc.sql("""
                    update workflow.saved_query set name = :n, shared_with = :s, definition = cast(:d as jsonb), updated_at = :at
                    where query_id = :id and owner = :o""")
                    .param("n", request.name()).param("s", request.sharedWith()).param("d", request.definition())
                    .param("at", Timestamp.from(clock.instant())).param("id", id).param("o", owner).update();
        } catch (DuplicateKeyException e) {
            throw new WorkflowException(WorkflowException.Kind.CONFLICT, "Eine Abfrage mit diesem Namen gibt es schon");
        }
        return json(HttpStatus.OK, write(StrictJson.object(), row(id), true));
    }

    @Transactional
    @DeleteMapping("/api/v1/queries/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id, Authentication auth) {
        String owner = reader(auth);
        requireOwn(id, owner);
        jdbc.sql("delete from workflow.saved_query where query_id = :id and owner = :o").param("id", id).param("o", owner).update();
        return ResponseEntity.noContent().build();
    }

    private record Request(String name, String sharedWith, String definition) {
    }

    private static Request request(String body, Authentication auth) {
        Obj o = StrictJson.parseObject(body).allow(Set.of("name", "sharedWith", "definition"));
        String name = o.string("name").strip();
        if (name.isEmpty() || name.length() > 60) {
            throw new InvalidDocumentException("$.name", "Name mit 1 bis 60 Zeichen erwartet");
        }
        String sharedWith = o.optString("sharedWith");
        if (sharedWith != null && (!SHAREABLE.contains(sharedWith) || !roles(auth).contains(sharedWith))) {
            throw new InvalidDocumentException("$.sharedWith", "Teilen nur mit einer eigenen Rolle");
        }
        return new Request(name, sharedWith, StrictJson.write(QueryDefinition.canonical(o.object("definition"))));
    }

    /**
     * Eine fremde Abfrage gibt es für diese Person nicht (404), auch wenn sie geteilt ist: Ändern und Löschen darf nur
     * die anlegende Person, und die Antwort verrät nicht, welche Kennungen andere vergeben haben.
     */
    private void requireOwn(UUID id, String owner) {
        boolean own = jdbc.sql("select count(*) from workflow.saved_query where query_id = :id and owner = :o")
                .param("id", id).param("o", owner).query(Integer.class).single() > 0;
        if (!own) {
            throw new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Nicht gefunden");
        }
    }

    private List<Row> rows(String where, String owner, List<String> roles) {
        var sql = jdbc.sql("""
                select query_id, owner, name, shared_with, definition::text, updated_at from workflow.saved_query
                """ + where + " order by lower(name), query_id")
                .param("o", owner);
        if (where.contains(":roles")) {
            sql = sql.param("roles", roles);
        }
        return sql.query((rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getTimestamp(6))).list();
    }

    private Row row(UUID id) {
        return jdbc.sql("""
                select query_id, owner, name, shared_with, definition::text, updated_at from workflow.saved_query
                where query_id = :id""")
                .param("id", id)
                .query((rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getTimestamp(6))).single();
    }

    private static ObjectNode write(ObjectNode o, Row r, boolean editable) {
        o.put("id", r.id().toString()).put("name", r.name()).put("owner", r.owner()).put("sharedWith", r.sharedWith())
                .put("editable", editable).put("updatedAt", r.updatedAt().toInstant().toString());
        JsonNode definition = StrictJson.MAPPER.readTree(r.definition());
        o.set("definition", definition);
        return o;
    }

    private static List<String> roles(Authentication auth) {
        return auth.getAuthorities().stream().map(a -> a.getAuthority())
                .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).filter(SHAREABLE::contains).sorted().toList();
    }

    /** Wie die Ablage: nur Gutachter und Freigabe arbeiten mit der Fallliste. */
    private static String reader(Authentication auth) {
        if (roles(auth).isEmpty()) {
            throw new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Nicht gefunden");
        }
        return Actor.from(auth).id();
    }

    private static ResponseEntity<String> json(HttpStatus status, JsonNode node) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore())
                .body(StrictJson.write(node));
    }
}
