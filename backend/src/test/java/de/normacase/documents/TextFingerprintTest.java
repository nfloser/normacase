package de.normacase.documents;

import static org.assertj.core.api.Assertions.assertThat;

import de.normacase.documents.DocumentStore.DocumentInfo;
import de.normacase.documents.DossierTriage.Entry;
import de.normacase.documents.DossierTriage.Level;
import de.normacase.documents.DossierTriage.ReasonKind;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

public class TextFingerprintTest {

    public static final String BERICHT = """
            Entlassungsbericht. Die Patientin wurde am 01.09.2026 zur elektiven Implantation einer Hüfttotalendoprothese
            rechts aufgenommen. Der operative Eingriff verlief komplikationslos. Ab dem vierten postoperativen Tag traten
            Fieber und Dysurie auf; im Urin fanden sich Leukozyten und Nitrit. Es erfolgte eine antibiotische Therapie
            über fünf Tage, darunter rasche Entfieberung. Die Mobilisation gelang an Unterarmgehstützen mit Teilbelastung.
            Die Wunde ist reizlos verheilt. Entlassung in die Anschlussheilbehandlung am 12.09.2026.""";

    public static final String VORLAEUFIG = BERICHT.replace("über fünf Tage", "über sieben Tage")
            .replace("Entlassungsbericht.", "Vorläufiger Entlassungsbericht.");

    static final String ANDERS = """
            Pflegebericht Frühdienst. Patientin schläft bis sechs Uhr, danach Körperpflege am Waschbecken mit Hilfe.
            Mobilisation in den Stuhl zum Frühstück, Nahrungsaufnahme gut, Trinkmenge ausreichend. Verbandswechsel an der
            Wunde, kein Hinweis auf Entzündung. Schmerzen bei Bewegung, Bedarfsmedikation einmal gegeben. Blutdruck und
            Puls im Normbereich, Temperatur unauffällig. Angehörige zu Besuch am Vormittag, Gespräch über Entlassung und
            die geplante Anschlussheilbehandlung.""";

    static TextFingerprint.Doc d(String id, String text) {
        return new TextFingerprint.Doc(id, "AD010103", TextFingerprint.shingles(text));
    }

    static final String KOPF = "Klinikum Am Weserbogen fiktiv Musterstraße 1 12345 Musterstadt Telefon 0123 456789 "
            + "Fiktives Dokument alle Personen und Angaben frei erfunden NormaCase Demonstration ";

    @Test
    void versionsAreSimilarOtherTextsAreNot() {
        assertThat(TextFingerprint.similar(List.of(d("vorlaeufig", VORLAEUFIG), d("endgueltig", BERICHT), d("pflege", ANDERS))))
                .containsExactly(Map.entry("endgueltig", "vorlaeufig"));
    }

