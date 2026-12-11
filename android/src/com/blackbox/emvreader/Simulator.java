package com.blackbox.emvreader;

import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * In-app EMV test-card simulator — educational, fictional data only.
 *
 * Safety boundary (non-negotiable):
 *  - This is pure software simulation inside the app. It never transmits
 *    anything over NFC, has no host-card-emulation service, and cannot
 *    talk to a real terminal or a real card.
 *  - Every value here is made up: a well-known industry test PAN
 *    (masked in every output, exactly like a real card), the cardholder
 *    name "TEST/CARDHOLDER", and a clearly dummy cryptogram.
 *  - It accepts no card data as input — the only input is the simulated
 *    purchase amount — so there is nothing real to store or replay.
 *  - The final GENERATE AC step is explained, not performed: a real
 *    cryptogram is computed inside a real card with a secret key that
 *    never leaves the card, which is why reading a card cannot clone it.
 */
final class Simulator {

    /** Well-known fictional test PAN. Always rendered masked. */
    static final String TEST_PAN = "4111111111111111";
    /** Fictional Track 2 equivalent data built from the test PAN. */
    static final String TEST_TRACK2_HEX = TEST_PAN + "D30122010000000F";

    private static final String TEST_AID = "A0000000031010"; // Visa-style test AID

    private final long amountCents;
    private final String dateYyMmDd;
    private final byte[] unpredictableNumber = new byte[4];
    private final List<String> steps = new ArrayList<>();

    /**
     * @param amountText simulated amount in dollars, e.g. "25.00"
     * @throws IllegalArgumentException if the amount is not a sane value
     */
    Simulator(String amountText) {
        this.amountCents = parseAmountCents(amountText);
        this.dateYyMmDd = new SimpleDateFormat("yyMMdd", Locale.ROOT).format(new Date());
        new SecureRandom().nextBytes(unpredictableNumber);
        buildSteps();
    }

    int stepCount() {
        return steps.size();
    }

    /** Text for one step (0-based). */
    String step(int index) {
        return steps.get(index);
    }

    /** Intro plus every step, for "Run all". */
    String all() {
        StringBuilder sb = new StringBuilder(intro());
        for (String s : steps) sb.append('\n').append(s);
        return sb.toString();
    }

    static String intro() {
        return "SIMULATED TEST CARD — FICTIONAL DATA ONLY\n"
                + "This walks through a made-up contactless purchase entirely inside the app.\n"
                + "Nothing is sent over NFC, no real card is involved, and the card number,\n"
                + "name and cryptogram below are invented test values (number shown masked,\n"
                + "same as a real card). Tap \"Next step\" to walk the exchange one command\n"
                + "at a time, exactly as a shop terminal and a card would talk.\n";
    }

    // ------------------------------------------------------------- amount

    static long parseAmountCents(String text) {
        if (text == null) throw new IllegalArgumentException("Enter an amount first.");
        String t = text.trim().replace("$", "").replace(",", "").replace(" ", "");
        if (!t.matches("\\d{1,7}(\\.\\d{1,2})?")) {
            throw new IllegalArgumentException(
                    "Amount must look like 25 or 25.50 (dollars and cents).");
        }
        int dot = t.indexOf('.');
        long dollars = Long.parseLong(dot < 0 ? t : t.substring(0, dot));
        long cents = 0;
        if (dot >= 0) {
            String frac = t.substring(dot + 1);
            cents = Long.parseLong(frac) * (frac.length() == 1 ? 10 : 1);
        }
        long total = dollars * 100 + cents;
        if (total <= 0) throw new IllegalArgumentException("Amount must be more than $0.00.");
        return total;
    }

    private String amountDisplay() {
        return String.format(Locale.ROOT, "$%d.%02d AUD", amountCents / 100, amountCents % 100);
    }

    /** EMV numeric amount: 6 bytes, 12 BCD digits of cents. */
    private String amountBcdHex() {
        return String.format(Locale.ROOT, "%012d", amountCents);
    }

    // -------------------------------------------------------- TLV helpers

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static byte[] tlv(String tagHex, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] tag = Emv.hexToBytes(tagHex);
        out.write(tag, 0, tag.length);
        if (value.length < 0x80) {
            out.write(value.length);
        } else {
            out.write(0x81);
            out.write(value.length);
        }
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static byte[] tlvHex(String tagHex, String valueHex) {
        return tlv(tagHex, Emv.hexToBytes(valueHex));
    }

