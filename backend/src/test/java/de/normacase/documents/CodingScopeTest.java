package de.normacase.documents;

import static org.assertj.core.api.Assertions.assertThat;

import de.normacase.documents.CodingChange.Kind;
import de.normacase.documents.CodingChange.Target;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.Question;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodingScopeTest {

    static DossierOrder order(Question... questions) {
        return new DossierOrder("test.drg", null, null, List.of(questions), List.of());
    }

    static final Question MAIN_ONLY = new Question("02", "KODIERPRUEFUNG", "Hauptdiagnose korrekt?", List.of(Target.MAIN_DIAGNOSIS));
    static final Question NOT_CODING = new Question("01", "PRIMAERE_FEHLBELEGUNG", "Aufnahme notwendig?");

    @Test
    void coverageListsTheQuestionsPerArea() {
        var coverage = CodingScope.coverage(order(NOT_CODING, MAIN_ONLY), StatementCheckTest.PROFILE);
        assertThat(coverage.get(Target.MAIN_DIAGNOSIS)).containsExactly("02");
        assertThat(coverage.get(Target.SECONDARY_DIAGNOSIS)).isEmpty();
        assertThat(coverage.get(Target.PROCEDURE)).isEmpty();
    }

    @Test
    void codingQuestionWithoutScopeCoversTheWholeCoding() {
        var coverage = CodingScope.coverage(order(new Question("02", "KODIERPRUEFUNG", "Kodierung korrekt?")),
                StatementCheckTest.PROFILE);
        assertThat(coverage.values()).allSatisfy(ids -> assertThat(ids).containsExactly("02"));
    }

    @Test
    void withoutCodingQuestionNothingIsCovered() {
        var coverage = CodingScope.coverage(order(NOT_CODING), StatementCheckTest.PROFILE);
        assertThat(coverage.values()).allSatisfy(ids -> assertThat(ids).isEmpty());
        assertThat(CodingScope.outside(order(NOT_CODING), StatementCheckTest.PROFILE,
                List.of(new CodingChange(Kind.REPLACE, Target.MAIN_DIAGNOSIS, "J18.9", "I50.13"))))
                .containsExactly(Target.MAIN_DIAGNOSIS);
    }

    @Test
    void changesOutsideTheScopeAreNamedInFixedOrder() {
        var changes = List.of(
                new CodingChange(Kind.ADD, Target.PROCEDURE, null, "8-98f.10"),
                new CodingChange(Kind.REMOVE, Target.SECONDARY_DIAGNOSIS, "E86", null),
                new CodingChange(Kind.REPLACE, Target.MAIN_DIAGNOSIS, "J18.9", "J15.9"));
        assertThat(CodingScope.outside(order(MAIN_ONLY), StatementCheckTest.PROFILE, changes))
                .containsExactly(Target.SECONDARY_DIAGNOSIS, Target.PROCEDURE);
    }

    @Test
    void swappingMainAndSecondaryDiagnosisCountsAsMainDiagnosis() {
        var swap = List.of(
                new CodingChange(Kind.REPLACE, Target.MAIN_DIAGNOSIS, "J18.9", "I50.13"),
                new CodingChange(Kind.REPLACE, Target.SECONDARY_DIAGNOSIS, "I50.13", "J18.9"));
        assertThat(CodingScope.touched(swap)).containsExactly(Target.MAIN_DIAGNOSIS);
        assertThat(CodingScope.outside(order(MAIN_ONLY), StatementCheckTest.PROFILE, swap)).isEmpty();
        // Eine Ersetzung der Nebendiagnose ohne Gegenstück ist kein Tausch.
        var replace = List.of(new CodingChange(Kind.REPLACE, Target.SECONDARY_DIAGNOSIS, "I50.13", "I50.14"));
        assertThat(CodingScope.outside(order(MAIN_ONLY), StatementCheckTest.PROFILE, replace))
                .containsExactly(Target.SECONDARY_DIAGNOSIS);
    }
}
