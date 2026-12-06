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
 * completeness of the statement, checks form and consistency with the dossier only
 * every question needs a result, a statement and evidence where the profile asks for it, and the result must fit the
 * documents
 * what is clinically right is up to the assessor, no text is evaluated
 *
 * <p>the same input gives the same issues in the same order
 * questions in order of the order, per question result, statement, evidence, then issues for the whole process
 */
public final class StatementCheck {

    public enum Severity {
        /** blocks completion */
        BLOCKING,
        /** shown but blocks nothing */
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

    /** input field an issue jumps to, {@code null} for issues of the whole process */
    public enum Field {
        FINDING, STATEMENT, EVIDENCE
    }

    /**
     * @param questionId question or {@code null} for the whole process
     * @param values     technical values like document classes or document IDs, no free text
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
     * state of the coding comparison as far as the check needs it
     * {@code assessorGroupable} is only {@code false} when a grouper is connected and does not know the MD coding
     * {@code outsideScope} lists changed coding parts no question asks about, see {@link CodingScope#outside}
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

    /** @param triage dossier view for the same order with missing classes per question, period and duplicates */
    /** @param coding state of the coding comparison or {@code null} when the order has no coding */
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
