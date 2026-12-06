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
 * near duplicates by word trigrams of the page text
 * per document the trigrams are kept as 32 bit values, at most {@link #MAX_SHINGLES}, the text cannot be rebuilt from
 * them
 * only trigrams found in at most {@link #MAX_FREQUENCY} documents of the process count
 * letterheads, footers and forms appear in many documents and say nothing about shared content
 * two documents of the same class are near duplicates when their remaining trigrams overlap by at least 60 percent,
 * jaccard
 *
 * <p>as a result three or more versions of the same text count as a form and are not named
 * better a missing hint than many wrong ones, the dossier always stays fully visible
 *
 * <p>rejected SimHash and MinHash over the whole text, both marked more than half of the demo dossier as near
 * duplicates
 */
public final class TextFingerprint {

    /** below this many trigrams a text is too short to judge */
    public static final int MIN_SHINGLES = 24;
    /** limit per document, longer texts keep the smallest values so all documents pick the same way */
    public static final int MAX_SHINGLES = 4096;
    /** a trigram found in more documents counts as form text */
    public static final int MAX_FREQUENCY = 2;
    /** minimum own trigrams for a document to be compared */
    public static final int MIN_DISTINCTIVE = 12;

    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");

    private TextFingerprint() {
    }

    /** sorted distinct trigram values, {@code null} when the text is too short */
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

    /** document to compare, {@code shingles} sorted, {@code null} without text */
    public record Doc(String id, String documentClass, int[] shingles) {
    }

    /**
     * maps every near duplicate to the earliest near duplicate
     * {@code chronological} is the dossier order, a document only points to an earlier one
     * linear in the number of trigrams, pairs only come from trigrams shared by exactly two documents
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
            // jaccard at least 0,6 without floating point, 5 times shared at least 3 times union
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

    /** FNV-1a over UTF-8, mixed with SplitMix64, cut to 32 bit */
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