    private static byte[] tlvAscii(String tagHex, String text) {
        try {
            return tlv(tagHex, text.getBytes("US-ASCII"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] withSuccess(byte[] body) {
        return concat(body, new byte[]{(byte) 0x90, 0x00});
    }

    /**
     * Hex for display. Even though the data is fictional, the test PAN and
     * track data are redacted here too, so no output of this app ever shows
     * a full card number — simulated or real.
     */
    static String displayHex(byte[] b) {
        String hex = Emv.bytesToHex(b);
        hex = hex.replace(TEST_TRACK2_HEX, "XXXXXXXXXXXXXXXXXXXXXXXXXXXX1111");
        hex = hex.replace(TEST_PAN, "XXXXXXXXXXXX1111");
        return hex;
    }

    private String stepText(int n, String title, String plainEnglish,
                            byte[] command, String commandBreakdown, byte[] response) {
        StringBuilder sb = new StringBuilder();
        sb.append("---- STEP ").append(n).append(" of 7: ").append(title).append(" ----\n");
        sb.append(plainEnglish).append("\n\n");
        sb.append("Terminal sends (simulated command APDU):\n  ")
                .append(displayHex(command)).append('\n');
        sb.append(commandBreakdown).append("\n\n");
        sb.append("Test card replies (simulated response, card number redacted):\n  ")
                .append(displayHex(response)).append("\n\n");
        sb.append("Decoded:\n").append(Emv.decodeResponse(response));
        return sb.toString();
    }

    // ------------------------------------------------------------- steps

    private void buildSteps() {
        String unHex = Emv.bytesToHex(unpredictableNumber);
        String dateDisplay = "20" + dateYyMmDd.substring(0, 2) + "-"
                + dateYyMmDd.substring(2, 4) + "-" + dateYyMmDd.substring(4, 6);

        // 1. SELECT PPSE -------------------------------------------------
        byte[] ppseName;
        try {
            ppseName = "2PAY.SYS.DDF01".getBytes("US-ASCII");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        byte[] cmd1 = concat(Emv.hexToBytes("00A40400"),
                new byte[]{(byte) ppseName.length}, ppseName, new byte[]{0x00});
        byte[] resp1 = withSuccess(tlv("6F", concat(
                tlv("84", ppseName),
                tlv("A5", tlv("BF0C", tlv("61", concat(
                        tlvHex("4F", TEST_AID),
                        tlvAscii("50", "TEST VISA"),
                        tlvHex("87", "01"))))))));
        steps.add(stepText(1, "SELECT PPSE — \"what payment apps are on this card?\"",
                "The terminal first asks the card's contactless directory (the PPSE,\n"
                        + "\"2PAY.SYS.DDF01\") which payment applications it holds. Our fictional\n"
                        + "test card lists one: a Visa-style test application, priority 1.",
                cmd1,
                "  00 A4        SELECT command\n"
                        + "  04 00        select by name, first/only occurrence\n"
                        + "  0E           14 bytes of data follow\n"
                        + "  325041592E5359532E4444463031\n"
                        + "               ASCII for \"2PAY.SYS.DDF01\"\n"
                        + "  00           Le: send back up to 256 bytes",
                resp1));

        // 2. SELECT AID --------------------------------------------------
        byte[] aid = Emv.hexToBytes(TEST_AID);
        byte[] cmd2 = concat(Emv.hexToBytes("00A40400"),
                new byte[]{(byte) aid.length}, aid, new byte[]{0x00});
        // PDOL: the shopping list of data the card wants from the terminal.
        String pdol = "9F6604"   // terminal transaction qualifiers, 4 bytes
                + "9F0206"        // amount authorised, 6 bytes
                + "9F1A02"        // terminal country code, 2 bytes
                + "5F2A02"        // transaction currency code, 2 bytes
                + "9A03"          // transaction date, 3 bytes
                + "9C01"          // transaction type, 1 byte
                + "9F3704";       // unpredictable number, 4 bytes
        byte[] resp2 = withSuccess(tlv("6F", concat(
                tlvHex("84", TEST_AID),
                tlv("A5", concat(
                        tlvAscii("50", "TEST VISA"),
                        tlvAscii("5F2D", "en"),
                        tlvHex("9F38", pdol))))));
        steps.add(stepText(2, "SELECT AID — \"open the payment application\"",
                "The terminal picks the application by its AID (" + TEST_AID + ", a\n"
                        + "Visa-style test AID). The card answers with its label and its PDOL:\n"
                        + "the list of facts it wants about this purchase before it will proceed\n"
                        + "(amount, country, currency, date, and a random \"unpredictable number\"\n"
                        + "the terminal makes up fresh each time).",
                cmd2,
                "  00 A4        SELECT command\n"
                        + "  04 00        select by name, first/only occurrence\n"
                        + "  07           7 bytes of data follow\n"
                        + "  " + TEST_AID + "\n"
                        + "               the application identifier (AID)\n"
                        + "  00           Le: send back up to 256 bytes",
                resp2));

        // 3. GET PROCESSING OPTIONS --------------------------------------
        String pdolData = "36000000"          // TTQ: contactless, online PIN capable etc.
                + amountBcdHex()               // amount authorised
                + "0036"                       // terminal country: Australia (036)
                + "0036"                       // currency: AUD (036)
                + dateYyMmDd                   // transaction date
                + "00"                         // transaction type: purchase
                + unHex;                       // unpredictable number (fresh random)
        byte[] pdolDataBytes = Emv.hexToBytes(pdolData);
        byte[] cmd3 = concat(Emv.hexToBytes("80A80000"),
                new byte[]{(byte) (pdolDataBytes.length + 2), (byte) 0x83,
                        (byte) pdolDataBytes.length},
                pdolDataBytes, new byte[]{0x00});
        // AIP 5C00 + AFL: SFI 1 records 1-2, SFI 2 record 1.
        byte[] resp3 = withSuccess(tlv("77", concat(
                tlvHex("82", "5C00"),
                tlvHex("94", "0801020010010100"))));
        steps.add(stepText(3, "GET PROCESSING OPTIONS — \"here is the purchase, what do I read?\"",
                "The terminal sends exactly what the PDOL asked for: " + amountDisplay()
                        + ", Australia/AUD,\n"
                        + "today's date (" + dateDisplay + "), and a fresh random unpredictable number\n"
                        + "(" + unHex + "). That random number matters later: it stops anyone replaying\n"
                        + "an old transaction, because the card's answer is tied to this number.\n"
                        + "The card replies with its capabilities (AIP) and the AFL — the map of\n"
                        + "which records the terminal should read next: file 1 records 1-2,\n"
                        + "and file 2 record 1.",
                cmd3,
                "  80 A8        GET PROCESSING OPTIONS command\n"
                        + "  00 00        no parameters\n"
                        + "  " + String.format(Locale.ROOT, "%02X", pdolDataBytes.length + 2)
                        + "           " + (pdolDataBytes.length + 2) + " bytes of data follow\n"
                        + "  83 " + String.format(Locale.ROOT, "%02X", pdolDataBytes.length)
                        + "        command template wrapping the PDOL data\n"
                        + "  36000000     terminal transaction qualifiers\n"
                        + "  " + amountBcdHex() + "  amount authorised (" + amountDisplay() + ")\n"
                        + "  0036         terminal country: Australia\n"
                        + "  0036         currency: AUD\n"
                        + "  " + dateYyMmDd + "       transaction date (" + dateDisplay + ")\n"
                        + "  00           transaction type: purchase\n"
                        + "  " + unHex + "     unpredictable number (random, this tap only)\n"
                        + "  00           Le: send back up to 256 bytes",
                resp3));

        // 4. READ RECORD SFI 1 record 1 ----------------------------------
        byte[] cmd4 = Emv.hexToBytes("00B2010C00");
        byte[] resp4 = withSuccess(tlv("70", concat(
                tlvHex("57", TEST_TRACK2_HEX),
                tlvHex("5A", TEST_PAN),
                tlvHex("5F24", "301231"),
                tlvAscii("5F20", "TEST/CARDHOLDER"),
                tlvHex("5F34", "01"))));
        steps.add(stepText(4, "READ RECORD file 1, record 1 — the card's identity details",
                "Following the AFL map, the terminal reads the first record: the fictional\n"
                        + "test card number (masked here, as always), expiry 2030-12-31, and the\n"
                        + "cardholder name \"TEST/CARDHOLDER\". Note what is NOT here: no PIN, and\n"
                        + "no secret key. These details identify the account, but on their own\n"
                        + "they cannot approve a payment — that is the whole point of the chip.",
                cmd4,
                "  00 B2        READ RECORD command\n"
                        + "  01           record number 1\n"
                        + "  0C           file (SFI) 1, read a single record\n"
                        + "  00           Le: send back up to 256 bytes",
                resp4));

        // 5. READ RECORD SFI 1 record 2 ----------------------------------
        byte[] cmd5 = Emv.hexToBytes("00B2020C00");
        String cdol1 = "9F0206" + "9F0306" + "9505" + "9A03" + "9C01" + "5F2A02" + "9F3704";
        byte[] resp5 = withSuccess(tlv("70", concat(
                tlvHex("8E", "000000000000000042031E03021F00"),
                tlvHex("9F0D", "B8500C0000"),
                tlvHex("9F0E", "0010000000"),
                tlvHex("9F0F", "B8500C0000"),
                tlvHex("8C", cdol1))));
        steps.add(stepText(5, "READ RECORD file 1, record 2 — the card's rules",
                "The second record holds the card's rulebook: how the cardholder is verified\n"
                        + "(CVM list — for a tap like this, usually no PIN under the contactless\n"
                        + "limit), the issuer's action codes (when to decline, when to go online),\n"
                        + "and CDOL1 — the list of purchase facts the card will want in the final\n"
                        + "step before it produces its cryptogram.",
                cmd5,
                "  00 B2        READ RECORD command\n"
                        + "  02           record number 2\n"
                        + "  0C           file (SFI) 1, read a single record\n"
                        + "  00           Le: send back up to 256 bytes",
                resp5));

        // 6. READ RECORD SFI 2 record 1 ----------------------------------
        byte[] cmd6 = Emv.hexToBytes("00B2011400");
        byte[] resp6 = withSuccess(tlv("70", concat(
                tlvHex("5F28", "0036"),
                tlvHex("9F42", "0036"),
                tlvHex("9F07", "FF00"),
                tlvHex("9F08", "0096"),
                tlvHex("8F", "01"),
                tlvHex("9F10", "06010A03A00000"))));
        steps.add(stepText(6, "READ RECORD file 2, record 1 — issuer details",
                "The last record on the AFL map: issuer country and currency (Australia/AUD),\n"
                        + "what the application may be used for, its version, and issuer data the\n"
                        + "bank uses to check the transaction later. Still no secrets — everything\n"
                        + "read so far is information the card is happy to hand to any terminal.",
                cmd6,
                "  00 B2        READ RECORD command\n"
                        + "  01           record number 1\n"
                        + "  14           file (SFI) 2, read a single record\n"
                        + "  00           Le: send back up to 256 bytes",
                resp6));

        // 7. GENERATE AC (simulated explanation only) --------------------
        String cdol1Data = amountBcdHex()      // amount authorised
                + "000000000000"               // amount, other (cashback etc.)
                + "0000000000"                 // terminal verification results
                + dateYyMmDd                   // transaction date
                + "00"                         // transaction type: purchase
                + "0036"                       // currency: AUD
                + unHex;                       // unpredictable number (same one as step 3)
        byte[] cdol1Bytes = Emv.hexToBytes(cdol1Data);
        byte[] cmd7 = concat(Emv.hexToBytes("80AE8000"),
                new byte[]{(byte) cdol1Bytes.length}, cdol1Bytes, new byte[]{0x00});
        // Dummy cryptogram: deliberately obvious, computed from nothing.
        String dummyCryptogram = "DEADDEADDEADDEAD";
        byte[] resp7 = withSuccess(tlv("77", concat(
                tlvHex("9F27", "80"),
                tlvHex("9F36", "0007"),
                tlvHex("9F26", dummyCryptogram),
                tlvHex("9F10", "06010A03A00000"))));
        steps.add(stepText(7, "GENERATE AC — the card proves itself (simulated)",
                "This is the step that makes chip cards un-cloneable, so read this one slowly.\n"
                        + "The terminal sends the CDOL1 facts (" + amountDisplay()
                        + ", date, currency, and that\n"
                        + "same random unpredictable number from step 3) and asks for an ARQC —\n"
                        + "\"go online and let the bank decide\". Inside a real card, a secret key\n"
                        + "that NEVER leaves the chip mixes those facts with a transaction counter\n"
                        + "(ATC, here a fictional 0007 — it counts up every purchase) and produces\n"
                        + "a one-off cryptogram. The bank, which knows the same secret, checks it.\n"
                        + "Change the amount, the date or the random number and the cryptogram is\n"
                        + "wrong. Replay an old one and the counter/random number give it away.\n"
                        + "That is why everything read in steps 1-6 cannot be turned into a working\n"
                        + "copy of a card: the one ingredient that matters is never readable.\n"
                        + "Here the cryptogram is a labelled dummy (" + dummyCryptogram
                        + ") computed from\n"
                        + "nothing, this command is never sent anywhere, and no real card could\n"
                        + "ever be impersonated by this simulation. A real terminal would now send\n"
                        + "the ARQC to the bank online and wait for approve/decline.",
                cmd7,
                "  80 AE        GENERATE AC command (shown for education — never sent)\n"
                        + "  80           P1: requesting an ARQC (online authorisation)\n"
                        + "  00           P2: no parameters\n"
                        + "  " + String.format(Locale.ROOT, "%02X", cdol1Bytes.length)
                        + "           " + cdol1Bytes.length + " bytes of CDOL1 data follow\n"
                        + "  " + amountBcdHex() + "  amount authorised (" + amountDisplay() + ")\n"
                        + "  000000000000 amount, other (none)\n"
                        + "  0000000000   terminal verification results (nothing failed)\n"
                        + "  " + dateYyMmDd + "       transaction date (" + dateDisplay + ")\n"
                        + "  00           transaction type: purchase\n"
                        + "  0036         currency: AUD\n"
                        + "  " + unHex + "     unpredictable number (same as step 3)\n"
                        + "  00           Le: send back up to 256 bytes",
                resp7)
                + "\nSimulation complete. Fictional card, fictional purchase of "
                + amountDisplay() + ".\n"
                + "Nothing was transmitted, charged, written or stored.\n");
    }
}
