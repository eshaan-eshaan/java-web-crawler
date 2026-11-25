package com.eshaan.crawler.fingerprint;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A 64-bit SimHash of a page's text: a fingerprint where <b>similar texts get similar bits</b>.
 *
 * <p>An ordinary hash (SHA-256, say) changes completely when one character changes, so all it can say is
 * "identical" or "different". With SimHash two fingerprints are compared by counting the bits in which
 * they differ (the <em>Hamming distance</em>): a few bits means "nearly the same page", about half of
 * them (around 32 of 64) means "unrelated". That is what de-duplication and the planned change-watcher
 * need: an advert or a "last updated" stamp that changes must not look like a new page.
 *
 * <p>How it is built:
 * <ol>
 *   <li>Cut the text into lower-case words and slide a window of {@value #SHINGLE_SIZE} words over them
 *       (a "shingle"), so a little word order is kept.</li>
 *   <li>Give every distinct shingle a 64-bit hash.</li>
 *   <li>For each of the 64 bit positions every shingle votes: +1 if its hash has a 1 there, -1 if it has
 *       a 0 (a shingle that occurs twice votes twice).</li>
 *   <li>The fingerprint has a 1 wherever the votes add up to more than zero.</li>
 * </ol>
 * Two texts that share most of their shingles cast almost the same votes, so their fingerprints agree
 * on almost every bit.
 *
 * <p><b>Limits.</b> It is a summary, not a diff. A change that touches only a handful of words in a long page
 * moves very few bits (sometimes none), so "were these two versions byte-for-byte identical?" still needs an
 * ordinary hash. On short pages the votes are few and every fingerprint is noisier.
 *
 * <p><b>Do not change the algorithm casually.</b> Stored fingerprints can only be compared with ones made by
 * the same recipe; a different tokenizer, shingle size or hash function means every stored fingerprint has to
 * be recomputed. {@code SimHashTests} pins one known value to catch an accidental change.
 */
public final class SimHash {

    /** Number of bits in a fingerprint. */
    public static final int BITS = 64;

    /** Words per shingle. */
    static final int SHINGLE_SIZE = 3;

    /** A word is a run of letters, combining marks (Hindi vowel signs, accents) and digits. */
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");

    private SimHash() {
    }

    /**
     * The fingerprint of {@code text} as 16 lower-case hex digits (the form stored in
     * {@code page.content_fingerprint}), or {@code null} if the text contains no words at all - an empty
     * page has nothing to fingerprint, and giving all empty pages the same value would make them look
     * like duplicates of each other.
     */
    public static String fingerprint(String text) {
        List<String> words = words(text);
        return words.isEmpty() ? null : toHex(simhash(words));
    }

    /** How many of the 64 bits differ between two stored fingerprints (0 = same, ~32 = unrelated). */
    public static int distance(String fingerprintA, String fingerprintB) {
        return Long.bitCount(parse(fingerprintA) ^ parse(fingerprintB));
    }

    // ------------------------------------------------------------------ the recipe

    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        if (text == null) {
            return words;
        }
        Matcher matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            words.add(matcher.group());
        }
        return words;
    }

    private static long simhash(List<String> words) {
        Map<String, Integer> shingles = new HashMap<>();
        if (words.size() < SHINGLE_SIZE) {
            shingles.put(String.join(" ", words), 1);        // too short for a window: the whole text is one shingle
        } else {
            for (int start = 0; start + SHINGLE_SIZE <= words.size(); start++) {
                shingles.merge(String.join(" ", words.subList(start, start + SHINGLE_SIZE)), 1, Integer::sum);
            }
        }

        int[] votes = new int[BITS];
        for (Map.Entry<String, Integer> shingle : shingles.entrySet()) {
            long hash = hash64(shingle.getKey());
            int weight = shingle.getValue();
            for (int bit = 0; bit < BITS; bit++) {
                votes[bit] += ((hash >>> bit) & 1L) == 1L ? weight : -weight;
            }
        }

        long fingerprint = 0;
        for (int bit = 0; bit < BITS; bit++) {
            if (votes[bit] > 0) {
                fingerprint |= 1L << bit;
            }
        }
        return fingerprint;
    }

    /**
     * A 64-bit hash of one shingle. FNV-1a reads the UTF-8 bytes; its output is then run through the
     * murmur3 finaliser, because FNV alone leaves the high bits too alike for similar inputs and the
     * voting needs every bit to look random.
     */
    private static long hash64(String shingle) {
        long hash = 0xcbf29ce484222325L;                     // FNV-1a offset basis
        for (byte b : shingle.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xffL);
            hash *= 0x100000001b3L;                          // FNV prime
        }
        hash ^= hash >>> 33;                                 // murmur3 fmix64: mixes every input bit into every output bit
        hash *= 0xff51afd7ed558ccdL;
        hash ^= hash >>> 33;
        hash *= 0xc4ceb9fe1a85ec53L;
        hash ^= hash >>> 33;
        return hash;
    }

    // ------------------------------------------------------------------ text form

    /** Always 16 digits, lower case, no sign (a fingerprint whose top bit is set is a negative long). */
    static String toHex(long fingerprint) {
        return HexFormat.of().toHexDigits(fingerprint);
    }

    static long parse(String hex) {
        return Long.parseUnsignedLong(hex, 16);
    }
}
