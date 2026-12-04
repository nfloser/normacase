package de.normacase.documents;

import de.normacase.documents.DocumentStore.Answer;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.Evidence;
import de.normacase.documents.DocumentStore.Question;
import de.normacase.documents.DossierTriage.Level;
import de.normacase.documents.DossierTriage.QuestionStatus;
import de.normacase.documents.DossierTriage.RequestState;
import de.normacase.knowledge.DossierProfile;
import de.normacase.knowledge.DossierProfile.Finding;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Vollständigkeit der Stellungnahme. Prüft nur Form und Stimmigkeit mit der Akte: ob jede Frage ein Ergebnis, eine
 * Stellungnahme und, wo das Profil es verlangt, einen Beleg hat, und ob das gewählte Ergebnis zum Stand der
 * Unterlagen passt. Was fachlich zutrifft, entscheidet der Gutachter; die Prüfung wertet keinen Text aus.
 *
 * <p>Gleiche Eingaben ergeben dieselben Punkte in derselben Reihenfolge: erst die Fragen in Auftragsreihenfolge, je
 * Frage Ergebnis, Stellungnahme, Belege; danach Punkte zum ganzen Vorgang.
 */
public final class StatementCheck {

    public enum Severity {
        /** Verhindert das Abschließen. */
        BLOCKING,
        /** Wird angezeigt, verhindert aber nichts. */
        HINT
    }

    public enum Code {
        FINDING_MISSING(Severity.BLOCKING, Field.FINDING),
        FINDING_UNKNOWN(Severity.BLOCKING, Field.FINDING),
        FINDING_NEEDS_MISSING_DOCUMENTS(Severity.BLOCKING, Field.FINDING),
        STATEMENT_MISSING(Severity.BLOCKING, Field.STATEMENT),
        EVIDENCE_MISSING(Severity.BLOCKING, Field.EVIDENCE),
        DOCUMENTS_MISSING_FOR_QUESTION(Severity.HINT, Field.FINDING),
        EVIDENCE_OUTSIDE_PERIOD(Severity.HINT, Field.EVIDENCE),
        EVIDENCE_DUPLICATE(Severity.HINT, Field.EVIDENCE),
        REQUESTED_DOCUMENTS_MISSING(Severity.HINT, null),
        CODING_CHANGED_BUT_AGREED(Severity.HINT, Field.FINDING),
        CODING_UNCHANGED_BUT_DISAGREED(Severity.HINT, Field.FINDING),
        CODING_NOT_GROUPABLE(Severity.HINT, null),
        CODING_CHANGED_OUTSIDE_SCOPE(Severity.HINT, null),
        PROFILE_WITHOUT_FINDINGS(Severity.BLOCKING, null),
        ORDER_WITHOUT_QUESTIONS(Severity.BLOCKING, null);

        private final Severity severity;
        private final Field field;

        Code(Severity severity, Field field) {
            this.severity = severity;
            this.field = field;
        }

        public Severity severity() {
            return severity;
        }

        public Field field() {
            return field;
        }
    }

    /** Eingabefeld, zu dem ein Punkt springt; {@code null} bei Punkten zum ganzen Vorgang. */
    public enum Field {
        FINDING, STATEMENT, EVIDENCE
    }

    /**
     * @param questionId Frage oder {@code null} für den ganzen Vorgang
     * @param values     technische Werte zum Punkt (Dokumentklassen, Dokument-IDs), keine Freitexte
     */
    public record Issue(String questionId, Code code, List<String> values) {
        public Issue {
            values = List.copyOf(values);
        }

        public Severity severity() {
            return code.severity();
        }
    }

    public record Result(boolean complete, List<Issue> issues) {
        public Result {
            issues = List.copyOf(issues);
        }

        public long blocking() {
            return issues.stream().filter(i -> i.severity() == Severity.BLOCKING).count();
        }
    }

    private StatementCheck() {
    }

    /**
     * Stand des Kodiervergleichs, soweit die Prüfung ihn braucht. {@code assessorGroupable} ist nur {@code false}, wenn
     * ein Grouper angebunden ist und die Kodierung des MD nicht kennt. {@code outsideScope}: geänderte Bereiche der
     * Kodierung, nach denen keine Frage fragt ({@link CodingScope#outside}).
     */
    public record CodingState(int changes, boolean assessorGroupable, List<CodingChange.Target> outsideScope) {
        public CodingState {
            outsideScope = outsideScope == null ? List.of() : List.copyOf(outsideScope);
        }

        public CodingState(int changes, boolean assessorGroupable) {
            this(changes, assessorGroupable, List.of());
        }
    }

    public static Result check(DossierOrder order, DossierProfile profile, DossierTriage.Result triage, List<Answer> answers) {
        return check(order, profile, triage, answers, null);
    }

