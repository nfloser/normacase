package de.normacase.workflow;

import de.normacase.documents.StatementCheck;

/** completion rejected because the statement still has blocking issues, carries codes only and no case content */
public class StatementIncompleteException extends RuntimeException {

    private final transient StatementCheck.Result check;

    public StatementIncompleteException(StatementCheck.Result check) {
        super("Stellungnahme unvollständig");
        this.check = check;
    }

    public StatementCheck.Result check() {
        return check;
    }
}
