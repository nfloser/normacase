package de.normacase.grouping;

import java.math.BigDecimal;
import java.util.List;

/**
 * Gruppiert eine Kodierung. Gleiche Kodierung und gleicher Stand des Groupers ergeben dasselbe Ergebnis; kennt der
 * Grouper eine Kodierung nicht, sagt er das, statt zu schätzen.
 */
public interface Grouper {

    Info info();

    Grouping group(Coding coding);

    /** Kodierung für die Gruppierung; Reihenfolge der Neben- und Prozedurkodes spielt keine Rolle. */
    record Coding(String mainDiagnosis, List<String> secondaryDiagnoses, List<String> procedures) {
        public Coding {
            secondaryDiagnoses = List.copyOf(secondaryDiagnoses);
            procedures = List.copyOf(procedures);
        }
    }

    /**
     * @param validationLevel {@code SYNTHETIC} für den Stub; ein echter Adapter meldet seinen eigenen Stand
     * @param available       {@code false}, wenn keine Tabelle bzw. kein Adapter konfiguriert ist
     */
    record Info(String grouperId, String releaseId, String label, String validationLevel, String currency,
            boolean available) {
    }

    enum Status {
        GROUPED,
        /** Der Grouper kennt diese Kodierung nicht. */
        UNKNOWN,
        /** Kein Grouper konfiguriert. */
        UNAVAILABLE
    }

    /** {@code amount} = Relativgewicht × Basisfallwert, kaufmännisch auf Cent gerundet. */
    record Grouping(Status status, String drg, String label, BigDecimal relativeWeight, BigDecimal amount) {

        public static Grouping unknown() {
            return new Grouping(Status.UNKNOWN, null, null, null, null);
        }

        public static Grouping unavailable() {
            return new Grouping(Status.UNAVAILABLE, null, null, null, null);
        }
    }
}
