package de.normacase.outbound;

import java.util.UUID;

/** host system took over the result, normacase may delete the case content from now on */
public record OutboundAcknowledged(UUID messageId, UUID processId, String acknowledgedBy) {
}
