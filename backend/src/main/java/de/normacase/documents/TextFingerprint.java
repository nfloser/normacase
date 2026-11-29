package de.normacase.documents;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fingerabdruck des Seitentexts für fast gleiche Dokumente: MinHash mit 64 festen Hashfunktionen über
 * Wort-Dreiergruppen. Der Anteil gleicher Werte schätzt den Jaccard-Index der Dreiergruppen. Rein rechnerisch und
 * deterministisch; aus dem Fingerabdruck lässt sich der Text nicht wiederherstellen.
 *
 * <p>Warum nicht SimHash: Bei Texten von wenigen hundert Wörtern lagen zwei Fassungen mit drei Prozent geänderten
 * Wörtern 5–15 Bits auseinander, Pflegekurven gleichen Aufbaus ab 16 Bits; eine Schwelle dazwischen wäre zu knapp.
 * MinHash trennt beides deutlich (fast gleich ab etwa 40 von 64 gleichen Werten, gleicher Aufbau höchstens um 20).
 */
public final class TextFingerprint {

    public static final int SIZE = 64;
    /** Unter so vielen Dreiergruppen ist ein Text zu kurz für eine verlässliche Aussage. */
    public static final int MIN_SHINGLES = 24;
    /** Ab so vielen gleichen Werten (von 64) gelten zwei Texte als fast gleich, entspricht Jaccard ≈ 0,62. */
    public static final int MIN_EQUAL = 40;

    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final long[] SEEDS = seeds();

    private TextFingerprint() {
    }

    /** {@code null}, wenn der Text zu kurz ist. */
    public static long[] minhash(String text) {
        List<String> words = new ArrayList<>();
        for (String w : SEPARATOR.split(text.toLowerCase(Locale.ROOT))) {
            if (!w.isEmpty()) {
                words.add(w);
            }
        }
        Set<Long> shingles = new LinkedHashSet<>();
        for (int i = 0; i + 2 < words.size(); i++) {
            shingles.add(hash(words.get(i) + ' ' + words.get(i + 1) + ' ' + words.get(i + 2)));
        }
        if (shingles.size() < MIN_SHINGLES) {
            return null;
        }
        long[] result = new long[SIZE];
        java.util.Arrays.fill(result, -1L); // größter Wert ohne Vorzeichen
        for (long s : shingles) {
            for (int k = 0; k < SIZE; k++) {
                long v = mix(s ^ SEEDS[k]);
                if (Long.compareUnsigned(v, result[k]) < 0) {
                    result[k] = v;
                }
            }
        }
        return result;
    }

    /** Zahl gleicher Werte, 0 bis 64. */
    public static int equal(long[] a, long[] b) {
        int n = 0;
        for (int k = 0; k < SIZE; k++) {
            if (a[k] == b[k]) {
                n++;
            }
        }
        return n;
    }

    public static boolean similar(long[] a, long[] b) {
        return equal(a, b) >= MIN_EQUAL;
    }

    public static byte[] toBytes(long[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(SIZE * Long.BYTES);
        for (long v : values) {
            buffer.putLong(v);
        }
        return buffer.array();
    }

    public static long[] fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length != SIZE * Long.BYTES) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        long[] values = new long[SIZE];
        for (int k = 0; k < SIZE; k++) {
            values[k] = buffer.getLong();
        }
        return values;
    }

    /** FNV-1a über UTF-8, danach gemischt. */
    static long hash(String value) {
        long h = 0xcbf29ce484222325L;
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            h ^= b & 0xff;
            h *= 0x100000001b3L;
        }
        return mix(h);
    }

    /** SplitMix64-Mischer. */
    static long mix(long h) {
        h = (h ^ (h >>> 30)) * 0xbf58476d1ce4e5b9L;
        h = (h ^ (h >>> 27)) * 0x94d049bb133111ebL;
        return h ^ (h >>> 31);
    }

    private static long[] seeds() {
        long[] seeds = new long[SIZE];
        long s = 0x9E3779B97F4A7C15L;
        for (int k = 0; k < SIZE; k++) {
            s += 0x9E3779B97F4A7C15L;
            seeds[k] = mix(s);
        }
        return seeds;
    }
}
