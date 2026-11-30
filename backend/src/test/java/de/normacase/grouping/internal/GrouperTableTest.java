package de.normacase.grouping.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.normacase.common.InvalidDocumentException;
import de.normacase.grouping.Grouper;
import de.normacase.grouping.Grouper.Coding;
import de.normacase.grouping.Grouper.Status;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class GrouperTableTest {

    static String stub() throws Exception {
        return Files.readString(Path.of("../knowledge/synthetic/grouper-stub/grouper-table.json"), StandardCharsets.UTF_8);
    }

    @Test
    void groupsExactlyTheListedCodingsRegardlessOfOrder() throws Exception {
        GrouperTable table = GrouperTable.read(stub());
        Grouper.Grouping g = table.group(new Coding("M16.1", List.of("T84.5", "N39.0"), List.of("5-820.00")));
        assertThat(g.status()).isEqualTo(Status.GROUPED);
        assertThat(g.drg()).isEqualTo("SYN-I11");
        assertThat(g.relativeWeight()).isEqualByComparingTo("2.450");
        assertThat(g.amount().toPlainString()).isEqualTo("9800.00");
    }

    @Test
    void unknownCodingIsNotGuessed() throws Exception {
        GrouperTable table = GrouperTable.read(stub());
        assertThat(table.group(new Coding("M16.1", List.of("N39.0", "R50.88"), List.of("5-820.00"))).status())
                .isEqualTo(Status.UNKNOWN);
    }

    @Test
    void onlySyntheticTablesAreAccepted() throws Exception {
        String claimed = stub().replace("\"SYNTHETIC\"", "\"DOMAIN_APPROVED\"");
        assertThatThrownBy(() -> GrouperTable.read(claimed)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void rejectsDuplicateCodingsAndBadNumbers() throws Exception {
        String duplicate = stub().replace("\"secondaryDiagnoses\": [\"N39.0\"], \"procedures\": [\"5-820.00\"], \"drg\": \"SYN-I12\"",
                "\"secondaryDiagnoses\": [\"N39.0\", \"T84.5\"], \"procedures\": [\"5-820.00\"], \"drg\": \"SYN-I12\"");
        assertThat(duplicate).isNotEqualTo(stub());
        assertThatThrownBy(() -> GrouperTable.read(duplicate)).isInstanceOf(InvalidDocumentException.class);
        String negative = stub().replace("\"baseRate\": \"4000.00\"", "\"baseRate\": \"4000\"");
        assertThatThrownBy(() -> GrouperTable.read(negative)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void withoutTableTheGrouperIsUnavailable(@org.junit.jupiter.api.io.TempDir Path empty) {
        TableGrouper grouper = new TableGrouper(empty);
        assertThat(grouper.info().available()).isFalse();
        assertThat(grouper.group(new Coding("M16.1", List.of(), List.of())).status()).isEqualTo(Status.UNAVAILABLE);
    }
}
