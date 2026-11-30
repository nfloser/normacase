package de.normacase.workflow;

import de.normacase.documents.StatementCheck;

/** Abschließen abgelehnt: die Stellungnahme hat noch blockierende Punkte. Trägt nur Codes, keinen Fallinhalt. */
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
