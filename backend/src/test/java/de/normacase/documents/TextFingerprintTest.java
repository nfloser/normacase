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

    @Test
    void nearlyEqualTextsShareMostValuesDifferentTextsAlmostNone() {
        long[] a = TextFingerprint.minhash(BERICHT);
        long[] b = TextFingerprint.minhash(VORLAEUFIG);
        long[] c = TextFingerprint.minhash(ANDERS);
        assertThat(TextFingerprint.equal(a, b)).isGreaterThanOrEqualTo(TextFingerprint.MIN_EQUAL);
        assertThat(TextFingerprint.equal(a, c)).isLessThan(20);
        assertThat(TextFingerprint.similar(a, b)).isTrue();
        assertThat(TextFingerprint.similar(a, c)).isFalse();
        // Groß-/Kleinschreibung, Satzzeichen und Zeilenumbrüche spielen keine Rolle.
        assertThat(TextFingerprint.minhash(BERICHT.toUpperCase(java.util.Locale.ROOT).replace("\n", "  ").replace(".", " ")))
                .isEqualTo(a);
    }

    @Test
    void shortTextsGetNoFingerprintAndValuesAreStable() {
        assertThat(TextFingerprint.minhash("Seite 2 von 3")).isNull();
        assertThat(TextFingerprint.minhash(BERICHT)).isEqualTo(TextFingerprint.minhash(BERICHT));
        long[] a = TextFingerprint.minhash(BERICHT);
        assertThat(TextFingerprint.fromBytes(TextFingerprint.toBytes(a))).isEqualTo(a);
        assertThat(TextFingerprint.fromBytes(new byte[3])).isNull();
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
        assertThat(TextFingerprint.similar(TextFingerprint.minhash(x.toString()), TextFingerprint.minhash(y.toString()))).isFalse();
    }

    static DocumentInfo doc(String id, String documentClass, String issued, String sha, String text) {
        return new DocumentInfo(id, id, "text/plain", sha, 100, 1, "MEDICAL", LocalDate.parse(issued), List.of(), documentClass,
                Instant.parse("2026-10-20T10:00:00Z"), text == null ? null : TextFingerprint.minhash(text));
    }

    @Test
    void triageNamesTheEarlierVersionButKeepsTheLevel() {
        var result = DossierTriage.triage(List.of(
                doc("vorlaeufig", "AD010103", "2026-04-05", "sha256:a", VORLAEUFIG),
                doc("endgueltig", "AD010103", "2026-04-06", "sha256:b", BERICHT),
                doc("pflege", "VL160105", "2026-04-06", "sha256:c", ANDERS),
                doc("anderer-typ", "VL160105", "2026-04-06", "sha256:d", BERICHT),
                doc("kopie", "AD010103", "2026-04-06", "sha256:b", BERICHT)),
                StatementCheckTest.ORDER, StatementCheckTest.PROFILE, ZoneId.of("Europe/Berlin"));
        Map<String, Entry> byId = result.entries().stream().collect(Collectors.toMap(Entry::documentId, Function.identity()));
        assertThat(byId.get("endgueltig").similarTo()).isEqualTo("vorlaeufig");
        assertThat(byId.get("endgueltig").level()).isEqualTo(Level.QUESTION);
        assertThat(byId.get("endgueltig").reasons()).anySatisfy(r -> {
            assertThat(r.kind()).isEqualTo(ReasonKind.SIMILAR_CONTENT);
            assertThat(r.value()).isEqualTo("vorlaeufig");
        });
        assertThat(byId.get("vorlaeufig").similarTo()).isNull();
        // Andere Klasse: kein Bezug, auch bei gleichem Text. Exakte Dublette bleibt Dublette.
        assertThat(byId.get("anderer-typ").similarTo()).isNull();
        assertThat(byId.get("kopie").level()).isEqualTo(Level.DUPLICATE);
        assertThat(byId.get("kopie").similarTo()).isNull();
    }
}
