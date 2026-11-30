package de.normacase.workflow.web;

import de.normacase.common.Problems;
import de.normacase.documents.InvalidDocumentContentException;
import de.normacase.workflow.StatementIncompleteException;
import de.normacase.workflow.WorkflowException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class WorkflowExceptionHandler {

    @ExceptionHandler(WorkflowException.class)
    ProblemDetail workflow(WorkflowException e) {
        return switch (e.kind()) {
            case NOT_FOUND -> Problems.of(HttpStatus.NOT_FOUND, "not-found", "Nicht gefunden", "Vorgang nicht gefunden.");
            case CONFLICT -> Problems.of(HttpStatus.CONFLICT, "invalid-state", "Aktion nicht möglich", e.getMessage() + ".");
            case FOUR_EYES -> Problems.of(HttpStatus.CONFLICT, "four-eyes", "Vier-Augen-Prinzip",
                    "Wer bestätigt hat, darf nicht selbst freigeben.");
        };
    }

    /** Nennt die offenen Punkte als Codes; Stellungnahmen selbst erscheinen nie in der Fehlermeldung. */
    @ExceptionHandler(StatementIncompleteException.class)
    ProblemDetail statement(StatementIncompleteException e) {
        ProblemDetail problem = Problems.of(HttpStatus.CONFLICT, "statement-incomplete", "Stellungnahme unvollständig",
                "Noch " + e.check().blocking() + " offene Angabe(n).");
        problem.setProperty("issues", e.check().issues().stream().map(i -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("questionId", i.questionId());
            m.put("code", i.code().name());
            m.put("severity", i.severity().name());
            m.put("field", i.code().field() == null ? null : i.code().field().name());
            m.put("values", i.values());
            return m;
        }).toList());
        return problem;
    }

    @ExceptionHandler(InvalidDocumentContentException.class)
    ProblemDetail document(InvalidDocumentContentException e) {
        ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-document-content",
                "Dokument abgelehnt", e.getMessage() + ".");
        problem.setProperty("documentId", e.documentId());
        return problem;
    }
}
