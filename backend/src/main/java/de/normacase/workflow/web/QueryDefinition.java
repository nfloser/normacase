package de.normacase.workflow.web;

import de.normacase.common.InvalidDocumentException;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Inhalt einer gespeicherten Abfrage der Prüfwerkstatt: Arbeitsliste, Spalten, Sortierung, Filter je Spalte und
 * Bedingungen des Abfrage-Editors. Das ist ein Vertrag der Oberfläche, kein Fachinhalt; die Feldnamen entsprechen den
 * Spalten der Fallliste ({@code frontend/src/app/workbench/case-view.ts} und {@code query.ts}).
 *
 * <p>Gespeichert wird nur die geprüfte, normierte Form. Filter und Bedingungen auf Namensfelder werden abgelehnt,
 * nicht stillschweigend entfernt: Die Oberfläche lässt sie vorher weg, ein anderer Aufrufer soll den Fehler sehen.
 */
final class QueryDefinition {

    /** Spalten der Fallliste und ihre Art (für die passenden Operatoren). */
    static final Map<String, String> COLUMNS = columns();
    /** Felder, die Personennamen enthalten können; nie gespeichert. */
    static final Set<String> NAME_FIELDS = Set.of("subject");
    static final Map<String, List<String>> OPERATORS = Map.of(
            "text", List.of("contains", "is", "isNot"),
            "number", List.of("eq", "lt", "gt", "between"),
            "date", List.of("eq", "lt", "gt", "between", "next"));
    static final int MAX_CLAUSES = 20;
    static final int MAX_VALUE = 100;
    private static final Pattern QUEUE = Pattern.compile("[a-z][a-z0-9-]{0,31}(:[0-9a-f-]{36})?");

    private QueryDefinition() {
    }

    private static Map<String, String> columns() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String c : List.of("subject", "number", "status", "request", "orderType", "next", "result", "confirmedBy",
                "release", "system", "folder")) {
            m.put(c, "text");
        }
        m.put("received", "date");
        m.put("expires", "date");
        m.put("missing", "number");
        m.put("documents", "number");
        return Map.copyOf(m);
    }

    /** Prüft die Definition und gibt sie in normierter Form zurück. */
    static ObjectNode canonical(Obj o) {
        o.allow(Set.of("queue", "columns", "filters", "clauses", "sort"));
        ObjectNode out = StrictJson.object();
        String queue = o.string("queue");
        require(QUEUE.matcher(queue).matches(), "$.definition.queue", "Unbekannte Arbeitsliste");
        out.put("queue", queue);

        ArrayNode columns = out.putArray("columns");
        Set<String> seen = new HashSet<>();
        for (String c : o.list("columns", QueryDefinition::text)) {
            require(COLUMNS.containsKey(c) && seen.add(c), "$.definition.columns", "Unbekannte oder doppelte Spalte");
            columns.add(c);
        }
        require(!columns.isEmpty(), "$.definition.columns", "Mindestens eine Spalte");

        ObjectNode filters = out.putObject("filters");
        Obj f = o.optObject("filters");
        if (f != null) {
            for (String key : f.names()) {
                require(COLUMNS.containsKey(key), "$.definition.filters", "Unbekannte Spalte");
                require(!NAME_FIELDS.contains(key), "$.definition.filters", "Filter auf Namen werden nicht gespeichert");
                String value = f.string(key);
                require(value.length() <= MAX_VALUE, "$.definition.filters", "Wert zu lang");
                if (!value.isBlank()) {
                    filters.put(key, value);
                }
            }
        }

        ArrayNode clauses = out.putArray("clauses");
        List<Obj> raw = o.list("clauses", Obj::of);
        require(raw.size() <= MAX_CLAUSES, "$.definition.clauses", "Höchstens " + MAX_CLAUSES + " Bedingungen");
        for (int i = 0; i < raw.size(); i++) {
            String path = "$.definition.clauses[" + i + "]";
            Obj c = raw.get(i).allow(Set.of("join", "grouped", "field", "op", "value", "value2"));
            String field = c.string("field");
            String kind = "queue".equals(field) ? "text" : COLUMNS.get(field);
            require(kind != null, path, "Unbekanntes Feld");
            require(!NAME_FIELDS.contains(field), path, "Bedingungen auf Namen werden nicht gespeichert");
            String op = c.string("op");
            require(OPERATORS.get(kind).contains(op), path, "Operator passt nicht zum Feld");
            String join = c.optString("join") == null ? "and" : c.optString("join");
            require(join.equals("and") || join.equals("or"), path, "Und oder Oder erwartet");
            String value = c.optString("value") == null ? "" : c.optString("value");
            String value2 = c.optString("value2") == null ? "" : c.optString("value2");
            require(value.length() <= MAX_VALUE && value2.length() <= MAX_VALUE, path, "Wert zu lang");
            clauses.addObject().put("join", join).put("grouped", i > 0 && c.optBool("grouped", false))
                    .put("field", field).put("op", op).put("value", value).put("value2", value2);
        }

        Obj sort = o.object("sort").allow(Set.of("key", "asc"));
        String key = sort.string("key");
        require(COLUMNS.containsKey(key), "$.definition.sort", "Unbekannte Spalte");
        out.putObject("sort").put("key", key).put("asc", sort.optBool("asc", true));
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
}
