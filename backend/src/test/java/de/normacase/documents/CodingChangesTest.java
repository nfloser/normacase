package de.normacase.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.normacase.documents.CodingChange.Kind;
import de.normacase.documents.CodingChange.Target;
import de.normacase.documents.DocumentStore.HospitalCoding;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodingChangesTest {

    static final HospitalCoding KH = new HospitalCoding("SYN-I11", "M16.1", List.of("N39.0", "T84.5"), List.of("5-820.00"));

    static CodingChange change(Kind kind, Target target, String from, String to) {
        return new CodingChange(kind, target, from, to);
    }

    @Test
    void replaceAddAndRemoveAreAppliedSeparately() {
        HospitalCoding md = CodingChanges.apply(KH, List.of(
                change(Kind.REMOVE, Target.SECONDARY_DIAGNOSIS, "T84.5", null),
                change(Kind.ADD, Target.SECONDARY_DIAGNOSIS, null, "R50.88"),
                change(Kind.REPLACE, Target.PROCEDURE, "5-820.00", "5-820.01")));
        assertThat(md.mainDiagnosis()).isEqualTo("M16.1");
        assertThat(md.secondaryDiagnoses()).containsExactly("N39.0", "R50.88");
        assertThat(md.procedures()).containsExactly("5-820.01");
        assertThat(md.billedDrg()).isNull();
    }

    @Test
    void replacedCodeKeepsItsPosition() {
        HospitalCoding md = CodingChanges.apply(KH, List.of(change(Kind.REPLACE, Target.SECONDARY_DIAGNOSIS, "N39.0", "N30.0")));
        assertThat(md.secondaryDiagnoses()).containsExactly("N30.0", "T84.5");
    }

    @Test
    void mainAndSecondaryDiagnosisCanBeSwapped() {
        HospitalCoding md = CodingChanges.apply(KH, List.of(
                change(Kind.REPLACE, Target.MAIN_DIAGNOSIS, "M16.1", "N39.0"),
                change(Kind.REPLACE, Target.SECONDARY_DIAGNOSIS, "N39.0", "M16.1")));
        assertThat(md.mainDiagnosis()).isEqualTo("N39.0");
        assertThat(md.secondaryDiagnoses()).containsExactly("M16.1", "T84.5");
    }

    @Test
    void noChangesGivesTheHospitalCoding() {
        HospitalCoding md = CodingChanges.apply(KH, List.of());
        assertThat(md.secondaryDiagnoses()).isEqualTo(KH.secondaryDiagnoses());
        assertThat(md.procedures()).isEqualTo(KH.procedures());
    }

    @Test
    void rejectsWhatWouldBeAmbiguous() {
        // Hauptdiagnose lässt sich nur ersetzen, nicht streichen oder hinzufügen.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.REMOVE, Target.MAIN_DIAGNOSIS, "M16.1", null))))
                .isInstanceOf(InvalidDocumentContentException.class);
        // Ersetzen braucht den alten Kode, Hinzufügen keinen.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.REPLACE, Target.SECONDARY_DIAGNOSIS, null, "R50.88"))))
                .isInstanceOf(InvalidDocumentContentException.class);
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.ADD, Target.SECONDARY_DIAGNOSIS, "N39.0", "R50.88"))))
                .isInstanceOf(InvalidDocumentContentException.class);
        // Kode, den das Krankenhaus nicht kodiert hat.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.REMOVE, Target.SECONDARY_DIAGNOSIS, "E86", null))))
                .isInstanceOf(InvalidDocumentContentException.class);
        // Derselbe Kode zweimal geändert.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(
                change(Kind.REMOVE, Target.SECONDARY_DIAGNOSIS, "N39.0", null),
                change(Kind.REPLACE, Target.SECONDARY_DIAGNOSIS, "N39.0", "N30.0"))))
                .isInstanceOf(InvalidDocumentContentException.class);
        // Schon vorhanden.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.ADD, Target.SECONDARY_DIAGNOSIS, null, "N39.0"))))
                .isInstanceOf(InvalidDocumentContentException.class);
        // Falsches Format: OPS als Diagnose.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.ADD, Target.SECONDARY_DIAGNOSIS, null, "5-820.00"))))
                .isInstanceOf(InvalidDocumentContentException.class);
        // Neue Hauptdiagnose bleibt sonst zugleich Nebendiagnose.
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.REPLACE, Target.MAIN_DIAGNOSIS, "M16.1", "N39.0"))))
                .isInstanceOf(InvalidDocumentContentException.class);
    }

    @Test
    void validatesTheHospitalCoding() {
        CodingChanges.validate(KH);
        assertThatThrownBy(() -> CodingChanges.validate(new HospitalCoding(null, "M16", List.of("M16"), List.of())))
                .isInstanceOf(InvalidDocumentContentException.class);
        assertThatThrownBy(() -> CodingChanges.validate(new HospitalCoding("x", "M16.1", List.of(), List.of())))
                .isInstanceOf(InvalidDocumentContentException.class);
        assertThatThrownBy(() -> CodingChanges.validate(new HospitalCoding(null, "M16.1", List.of(), List.of("5820"))))
                .isInstanceOf(InvalidDocumentContentException.class);
    }

    @Test
    void messagesNameTheChangeButNeverTheCode() {
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(
                change(Kind.ADD, Target.SECONDARY_DIAGNOSIS, null, "R50.88"),
                change(Kind.REMOVE, Target.SECONDARY_DIAGNOSIS, "E86", null))))
                .isInstanceOf(InvalidDocumentContentException.class)
                .hasMessageStartingWith("Änderung 2:")
                .hasMessageNotContaining("E86")
                .hasMessageNotContaining("R50.88");
        assertThatThrownBy(() -> CodingChanges.apply(KH, List.of(change(Kind.ADD, Target.SECONDARY_DIAGNOSIS, null, "N39.0"))))
                .hasMessageNotContaining("N39.0");
    }
}