    /**
     * @param triage Ergebnis der Aktensichtung für denselben Auftrag (fehlende Klassen je Frage, Zeitraum, Dubletten)
     */
    /** @param coding Stand des Kodiervergleichs oder {@code null}, wenn der Auftrag keine Kodierung enthält */
    public static Result check(DossierOrder order, DossierProfile profile, DossierTriage.Result triage, List<Answer> answers,
            CodingState coding) {
        List<Issue> issues = new ArrayList<>();
        if (profile == null || profile.findings().isEmpty()) {
            issues.add(new Issue(null, Code.PROFILE_WITHOUT_FINDINGS, List.of()));
            return new Result(false, issues);
        }
        if (order.questions().isEmpty()) {
            issues.add(new Issue(null, Code.ORDER_WITHOUT_QUESTIONS, List.of()));
            return new Result(false, issues);
        }
        Map<String, Answer> byQuestion = new HashMap<>();
        answers.forEach(a -> byQuestion.put(a.questionId(), a));
        Map<String, QuestionStatus> status = new HashMap<>();
        triage.questions().forEach(s -> status.put(s.questionId(), s));
        Map<String, Level> levels = new HashMap<>();
        triage.entries().forEach(e -> levels.put(e.documentId(), e.level()));

        for (Question q : order.questions()) {
            Answer a = byQuestion.get(q.id());
            List<String> missingClasses = Optional.ofNullable(status.get(q.id())).map(QuestionStatus::missingClasses)
                    .orElse(List.of());
            Finding finding = a == null || a.finding() == null ? null : profile.finding(a.finding()).orElse(null);
            if (a == null || a.finding() == null) {
                issues.add(new Issue(q.id(), Code.FINDING_MISSING, List.of()));
            } else if (finding == null) {
                issues.add(new Issue(q.id(), Code.FINDING_UNKNOWN, List.of(a.finding())));
            } else if (finding.onlyWhenDocumentsMissing() && missingClasses.isEmpty()) {
                issues.add(new Issue(q.id(), Code.FINDING_NEEDS_MISSING_DOCUMENTS, List.of()));
            } else if (!finding.onlyWhenDocumentsMissing() && !missingClasses.isEmpty()) {
                issues.add(new Issue(q.id(), Code.DOCUMENTS_MISSING_FOR_QUESTION, missingClasses));
            }
            if (a == null || a.statement().isBlank()) {
                issues.add(new Issue(q.id(), Code.STATEMENT_MISSING, List.of()));
            }
            List<Evidence> evidence = a == null ? List.of() : a.evidence();
            if (finding != null && finding.requiresEvidence() && evidence.isEmpty()) {
                issues.add(new Issue(q.id(), Code.EVIDENCE_MISSING, List.of()));
            }
            Set<String> outside = new LinkedHashSet<>();
            Set<String> duplicate = new LinkedHashSet<>();
            for (Evidence e : evidence) {
                Level level = levels.get(e.documentId());
                if (level == Level.OUTSIDE_PERIOD) {
                    outside.add(e.documentId());
                } else if (level == Level.DUPLICATE) {
                    duplicate.add(e.documentId());
                }
            }
            if (!outside.isEmpty()) {
                issues.add(new Issue(q.id(), Code.EVIDENCE_OUTSIDE_PERIOD, List.copyOf(outside)));
            }
            if (!duplicate.isEmpty()) {
                issues.add(new Issue(q.id(), Code.EVIDENCE_DUPLICATE, List.copyOf(duplicate)));
            }
            boolean codingTopic = profile.topic(q.topic()).map(DossierProfile.Topic::coding).orElse(false);
            if (coding != null && codingTopic && finding != null) {
                if (finding.agreesWithHospital() && coding.changes() > 0) {
                    issues.add(new Issue(q.id(), Code.CODING_CHANGED_BUT_AGREED, List.of(String.valueOf(coding.changes()))));
                } else if (!finding.agreesWithHospital() && !finding.onlyWhenDocumentsMissing() && coding.changes() == 0) {
                    issues.add(new Issue(q.id(), Code.CODING_UNCHANGED_BUT_DISAGREED, List.of()));
                }
            }
        }
        if (coding != null && !coding.outsideScope().isEmpty()) {
            issues.add(new Issue(null, Code.CODING_CHANGED_OUTSIDE_SCOPE,
                    coding.outsideScope().stream().map(Enum::name).toList()));
        }
                if (coding != null && !coding.assessorGroupable()) {
            issues.add(new Issue(null, Code.CODING_NOT_GROUPABLE, List.of()));
        }
        List<String> missingRequests = triage.requests().stream().filter(r -> r.state() == RequestState.MISSING)
                .map(DossierTriage.RequestStatus::documentClass).toList();
        if (!missingRequests.isEmpty()) {
            issues.add(new Issue(null, Code.REQUESTED_DOCUMENTS_MISSING, missingRequests));
        }
        boolean complete = issues.stream().noneMatch(i -> i.severity() == Severity.BLOCKING);
        return new Result(complete, issues);
    }
}
