package de.normacase.knowledge;

import de.normacase.common.InvalidDocumentException;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Aktenprofil ({@code dossier-profile.json}): Dokumentklassen, welche Klassen je Prüfgegenstand zuerst gesichtet
 * werden, welche Ergebnisse der Gutachter je Frage wählen kann und welche Auftragsarten es gibt. Kein Regelwerk; es
 * ordnet die Akte und beschreibt die Form der Stellungnahme, bewertet aber nichts.
 */
public record DossierProfile(String profileId, String releaseId, String label, String validationLevel,
        String reviewState, List<Source> sources, List<DocumentClass> documentClasses, List<Topic> topics,
        List<Finding> findings, List<OrderType> orderTypes) {

    public static final Pattern CLASS_CODE = Pattern.compile("[A-Z]{2}[0-9]{6}");
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9.-]{0,63}");
    private static final Pattern TOPIC_ID = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    private static final Set<String> LEVELS = Set.of("SYNTHETIC", "PUBLIC_REFERENCE", "DOMAIN_APPROVED");
    private static final Set<String> REVIEW = Set.of("NEEDS_DOMAIN_REVIEW", "IN_REVIEW", "APPROVED");

    public DossierProfile {
        sources = List.copyOf(sources);
        documentClasses = List.copyOf(documentClasses);
        topics = List.copyOf(topics);
        findings = findings == null ? List.of() : List.copyOf(findings);
        orderTypes = orderTypes == null ? List.of() : List.copyOf(orderTypes);
    }

    public DossierProfile(String profileId, String releaseId, String label, String validationLevel, String reviewState,
            List<Source> sources, List<DocumentClass> documentClasses, List<Topic> topics, List<Finding> findings) {
        this(profileId, releaseId, label, validationLevel, reviewState, sources, documentClasses, topics, findings, List.of());
    }

    public DossierProfile(String profileId, String releaseId, String label, String validationLevel, String reviewState,
            List<Source> sources, List<DocumentClass> documentClasses, List<Topic> topics) {
        this(profileId, releaseId, label, validationLevel, reviewState, sources, documentClasses, topics, List.of(), List.of());
    }

    public record Source(String id, String authority, String title, String version, String sourceLocation,
            LocalDate retrievedAt) {
    }

    public record DocumentClass(String code, String label, String sourceId) {
    }

    /** {@code coding}: Der Prüfgegenstand betrifft die Kodierung; Antworten werden mit dem Kodiervergleich abgeglichen. */
    public record Topic(String id, String label, String sourceId, List<String> documentClasses, boolean coding) {
        public Topic {
            documentClasses = List.copyOf(documentClasses);
        }

        public Topic(String id, String label, String sourceId, List<String> documentClasses) {
            this(id, label, sourceId, documentClasses, false);
        }
    }

    /**
     * Ergebnis, das der Gutachter je Frage wählt. {@code requiresEvidence}: ohne Beleg aus der Akte nicht abschließbar.
     * {@code onlyWhenDocumentsMissing}: nur wählbar, wenn für den Prüfgegenstand der Frage Unterlagen fehlen.
     * {@code agreesWithHospital}: Das Ergebnis stimmt den Angaben des Krankenhauses zu.
     */
    public record Finding(String id, String label, String sourceId, boolean requiresEvidence,
            boolean onlyWhenDocumentsMissing, boolean agreesWithHospital) {

        public Finding(String id, String label, String sourceId, boolean requiresEvidence, boolean onlyWhenDocumentsMissing) {
            this(id, label, sourceId, requiresEvidence, onlyWhenDocumentsMissing, false);
        }
    }

    /**
     * Auftragsart. {@code followUp}: Der Auftrag folgt auf einen Vorauftrag; das Fachsystem nennt ihn und welche
     * Unterlagen schon dort vorlagen.
     */
    public record OrderType(String id, String label, String sourceId, boolean followUp) {
    }

    public Optional<OrderType> orderType(String id) {
        return orderTypes.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    public Optional<Finding> finding(String id) {
        return findings.stream().filter(f -> f.id().equals(id)).findFirst();
    }

    public Optional<Topic> topic(String id) {
        return topics.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    public Map<String, String> classLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        documentClasses.forEach(c -> labels.put(c.code(), c.label()));
        return labels;
    }

    /** Liest ein Profil strikt und prüft die inneren Verweise. */
    public static DossierProfile read(String json) {
        Obj root = StrictJson.parseObject(json).allow(Set.of("formatVersion", "profileId", "releaseId", "label",
                "validationLevel", "reviewState", "sources", "documentClasses", "topics", "findings", "orderTypes"));
        if (root.integer("formatVersion") != 1) {
            throw new InvalidDocumentException("$.formatVersion", "Nur Format 1 wird unterstützt");
        }
        DossierProfile profile = new DossierProfile(root.string("profileId"), root.string("releaseId"),
                root.string("label"), root.string("validationLevel"), root.string("reviewState"),
                root.list("sources", (n, p) -> {
                    Obj o = Obj.of(n, p).allow(Set.of("id", "authority", "title", "version", "sourceLocation", "retrievedAt"));
                    return new Source(o.string("id"), o.string("authority"), o.string("title"), o.optString("version"),
                            o.optString("sourceLocation"), o.optDate("retrievedAt"));
                }),
                root.list("documentClasses", (n, p) -> {
                    Obj o = Obj.of(n, p).allow(Set.of("code", "label", "sourceId"));
                    return new DocumentClass(o.string("code"), o.string("label"), o.string("sourceId"));
                }),
                root.list("topics", (n, p) -> {
                    Obj o = Obj.of(n, p).allow(Set.of("id", "label", "sourceId", "documentClasses", "coding"));
                    return new Topic(o.string("id"), o.string("label"), o.string("sourceId"),
                            o.list("documentClasses", (c, cp) -> {
                                if (c == null || !c.isString()) {
                                    throw new InvalidDocumentException(cp, "Text erwartet");
                                }
                                return c.stringValue();
                            }), o.optBool("coding", false));
                }),
                root.list("findings", (n, p) -> {
                    Obj o = Obj.of(n, p).allow(Set.of("id", "label", "sourceId", "requiresEvidence",
                            "onlyWhenDocumentsMissing", "agreesWithHospital"));
                    return new Finding(o.string("id"), o.string("label"), o.string("sourceId"),
                            o.bool("requiresEvidence"), o.bool("onlyWhenDocumentsMissing"), o.optBool("agreesWithHospital", false));
                }),
                root.list("orderTypes", (n, p) -> {
                    Obj o = Obj.of(n, p).allow(Set.of("id", "label", "sourceId", "followUp"));
                    return new OrderType(o.string("id"), o.string("label"), o.string("sourceId"), o.optBool("followUp", false));
                }));
        profile.validate();
        return profile;
    }

    private void validate() {
        require(ID.matcher(profileId).matches() && profileId.length() <= 64, "$.profileId", "Ungültige Profil-ID");
        require(ID.matcher(releaseId).matches(), "$.releaseId", "Ungültige Release-ID");
        require(!label.isBlank() && label.length() <= 120, "$.label", "Bezeichnung fehlt oder ist zu lang");
        require(LEVELS.contains(validationLevel), "$.validationLevel", "Unbekannte Validierungsstufe");
        require(REVIEW.contains(reviewState), "$.reviewState", "Unbekannter Prüfstand");
        require(!"PUBLIC_REFERENCE".equals(validationLevel) || !"APPROVED".equals(reviewState), "$.reviewState",
                "Öffentliche Referenzen sind nicht fachlich freigegeben");
        Set<String> sourceIds = new HashSet<>();
        sources.forEach(s -> require(sourceIds.add(s.id()), "$.sources", "Quelle doppelt: " + s.id()));
        Set<String> codes = new HashSet<>();
        for (DocumentClass c : documentClasses) {
            require(CLASS_CODE.matcher(c.code()).matches(), "$.documentClasses", "Ungültiger Klassencode: " + c.code());
            require(codes.add(c.code()), "$.documentClasses", "Klasse doppelt: " + c.code());
            require(sourceIds.contains(c.sourceId()), "$.documentClasses", "Unbekannte Quelle: " + c.sourceId());
            require(!c.label().isBlank(), "$.documentClasses", "Bezeichnung fehlt: " + c.code());
        }
        Set<String> topicIds = new HashSet<>();
        for (Topic t : topics) {
            require(TOPIC_ID.matcher(t.id()).matches(), "$.topics", "Ungültiger Prüfgegenstand: " + t.id());
            require(topicIds.add(t.id()), "$.topics", "Prüfgegenstand doppelt: " + t.id());
            require(sourceIds.contains(t.sourceId()), "$.topics", "Unbekannte Quelle: " + t.sourceId());
            require(!t.documentClasses().isEmpty(), "$.topics", "Keine Dokumentklassen: " + t.id());
            for (String code : t.documentClasses()) {
                require(codes.contains(code), "$.topics", "Unbekannte Dokumentklasse " + code + " in " + t.id());
            }
        }
        Set<String> findingIds = new HashSet<>();
        for (Finding f : findings) {
            require(TOPIC_ID.matcher(f.id()).matches(), "$.findings", "Ungültige Ergebnis-ID: " + f.id());
            require(findingIds.add(f.id()), "$.findings", "Ergebnis doppelt: " + f.id());
            require(sourceIds.contains(f.sourceId()), "$.findings", "Unbekannte Quelle: " + f.sourceId());
            require(!f.label().isBlank() && f.label().length() <= 120, "$.findings", "Bezeichnung fehlt: " + f.id());
            require(!(f.requiresEvidence() && f.onlyWhenDocumentsMissing()), "$.findings",
                    "Beleg verlangt und fehlende Unterlagen schließen sich aus: " + f.id());
            require(!(f.agreesWithHospital() && f.onlyWhenDocumentsMissing()), "$.findings",
                    "Zustimmung und fehlende Unterlagen schließen sich aus: " + f.id());
        }
        validateOrderTypes(sourceIds);
    }

    private void validateOrderTypes(Set<String> sourceIds) {
        Set<String> ids = new HashSet<>();
        for (OrderType t : orderTypes) {
            require(TOPIC_ID.matcher(t.id()).matches(), "$.orderTypes", "Ungültige Auftragsart: " + t.id());
            require(ids.add(t.id()), "$.orderTypes", "Auftragsart doppelt: " + t.id());
            require(sourceIds.contains(t.sourceId()), "$.orderTypes", "Unbekannte Quelle: " + t.sourceId());
            require(!t.label().isBlank() && t.label().length() <= 120, "$.orderTypes", "Bezeichnung fehlt: " + t.id());
        }
    }

    private static void require(boolean condition, String path, String message) {
        if (!condition) {
            throw new InvalidDocumentException(path, message);
        }
    }
}
