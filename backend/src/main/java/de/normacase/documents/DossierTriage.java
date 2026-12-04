package de.normacase.documents;

import de.normacase.documents.DocumentStore.DocumentInfo;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.Question;
import de.normacase.documents.DocumentStore.RequestedDocument;
import de.normacase.knowledge.DossierProfile;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aktensichtung: ordnet die Dokumente eines Vorgangs nach dem Auftrag, ohne ihren Inhalt auszuwerten. Grundlage sind
 * nur Dokumentklasse, Ausstellungsdatum, Eingangszeitpunkt und Prüfsumme. Gleiche Eingaben ergeben immer dieselbe
 * Reihenfolge; die Uhrzeit des Aufrufs spielt keine Rolle.
 *
 * <p>Fast gleiche Dokumente (andere Fassung, erneuter Scan) erkennt die Sichtung noch nicht. Ein Bild-Hash der Seite
 * trennt Textseiten gleichen Layouts nicht zuverlässig; dafür braucht es den Text der Seite (siehe docs/02).
 */
public final class DossierTriage {

    public enum Level {
        /** Klasse gehört zu einem Prüfgegenstand des Auftrags und liegt nicht außerhalb des Zeitraums. */
        QUESTION,
        /** Zum Vorgang: im Zeitraum oder mit Klasse, aber ohne Bezug zu einer Frage. */
        CASE,
        /** Ausstellungsdatum vor oder nach dem Bezugszeitraum. */
        OUTSIDE_PERIOD,
        /** Weder Klasse noch Datum bekannt. */
        UNASSIGNED,
        /** Inhalt identisch mit einem anderen Dokument (gleiche Prüfsumme). */
        DUPLICATE
    }

    public enum ReasonKind {
        QUESTION, DOCUMENT_CLASS, IN_PERIOD, BEFORE_PERIOD, AFTER_PERIOD, NO_DATE, NO_CLASS, SAME_CONTENT,
        /** Text fast gleich wie ein früheres Dokument derselben Klasse; die Einordnung bleibt unverändert. */
        SIMILAR_CONTENT,
        /** Lag laut Fachsystem schon im Vorauftrag vor; Wert ist dessen Kennung. Die Einordnung bleibt unverändert. */
        PREVIOUS_ORDER
    }

    public record Reason(ReasonKind kind, String value) {
    }

    /** {@code similarTo}: früheres Dokument mit fast gleichem Text; nur ein Hinweis, die Stufe bleibt. */
    public record Entry(String documentId, Level level, List<Reason> reasons, String duplicateOf, String similarTo) {
        public Entry {
            reasons = List.copyOf(reasons);
        }

        public Entry(String documentId, Level level, List<Reason> reasons, String duplicateOf) {
            this(documentId, level, reasons, duplicateOf, null);
        }
    }

    public enum RequestState {
        RECEIVED, LATE, MISSING
    }

    public record RequestStatus(String documentClass, LocalDate requestedOn, LocalDate dueOn, RequestState state,
            String documentId, LocalDate receivedOn) {
    }

    public record QuestionStatus(String questionId, String topic, List<String> documentClasses, List<String> missingClasses) {
        public QuestionStatus {
            documentClasses = List.copyOf(documentClasses);
            missingClasses = List.copyOf(missingClasses);
        }
    }

    public record Result(List<Entry> entries, Map<Level, Integer> counts, List<RequestStatus> requests,
            List<QuestionStatus> questions) {
        public Result {
            entries = List.copyOf(entries);
            counts = Map.copyOf(counts);
            requests = List.copyOf(requests);
            questions = List.copyOf(questions);
        }
    }

