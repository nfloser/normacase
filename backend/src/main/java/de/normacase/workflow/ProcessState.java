package de.normacase.workflow;

/** processing state, separate from the assessment outcome */
public enum ProcessState {
    /** data missing, {@code INCOMPLETE} */
    IN_CLARIFICATION(Queue.CLARIFICATION),
    /** evidence contradicts itself, {@code HUMAN_REVIEW}, a human cross checks */
    IN_CONFLICT_REVIEW(Queue.CONFLICT),
    /** technical error before assessment like an unknown ruleset or input that does not fit, no assessment */
    TECHNICAL_CLARIFICATION(Queue.TECHNICAL),
    /** documents without a ruleset, review only and no decision */
    DOCUMENT_REVIEW(Queue.DOCUMENTS),
    IN_REVIEW(Queue.REVIEW),
    AWAITING_APPROVAL(Queue.APPROVAL),
    DISPATCHED(Queue.DONE),
    CLOSED(Queue.DONE);

    private final Queue queue;

    ProcessState(Queue queue) {
        this.queue = queue;
    }

    public Queue queue() {
        return queue;
    }
}
