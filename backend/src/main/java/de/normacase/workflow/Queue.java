package de.normacase.workflow;

/**
 * workbench queues as in the former case explorer
 * clear outcome, data missing, cross check, technical clarification and document review, then release and done
 */
public enum Queue {
    REVIEW("review"),
    CLARIFICATION("clarification"),
    CONFLICT("conflict"),
    TECHNICAL("technical"),
    DOCUMENTS("documents"),
    APPROVAL("approval"),
    DONE("done");

    private final String id;

    Queue(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Queue fromId(String id) {
        for (Queue q : values()) {
            if (q.id.equals(id)) {
                return q;
            }
        }
        throw new IllegalArgumentException("Unbekannter Korb");
    }
}
