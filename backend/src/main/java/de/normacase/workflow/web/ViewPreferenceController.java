package de.normacase.workflow.web;

import de.normacase.common.InvalidDocumentException;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import de.normacase.identity.Actor;
import de.normacase.identity.Roles;
import de.normacase.workflow.WorkflowException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Ansicht der Prüfwerkstatt je Konto, damit der Browserspeicher leer bleiben kann. Nur Darstellung: Spalten,
 * Sortierung, Zeilenfärbung, Filterzeile, Vorschau, Dichte, Explorer, Plattformfälle. Gespeichert wird die geprüfte,
 * normierte Form; Unbekanntes wird abgelehnt.
 */
@RestController
class ViewPreferenceController {

    private static final Set<String> KEYS = Set.of("columns", "rowColors", "showFilters", "showDetails", "previewPosition",
            "previewSize", "density", "showNav", "includePlatform", "sort");
    private static final Set<String> FLAGS = Set.of("rowColors", "showFilters", "showDetails", "showNav", "includePlatform");

    private final JdbcClient jdbc;
    private final Clock clock;

    ViewPreferenceController(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** {@code settings} ist {@code null}, solange das Konto keine eigene Ansicht gespeichert hat. */
    @GetMapping(path = "/api/v1/preferences/view", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> get(Authentication auth) {
        String owner = owner(auth);
        ObjectNode o = StrictJson.object();
        jdbc.sql("select settings::text from workflow.view_preference where owner = :o").param("o", owner)
                .query(String.class).optional()
                .ifPresentOrElse(s -> o.set("settings", StrictJson.MAPPER.readTree(s)), () -> o.putNull("settings"));
        return json(o);
    }

    @Transactional
    @PutMapping(path = "/api/v1/preferences/view", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> put(@RequestBody String body, Authentication auth) {
        String owner = owner(auth);
        ObjectNode settings = canonical(StrictJson.parseObject(body).allow(Set.of("settings")).object("settings"));
        jdbc.sql("""
                insert into workflow.view_preference (owner, settings, updated_at) values (:o, cast(:s as jsonb), :at)
                on conflict (owner) do update set settings = excluded.settings, updated_at = excluded.updated_at""")
                .param("o", owner).param("s", StrictJson.write(settings)).param("at", Timestamp.from(clock.instant())).update();
        ObjectNode o = StrictJson.object();
        o.set("settings", settings);
        return json(o);
    }

    /** „Ansicht zurücksetzen“: Das Konto hat danach wieder keine eigene Ansicht. */
    @Transactional
    @DeleteMapping("/api/v1/preferences/view")
    ResponseEntity<Void> delete(Authentication auth) {
        jdbc.sql("delete from workflow.view_preference where owner = :o").param("o", owner(auth)).update();
        return ResponseEntity.noContent().build();
    }

    static ObjectNode canonical(Obj o) {
        o.allow(KEYS);
        ObjectNode out = StrictJson.object();
        if (o.has("columns")) {
            ArrayNode columns = out.putArray("columns");
            Set<String> seen = new HashSet<>();
            for (String c : o.list("columns", ViewPreferenceController::text)) {
                require(QueryDefinition.COLUMNS.containsKey(c) && seen.add(c), "$.settings.columns", "Unbekannte oder doppelte Spalte");
                columns.add(c);
            }
            require(!columns.isEmpty(), "$.settings.columns", "Mindestens eine Spalte");
        }
        for (String flag : FLAGS) {
            if (o.has(flag)) {
                out.put(flag, o.bool(flag));
            }
        }
        if (o.has("previewPosition")) {
            String p = o.string("previewPosition");
            require(p.equals("bottom") || p.equals("right"), "$.settings.previewPosition", "unten oder rechts erwartet");
            out.put("previewPosition", p);
        }
        if (o.has("previewSize")) {
            int size = o.integer("previewSize");
            require(size >= 25 && size <= 75, "$.settings.previewSize", "25 bis 75 erwartet");
            out.put("previewSize", size);
        }
        if (o.has("density")) {
            String d = o.string("density");
            require(Set.of("normal", "compact", "comfortable").contains(d), "$.settings.density", "Unbekannte Dichte");
            out.put("density", d);
        }
        if (o.has("sort")) {
            Obj sort = o.object("sort").allow(Set.of("key", "asc"));
            String key = sort.string("key");
            require(QueryDefinition.COLUMNS.containsKey(key), "$.settings.sort", "Unbekannte Spalte");
            out.putObject("sort").put("key", key).put("asc", sort.optBool("asc", true));
        }
        return out;
    }

    private static String text(JsonNode n, String path) {
        require(n != null && n.isString(), path, "Text erwartet");
        return n.stringValue();
    }

    private static void require(boolean condition, String path, String message) {
        if (!condition) {
            throw new InvalidDocumentException(path, message);
        }
    }

    private static String owner(Authentication auth) {
        boolean reader = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + Roles.ASSESSOR)
                || a.getAuthority().equals("ROLE_" + Roles.APPROVER));
        if (!reader) {
            throw new WorkflowException(WorkflowException.Kind.NOT_FOUND, "Nicht gefunden");
        }
        return Actor.from(auth).id();
    }

    private static ResponseEntity<String> json(JsonNode node) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore())
                .body(StrictJson.write(node));
    }
}
