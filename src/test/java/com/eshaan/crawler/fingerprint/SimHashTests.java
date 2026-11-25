package com.eshaan.crawler.fingerprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The SimHash recipe. The "how many bits move" tests use one realistic page (about 150 words in three
 * paragraphs) and the numbers it really produces. The algorithm is deterministic, so these are exact
 * facts about it; each limit leaves some headroom so a harmless refactor does not trip it. Two unrelated
 * texts differ in about half of the 64 bits (32) on average.
 */
class SimHashTests {

    private static final String HARBOUR =
            "The harbour opens at dawn, when the fishing boats unload fresh mackerel and herring onto the quay. "
          + "Buyers arrive early, because the best fish is usually gone before the market has properly woken up, "
          + "and the auctioneer works quickly through each crate.\n\n"
          + "Visitors are welcome to watch from the old sea wall. The walk from the station takes about twenty "
          + "minutes, and there is a small cafe at the far end that sells coffee, warm bread and a soup of the day. "
          + "On sunny weekends the wall gets crowded, so it is worth coming a little earlier.\n\n"
          + "Winter storms arrive suddenly in this region, so the harbour master posts warnings every morning, and "
          + "visitors are advised to check the forecast before planning a walk along the exposed sea wall. "
          + "The boats stay in port whenever the wind is above force seven.";

    private static final String QUANTUM =
            "Quantum computers use qubits, which can be zero, one, or both at once, to explore many possibilities "
          + "together. Building them is hard, because qubits lose their state when anything disturbs them, so the "
          + "machines are cooled to temperatures colder than outer space.\n\n"
          + "Researchers work on error correction, which spreads one logical qubit over many physical ones. "
          + "Progress is gradual, and each year brings a few more reliable qubits and slightly longer computations "
          + "before the noise wins.\n\n"
          + "For now the most promising uses are simulating molecules and certain optimisation problems, while "
          + "everyday tasks such as browsing the web or editing a document gain nothing from a quantum processor.";

    /** How many of the 64 bits change when {@code before} becomes {@code after}. */
    private static int moved(String before, String after) {
        return SimHash.distance(SimHash.fingerprint(before), SimHash.fingerprint(after));
    }

    // ------------------------------------------------------------------ the recipe is stable

    @Test
    void theSameTextAlwaysGivesTheSameFingerprint() {
        assertEquals(SimHash.fingerprint(HARBOUR), SimHash.fingerprint(HARBOUR));
    }

    @Test
    void aKnownTextHasAKnownFingerprint() {
        // Pins the whole recipe (tokenizer, shingle size, hash function). If this fails the algorithm changed,
        // and every fingerprint already stored in the database no longer matches the ones made from now on.
        assertEquals("1655a34346410f59", SimHash.fingerprint(HARBOUR));
    }

    @Test
    void capitalLettersSpacingAndPunctuationDoNotChangeTheFingerprint() {
        String reformatted = HARBOUR.toUpperCase().replace(". ", " .  ").replace(",", " ;");

        assertEquals(SimHash.fingerprint(HARBOUR), SimHash.fingerprint(reformatted));
    }

    // ------------------------------------------------------------------ similar texts, similar bits

    @Test
    void aTimestampAndAnAdvertMoveOnlyAFewBits() {
        int stamp = moved(HARBOUR, HARBOUR + "\n\nLast updated: 26 Nov 2026");
        int stampAndAdvert = moved(HARBOUR,
                HARBOUR + "\n\nLast updated: 26 Nov 2026, 10:42\nSponsored: try the new pass today");

        assertTrue(stamp <= 10, "a timestamp moved " + stamp + " of 64 bits");
        assertTrue(stampAndAdvert <= 10, "a timestamp and an advert moved " + stampAndAdvert + " of 64 bits");
    }

    @Test
    void replacingOneWordIsNoticedButMovesOnlyAFewBits() {
        int bits = moved(HARBOUR, HARBOUR.replace("mackerel", "sardines"));

        assertTrue(bits >= 1, "a replaced word should move at least one bit, moved " + bits);
        assertTrue(bits <= 8, "one replaced word moved " + bits + " of 64 bits");
    }

    @Test
    void aRewrittenParagraphMovesMoreBitsThanACosmeticChange() {
        String[] mine = HARBOUR.split("\n\n");
        String[] other = QUANTUM.split("\n\n");
        String rewritten = HARBOUR.replace(mine[1], other[1]);   // a third of the page is now about something else

        int cosmetic = moved(HARBOUR, HARBOUR + "\n\nLast updated: 26 Nov 2026, 10:42\nSponsored: try the new pass today");
        int paragraph = moved(HARBOUR, rewritten);

        assertTrue(paragraph > cosmetic, "paragraph moved " + paragraph + " bits, a timestamp and advert " + cosmetic);
        assertTrue(paragraph >= 10, "a rewritten third of the page moved only " + paragraph + " bits");
    }

    @Test
    void anUnrelatedTextDiffersInAboutHalfTheBits() {
        int bits = moved(HARBOUR, QUANTUM);

        assertTrue(bits >= 20 && bits <= 44, "unrelated texts should differ in about 32 of 64 bits, differed in " + bits);
    }

    // ------------------------------------------------------------------ edge cases

    @Test
    void textWithoutWordsHasNoFingerprint() {
        assertNull(SimHash.fingerprint(null));
        assertNull(SimHash.fingerprint(""));
        assertNull(SimHash.fingerprint("   \n\t "));
        assertNull(SimHash.fingerprint(" !!! ... ??? "));
        assertNull(SimHash.fingerprint("• — •"), "bullets and dashes are not words");
    }

    @Test
    void veryShortTextsStillGetAFingerprint() {
        for (String text : List.of("hello", "hello world", "one two three")) {
            String fingerprint = SimHash.fingerprint(text);
            assertNotNull(fingerprint, text);
            assertTrue(fingerprint.matches("[0-9a-f]{16}"), text + " -> " + fingerprint);
        }
        assertNotEquals(SimHash.fingerprint("hello"), SimHash.fingerprint("hello world"));
    }

    @Test
    void wordsKeepLettersMarksAndDigitsTogether() {
        // The second half is Hindi, written as escapes: the vowel signs and the virama are combining
        // marks, and a word must not be cut at them.
        String namaste = "नमस्ते";
        String duniya = "दुनिया";

        assertEquals(List.of("hello", "world", "2026", namaste, duniya),
                SimHash.words("Hello, World! 2026 " + namaste + " " + duniya));
        assertNotNull(SimHash.fingerprint(namaste + " " + duniya));
    }

    // ------------------------------------------------------------------ the text form

    @Test
    void theHexFormIsSixteenDigitsEvenWhenTheTopBitIsSet() {
        assertEquals("0000000000000000", SimHash.toHex(0L));
        assertEquals("ffffffffffffffff", SimHash.toHex(-1L));
        assertEquals("8000000000000000", SimHash.toHex(Long.MIN_VALUE));
        assertEquals(Long.MIN_VALUE, SimHash.parse(SimHash.toHex(Long.MIN_VALUE)));
        assertEquals(-1L, SimHash.parse("ffffffffffffffff"));
    }

    @Test
    void distanceCountsTheBitsThatDiffer() {
        assertEquals(0, SimHash.distance("e39ae3ec12644d42", "e39ae3ec12644d42"));
        assertEquals(1, SimHash.distance("0000000000000000", "0000000000000001"));
        assertEquals(64, SimHash.distance("0000000000000000", "ffffffffffffffff"));
    }
}
