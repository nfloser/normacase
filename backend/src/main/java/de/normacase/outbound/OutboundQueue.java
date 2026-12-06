package de.normacase.outbound;

import de.normacase.assessment.ExternalReference;
import java.util.UUID;
import tools.jackson.databind.node.ObjectNode;

/** provides released results for pickup by the host system */
public interface OutboundQueue {

    UUID enqueue(UUID processId, String recipient, ExternalReference reference, ObjectNode payload);

    /** drops content of a process not yet picked up, for example when the retention ends */
    void discard(UUID processId);
}
