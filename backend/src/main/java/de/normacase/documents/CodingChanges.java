package de.normacase.documents;

import de.normacase.documents.CodingChange.Kind;
import de.normacase.documents.CodingChange.Target;
import de.normacase.documents.DocumentStore.HospitalCoding;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Prüft Kodierung und Änderungen und leitet daraus die Kodierung des Medizinischen Dienstes ab. Rein im Format und in
 * sich: gegen einen Katalog wird nicht geprüft, und eine Änderung bedeutet keine fachliche Bewertung.
 */
public final class CodingChanges {

    /** ICD-10-GM, z. B. {@code I50.13}, {@code E86}. */
    public static final Pattern ICD = Pattern.compile("[A-Z][0-9]{2}(\\.[0-9]{1,2})?");
    /** OPS, z. B. {@code 5-820.00}, {@code 8-930}. */
    public static final Pattern OPS = Pattern.compile("[1-9]-[0-9]{2,3}(\\.[0-9a-z]{1,3})?");
    /** DRG, wie das Fachsystem sie übermittelt (G-DRG oder Kennung eines Testsystems). */
    public static final Pattern DRG = Pattern.compile("[A-Z0-9][A-Z0-9-]{2,9}");
    public static final int MAX_SECONDARY = 50;
    public static final int MAX_PROCEDURES = 100;
    public static final int MAX_CHANGES = 100;

    private CodingChanges() {
    }

    /** Prüft die Kodierung des Krankenhauses; wirft bei ungültigem Format oder doppelten Kodes. */
    public static void validate(HospitalCoding coding) {
        if (coding.billedDrg() != null && !DRG.matcher(coding.billedDrg()).matches()) {
            throw invalid("Ungültige DRG");
        }
        if (coding.mainDiagnosis() == null || !ICD.matcher(coding.mainDiagnosis()).matches()) {
            throw invalid("Ungültige Hauptdiagnose");
        }
        if (coding.secondaryDiagnoses().size() > MAX_SECONDARY || coding.procedures().size() > MAX_PROCEDURES) {
            throw invalid("Zu viele Kodes");
        }
        Set<String> diagnoses = new HashSet<>(Set.of(coding.mainDiagnosis()));
        for (String code : coding.secondaryDiagnoses()) {
            if (code == null || !ICD.matcher(code).matches() || !diagnoses.add(code)) {
                throw invalid("Ungültige oder doppelte Nebendiagnose");
            }
        }
        Set<String> procedures = new HashSet<>();
        for (String code : coding.procedures()) {
            if (code == null || !OPS.matcher(code).matches() || !procedures.add(code)) {
                throw invalid("Ungültige oder doppelte Prozedur");
            }
        }
    }

    /**
     * Wendet die Änderungen in ihrer Reihenfolge an. Jeder Kode des Krankenhauses wird höchstens einmal geändert, die
     * Hauptdiagnose nur ersetzt; ein Kode, der schon da ist, wird nicht noch einmal hinzugefügt.
     */
    public static HospitalCoding apply(HospitalCoding hospital, List<CodingChange> changes) {
        if (changes.size() > MAX_CHANGES) {
            throw invalid(0, "Zu viele Änderungen");
        }
        String main = hospital.mainDiagnosis();
        LinkedHashSet<String> secondary = new LinkedHashSet<>(hospital.secondaryDiagnoses());
        LinkedHashSet<String> procedures = new LinkedHashSet<>(hospital.procedures());
        Set<String> touched = new HashSet<>();
        int number = 0;
        for (CodingChange c : changes) {
            number++;
            if (c == null || c.kind() == null || c.target() == null) {
                throw invalid(number, "Änderung unvollständig");
            }
            Pattern format = c.target() == Target.PROCEDURE ? OPS : ICD;
            boolean needsFrom = c.kind() != Kind.ADD;
            boolean needsTo = c.kind() != Kind.REMOVE;
            if (needsFrom != (c.fromCode() != null) || needsTo != (c.toCode() != null)) {
                throw invalid(number, "Alter und neuer Kode passen nicht zur Art der Änderung");
            }
            if (needsTo && !format.matcher(c.toCode()).matches()) {
                throw invalid(number, "Neuer Kode hat kein gültiges Format");
            }
            if (needsFrom && !touched.add(c.target() + ":" + c.fromCode())) {
                throw invalid(number, "Derselbe Kode ist schon geändert");
            }
            switch (c.target()) {
                case MAIN_DIAGNOSIS -> {
                    if (c.kind() != Kind.REPLACE || !c.fromCode().equals(hospital.mainDiagnosis())) {
                        throw invalid(number, "Die Hauptdiagnose kann nur ersetzt werden");
                    }
                    if (secondary.contains(c.toCode()) && !isRemovedOrReplaced(changes, c.toCode())) {
                        throw invalid(number, "Neue Hauptdiagnose steht schon als Nebendiagnose");
                    }
                    main = c.toCode();
                }
                case SECONDARY_DIAGNOSIS -> secondary = change(secondary, c, hospital.secondaryDiagnoses(), number);
                case PROCEDURE -> procedures = change(procedures, c, hospital.procedures(), number);
            }
        }
        if (secondary.contains(main)) {
            throw invalid(changes.size(), "Hauptdiagnose steht zugleich als Nebendiagnose");
        }
        return new HospitalCoding(null, main, new ArrayList<>(secondary), new ArrayList<>(procedures));
    }

    /** Eine Nebendiagnose, die zur Hauptdiagnose wird, muss als Nebendiagnose gestrichen oder ersetzt werden. */
    private static boolean isRemovedOrReplaced(List<CodingChange> changes, String code) {
        return changes.stream().anyMatch(c -> c.target() == Target.SECONDARY_DIAGNOSIS && code.equals(c.fromCode())
                && c.kind() != Kind.ADD);
    }

    private static LinkedHashSet<String> change(LinkedHashSet<String> codes, CodingChange c, List<String> original, int number) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        switch (c.kind()) {
            case ADD -> {
                if (codes.contains(c.toCode())) {
                    throw invalid(number, "Neuer Kode ist schon vorhanden");
                }
                out.addAll(codes);
                out.add(c.toCode());
            }
            case REMOVE, REPLACE -> {
                if (!original.contains(c.fromCode()) || !codes.contains(c.fromCode())) {
                    throw invalid(number, "Kode ist in der Kodierung des Krankenhauses nicht enthalten");
                }
                if (c.kind() == Kind.REPLACE && codes.contains(c.toCode())) {
                    throw invalid(number, "Neuer Kode ist schon vorhanden");
                }
                for (String code : codes) {
                    if (!code.equals(c.fromCode())) {
                        out.add(code);
                    } else if (c.kind() == Kind.REPLACE) {
                        out.add(c.toCode());
                    }
                }
            }
        }
        return out;
    }

    private static InvalidDocumentContentException invalid(String message) {
        return new InvalidDocumentContentException("coding", message);
    }

    /**
     * Meldung zu einer Änderung. Sie nennt die Nummer der Änderung, nie den Kode: Diagnosekodes sind Fallinhalt und
     * gehören nicht in Fehlermeldungen (siehe {@code Problems}).
     */
    private static InvalidDocumentContentException invalid(int number, String message) {
        return new InvalidDocumentContentException("coding", number > 0 ? "Änderung " + number + ": " + message : message);
    }
}