    @Test
    void sharedLetterheadDoesNotMakeDocumentsSimilar() {
        // five documents with the same header and short different content, the header is in all of them and does not
        // count
        List<TextFingerprint.Doc> docs = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            docs.add(d("kurve-" + i, KOPF + "Pflegekurve Tag " + i + " Temperatur 37," + i + " Grad Puls " + (70 + i) + " ruhig geschlafen"));
        }
        docs.add(d("vorlaeufig", KOPF + VORLAEUFIG));
        docs.add(d("endgueltig", KOPF + BERICHT));
        assertThat(TextFingerprint.similar(docs)).containsExactly(Map.entry("endgueltig", "vorlaeufig"));
    }

    @Test
    void sameLayoutWithDifferentValuesIsNotSimilar() {
        StringBuilder x = new StringBuilder();
        StringBuilder y = new StringBuilder();
        for (int h = 0; h < 24; h += 3) {
            x.append("Uhrzeit ").append(h).append(":00 Temperatur 37,").append(h % 10).append(" Puls ").append(70 + h)
                    .append(" Blutdruck ").append(120 + h).append(" zu ").append(80 - h).append(" Atmung ").append(14 + h % 5).append('\n');
            y.append("Uhrzeit ").append(h).append(":00 Temperatur 38,").append((h + 3) % 10).append(" Puls ").append(95 - h)
                    .append(" Blutdruck ").append(140 - h).append(" zu ").append(70 + h).append(" Atmung ").append(18 - h % 4).append('\n');
        }
        assertThat(TextFingerprint.similar(List.of(d("x", x.toString()), d("y", y.toString())))).isEmpty();
    }

    @Test
    void otherClassShortTextsAndNormalisation() {
        TextFingerprint.Doc other = new TextFingerprint.Doc("anderer-typ", "VL160105", TextFingerprint.shingles(BERICHT));
        assertThat(TextFingerprint.similar(List.of(d("vorlaeufig", VORLAEUFIG), other))).isEmpty();
        assertThat(TextFingerprint.shingles("Seite 2 von 3")).isNull();
        assertThat(TextFingerprint.shingles(BERICHT.toUpperCase(java.util.Locale.ROOT).replace("\n", "  ").replace(".", " ")))
                .isEqualTo(TextFingerprint.shingles(BERICHT));
        int[] a = TextFingerprint.shingles(BERICHT);
        assertThat(TextFingerprint.fromBytes(TextFingerprint.toBytes(a))).isEqualTo(a);
        assertThat(TextFingerprint.fromBytes(new byte[3])).isNull();
    }

    static DocumentInfo doc(String id, String documentClass, String issued, String sha) {
        return new DocumentInfo(id, id, "text/plain", sha, 100, 1, "MEDICAL", LocalDate.parse(issued), List.of(), documentClass,
                Instant.parse("2026-10-20T10:00:00Z"));
    }

    @Test
    void triageNamesTheEarlierVersionButKeepsTheLevel() {
        List<DocumentInfo> akte = List.of(
                doc("vorlaeufig", "AD010103", "2026-04-05", "sha256:a"),
                doc("endgueltig", "AD010103", "2026-04-06", "sha256:b"),
                doc("pflege", "VL160105", "2026-04-06", "sha256:c"),
                doc("kopie", "AD010103", "2026-04-06", "sha256:b"));
        Map<String, int[]> shingles = Map.of("vorlaeufig", TextFingerprint.shingles(VORLAEUFIG),
                "endgueltig", TextFingerprint.shingles(BERICHT), "pflege", TextFingerprint.shingles(ANDERS),
                "kopie", TextFingerprint.shingles(BERICHT));
        var result = DossierTriage.triage(akte, StatementCheckTest.ORDER, StatementCheckTest.PROFILE, ZoneId.of("Europe/Berlin"),
                shingles);
        // without trigrams like in statement or release there is no hint and no effort for it
        assertThat(DossierTriage.triage(akte, StatementCheckTest.ORDER, StatementCheckTest.PROFILE, ZoneId.of("Europe/Berlin"))
                .entries()).allSatisfy(e -> assertThat(e.similarTo()).isNull());
        Map<String, Entry> byId = result.entries().stream().collect(Collectors.toMap(Entry::documentId, Function.identity()));
        assertThat(byId.get("endgueltig").similarTo()).isEqualTo("vorlaeufig");
        assertThat(byId.get("endgueltig").level()).isEqualTo(Level.QUESTION);
        assertThat(byId.get("endgueltig").reasons()).anySatisfy(r -> {
            assertThat(r.kind()).isEqualTo(ReasonKind.SIMILAR_CONTENT);
            assertThat(r.value()).isEqualTo("vorlaeufig");
        });
        assertThat(byId.get("vorlaeufig").similarTo()).isNull();
        // an exact duplicate stays an exact duplicate and is not compared
        assertThat(byId.get("kopie").level()).isEqualTo(Level.DUPLICATE);
        assertThat(byId.get("kopie").similarTo()).isNull();
    }
}
