package de.normacase.documents;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Fast gleiche Dokumente über Wort-Dreiergruppen des Seitentexts. Je Dokument werden die Dreiergruppen als 32-Bit-Werte
 * gespeichert (höchstens {@link #MAX_SHINGLES}, aus ihnen lässt sich der Text nicht wiederherstellen). Beim Vergleich
 * zählen nur Dreiergruppen, die in höchstens {@link #MAX_FREQUENCY} Dokumenten des Vorgangs vorkommen: Briefkopf,
 * Fußzeile und Vordrucke stehen in vielen Dokumenten und sagen nichts darüber, ob zwei Dokumente dasselbe enthalten.
 * Zwei Dokumente gleicher Klasse gelten als fast gleich, wenn sich ihre übrigen Dreiergruppen zu mindestens 60 %
 * decken (Jaccard).
 *
 * <p>Folge der Regel: Drei und mehr Fassungen desselben Textes gelten als Vordruck und werden nicht genannt. Lieber
 * ein fehlender Hinweis als viele falsche; die Akte bleibt in jedem Fall vollständig sichtbar.
 *
 * <p>Verworfen: SimHash und MinHash über den ganzen Text. Beide hielten in der Vorführakte (gleicher Briefkopf, kurzer
 * Inhalt) über die Hälfte der Dokumente für fast gleich.
 */
public final class TextFingerprint {

    /** Unter so vielen Dreiergruppen ist ein Text zu kurz für eine Aussage. */
    public static final int MIN_SHINGLES = 24;
    /** Obergrenze je Dokument; bei längeren Texten die kleinsten Werte (gleiche Auswahl in allen Dokumenten). */
    public static final int MAX_SHINGLES = 4096;
    /** Kommt eine Dreiergruppe in mehr Dokumenten vor, gilt sie als Vordruck. */
    public static final int MAX_FREQUENCY = 2;
    /** So viele eigene Dreiergruppen braucht ein Dokument mindestens, um verglichen zu werden. */
    public static final int MIN_DISTINCTIVE = 12;

    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");

    private TextFingerprint() {
    }

    /** Sortierte, verschiedene Werte der Dreiergruppen; {@code null}, wenn der Text zu kurz ist. */
    public static int[] shingles(String text) {
        List<String> words = new ArrayList<>();
        for (String w : SEPARATOR.split(text.toLowerCase(Locale.ROOT))) {
            if (!w.isEmpty()) {
                words.add(w);
            }
        }
        TreeSet<Integer> values = new TreeSet<>();
        for (int i = 0; i + 2 < words.size(); i++) {
            values.add(hash(words.get(i) + ' ' + words.get(i + 1) + ' ' + words.get(i + 2)));
        }
        if (values.size() < MIN_SHINGLES) {
            return null;
        }
        return values.stream().limit(MAX_SHINGLES).mapToInt(Integer::intValue).toArray();
    }

    /** Dokument für den Vergleich; {@code shingles} sortiert, {@code null} ohne Text. */
    public record Doc(String id, String documentClass, int[] shingles) {
    }

    /**
     * Ordnet jedem fast gleichen Dokument das früheste fast gleiche zu. {@code chronological} ist die Reihenfolge der
     * Akte; ein Dokument verweist nur auf ein früheres. Rechenaufwand linear in der Zahl der Dreiergruppen: Paare
     * entstehen nur über Dreiergruppen, die genau zwei Dokumente teilen.
     */
    public static Map<String, String> similar(List<Doc> chronological) {
        Map<Integer, Integer> frequency = new HashMap<>();
        for (Doc d : chronological) {
            if (d.shingles() != null) {
                for (int s : d.shingles()) {
                    frequency.merge(s, 1, Integer::sum);
                }
            }
        }
        int[] distinctive = new int[chronological.size()];
        Map<Integer, int[]> owners = new HashMap<>();
        for (int i = 0; i < chronological.size(); i++) {
            int[] shingles = chronological.get(i).shingles();
            if (shingles == null) {
                continue;
            }
            for (int s : shingles) {
                int f = frequency.get(s);
                if (f <= MAX_FREQUENCY) {
                    distinctive[i]++;
                    if (f == 2) {
                        int[] o = owners.computeIfAbsent(s, k -> new int[] {-1, -1});
                        o[o[0] < 0 ? 0 : 1] = i;
                    }
                }
            }
        }
        Map<Long, Integer> shared = new HashMap<>();
        for (int[] o : owners.values()) {
            if (o[1] >= 0) {
                shared.merge(((long) o[0] << 32) | o[1], 1, Integer::sum);
            }
        }
        Map<String, String> result = new HashMap<>();
        shared.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            int earlier = (int) (e.getKey() >>> 32);
            int later = (int) (long) e.getKey();
            Doc a = chronological.get(earlier);
            Doc b = chronological.get(later);
            int c = e.getValue();
            int union = distinctive[earlier] + distinctive[later] - c;
            boolean enough = distinctive[earlier] >= MIN_DISTINCTIVE && distinctive[later] >= MIN_DISTINCTIVE;
            // Jaccard ≥ 0,6 ohne Gleitkomma: 5 · geteilt ≥ 3 · Vereinigung
            if (enough && Objects.equals(a.documentClass(), b.documentClass()) && 5L * c >= 3L * union) {
                result.putIfAbsent(b.id(), a.id());
            }
        });
        return result;
    }

    public static byte[] toBytes(int[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * Integer.BYTES);
        for (int v : values) {
            buffer.putInt(v);
        }
        return buffer.array();
    }

    public static int[] fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length % Integer.BYTES != 0) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        int[] values = new int[bytes.length / Integer.BYTES];
        for (int k = 0; k < values.length; k++) {
            values[k] = buffer.getInt();
        }
        return Arrays.stream(values).sorted().distinct().toArray();
    }

    /** FNV-1a über UTF-8, gemischt (SplitMix64), auf 32 Bit gekürzt. */
    static int hash(String value) {
        long h = 0xcbf29ce484222325L;
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            h ^= b & 0xff;
            h *= 0x100000001b3L;
        }
        h = (h ^ (h >>> 30)) * 0xbf58476d1ce4e5b9L;
        h = (h ^ (h >>> 27)) * 0x94d049bb133111ebL;
        return (int) (h ^ (h >>> 31));
    }
}