    private static final Comparator<DocumentInfo> CHRONOLOGICAL = Comparator
            .comparing(DocumentInfo::issuedOn, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(DocumentInfo::receivedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(DocumentInfo::id);

    private DossierTriage() {
    }

    /**
     * @param order   Auftrag; ohne Auftrag gibt es keine Fragen und keinen Zeitraum
     * @param profile Aktenprofil des Auftrags; ohne Profil zählt keine Klasse als fragebezogen
     * @param zone    Zeitzone, in der ein Eingang als Kalendertag gilt (für Fristen)
     */
    public static Result triage(List<DocumentInfo> documents, DossierOrder order,
            DossierProfile profile, ZoneId zone) {
        return triage(documents, order, profile, zone, Map.of());
    }

    /**
     * Wie oben, dazu fast gleiche Dokumente aus den Wort-Dreiergruppen ({@link DocumentStore#textShingles}); ohne sie
     * bleibt {@code similarTo} leer.
     */
    public static Result triage(List<DocumentInfo> documents, DossierOrder order,
            DossierProfile profile, ZoneId zone, Map<String, int[]> shingles) {
        List<DocumentInfo> sorted = documents.stream().sorted(CHRONOLOGICAL).toList();
        List<Question> questions = order == null ? List.of() : order.questions();
        LocalDate from = order == null ? null : order.periodFrom();
        LocalDate to = order == null ? null : order.periodTo();

        Map<String, List<String>> questionsByClass = new HashMap<>();
        for (Question q : questions) {
            for (String code : topicClasses(profile, q.topic())) {
                questionsByClass.computeIfAbsent(code, k -> new ArrayList<>()).add(q.id());
            }
        }

        Map<String, String> duplicateOf = new HashMap<>();
        Map<String, String> firstBySha = new HashMap<>();
        for (DocumentInfo d : sorted) {
            String first = firstBySha.putIfAbsent(d.sha256(), d.id());
            if (first != null) {
                duplicateOf.put(d.id(), first);
            }
        }

        Map<String, String> similarTo = similar(sorted, duplicateOf, shingles);
        DocumentStore.PreviousOrder previous = order == null ? null : order.previousOrder();
        Set<String> fromPrevious = previous == null ? Set.of() : Set.copyOf(previous.documentIds());

        List<Entry> entries = new ArrayList<>();
        for (DocumentInfo d : sorted) {
            List<Reason> reasons = new ArrayList<>();
            String dup = duplicateOf.get(d.id());
            Level level;
            if (dup != null) {
                level = Level.DUPLICATE;
                reasons.add(new Reason(ReasonKind.SAME_CONTENT, dup));
            } else {
                ReasonKind period = period(d.issuedOn(), from, to);
                List<String> matching = d.documentClass() == null ? List.of() : questionsByClass.getOrDefault(d.documentClass(), List.of());
                boolean outside = period == ReasonKind.BEFORE_PERIOD || period == ReasonKind.AFTER_PERIOD;
                if (!matching.isEmpty() && !outside) {
                    level = Level.QUESTION;
                    matching.forEach(q -> reasons.add(new Reason(ReasonKind.QUESTION, q)));
                } else if (outside) {
                    level = Level.OUTSIDE_PERIOD;
                } else if (d.documentClass() == null && d.issuedOn() == null) {
                    level = Level.UNASSIGNED;
                } else {
                    level = Level.CASE;
                }
                reasons.add(d.documentClass() == null ? new Reason(ReasonKind.NO_CLASS, null)
                        : new Reason(ReasonKind.DOCUMENT_CLASS, d.documentClass()));
                if (period != null) {
                    reasons.add(new Reason(period, d.issuedOn() == null ? null : d.issuedOn().toString()));
                }
                if (similarTo.containsKey(d.id())) {
                    reasons.add(new Reason(ReasonKind.SIMILAR_CONTENT, similarTo.get(d.id())));
                }
            }
            if (fromPrevious.contains(d.id())) {
                reasons.add(new Reason(ReasonKind.PREVIOUS_ORDER, previous.reference()));
            }
            entries.add(new Entry(d.id(), level, reasons, dup, similarTo.get(d.id())));
        }
        entries.sort(Comparator.comparing(Entry::level));

        Map<Level, Integer> counts = new EnumMap<>(Level.class);
        for (Level l : Level.values()) {
            counts.put(l, 0);
        }
        entries.forEach(e -> counts.merge(e.level(), 1, Integer::sum));

        // Eine angeforderte Unterlage gilt nur als eingegangen, wenn sie nicht außerhalb des Zeitraums liegt; ein
        // Entlassungsbericht eines früheren Aufenthalts erfüllt die Anforderung nicht.
        Set<String> outsidePeriod = new java.util.HashSet<>();
        entries.stream().filter(e -> e.level() == Level.OUTSIDE_PERIOD).forEach(e -> outsidePeriod.add(e.documentId()));
        Map<String, DocumentInfo> firstByClass = new LinkedHashMap<>();
        for (DocumentInfo d : sorted.stream().filter(d -> !duplicateOf.containsKey(d.id()) && !outsidePeriod.contains(d.id()))
                .sorted(Comparator
                .comparing(DocumentInfo::receivedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DocumentInfo::id)).toList()) {
            if (d.documentClass() != null) {
                firstByClass.putIfAbsent(d.documentClass(), d);
            }
        }

        List<RequestStatus> requests = new ArrayList<>();
        List<RequestedDocument> requested = order == null ? List.of() : order.requestedDocuments();
        for (RequestedDocument r : requested) {
            DocumentInfo received = firstByClass.get(r.documentClass());
            LocalDate receivedOn = received == null || received.receivedAt() == null ? null
                    : received.receivedAt().atZone(zone).toLocalDate();
            RequestState state = received == null ? RequestState.MISSING
                    : r.dueOn() != null && receivedOn != null && receivedOn.isAfter(r.dueOn()) ? RequestState.LATE
                    : RequestState.RECEIVED;
            requests.add(new RequestStatus(r.documentClass(), r.requestedOn(), r.dueOn(), state,
                    received == null ? null : received.id(), receivedOn));
        }

        List<QuestionStatus> questionStatus = new ArrayList<>();
        for (Question q : questions) {
            List<String> classes = topicClasses(profile, q.topic());
            List<String> missing = classes.stream().filter(c -> !firstByClass.containsKey(c)).toList();
            questionStatus.add(new QuestionStatus(q.id(), q.topic(), classes, missing));
        }
        return new Result(entries, counts, requests, questionStatus);
    }

    /** Fast gleiche Dokumente nach {@link TextFingerprint}; exakte Dubletten sind schon zugeordnet und zählen nicht mit. */
    private static Map<String, String> similar(List<DocumentInfo> chronological, Map<String, String> duplicateOf,
            Map<String, int[]> shingles) {
        if (shingles.isEmpty()) {
            return Map.of();
        }
        List<TextFingerprint.Doc> docs = chronological.stream().filter(d -> !duplicateOf.containsKey(d.id()))
                .map(d -> new TextFingerprint.Doc(d.id(), d.documentClass(), shingles.get(d.id()))).toList();
        return TextFingerprint.similar(docs);
    }

    private static List<String> topicClasses(DossierProfile profile, String topic) {
        if (profile == null) {
            return List.of();
        }
        return profile.topic(topic).map(DossierProfile.Topic::documentClasses).orElse(List.of());
    }

    private static ReasonKind period(LocalDate issued, LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return issued == null ? ReasonKind.NO_DATE : null;
        }
        if (issued == null) {
            return ReasonKind.NO_DATE;
        }
        if (from != null && issued.isBefore(from)) {
            return ReasonKind.BEFORE_PERIOD;
        }
        if (to != null && issued.isAfter(to)) {
            return ReasonKind.AFTER_PERIOD;
        }
        return ReasonKind.IN_PERIOD;
    }
}
