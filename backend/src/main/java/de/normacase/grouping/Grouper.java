package de.normacase.grouping;

import java.math.BigDecimal;
import java.util.List;

/**
 * groups a coding
 * the same coding and grouper version give the same result, an unknown coding is reported instead of guessed
 */
public interface Grouper {

    Info info();

    Grouping group(Coding coding);

    /** coding to group, order of secondary and procedure codes does not matter */
    record Coding(String mainDiagnosis, List<String> secondaryDiagnoses, List<String> procedures) {
        public Coding {
            secondaryDiagnoses = List.copyOf(secondaryDiagnoses);
            procedures = List.copyOf(procedures);
        }
    }

    /**
     * @param validationLevel {@code SYNTHETIC} for the stub, a real adapter reports its own level
     * @param available       {@code false} when no table or adapter is configured
     */
    record Info(String grouperId, String releaseId, String label, String validationLevel, String currency,
            boolean available) {
    }

    enum Status {
        GROUPED,
        /** the grouper does not know this coding */
        UNKNOWN,
        /** no grouper configured */
        UNAVAILABLE
    }

    /** {@code amount} is relative weight times base rate, rounded half up to cents */
    record Grouping(Status status, String drg, String label, BigDecimal relativeWeight, BigDecimal amount) {

        public static Grouping unknown() {
            return new Grouping(Status.UNKNOWN, null, null, null, null);
        }

        public static Grouping unavailable() {
            return new Grouping(Status.UNAVAILABLE, null, null, null, null);
        }
    }
}
