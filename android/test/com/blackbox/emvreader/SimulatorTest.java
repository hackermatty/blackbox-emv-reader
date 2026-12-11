package com.blackbox.emvreader;

/**
 * Plain-JVM checks for the fictional test-card simulator.
 * Not shipped in the APK (build.sh only compiles src/).
 *
 * Run:
 *   javac -cp $ANDROID_HOME/platforms/android-35/android.jar -d /tmp/simtest \
 *     src/com/blackbox/emvreader/Emv.java \
 *     src/com/blackbox/emvreader/EmvTags.java \
 *     src/com/blackbox/emvreader/Simulator.java \
 *     test/com/blackbox/emvreader/SimulatorTest.java
 *   java -cp /tmp/simtest:$ANDROID_HOME/platforms/android-35/android.jar \
 *     com.blackbox.emvreader.SimulatorTest
 */
public final class SimulatorTest {

    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("ok " + checks + " - " + what);
    }

    public static void main(String[] args) {
        Simulator sim = new Simulator("12.50");
        check(sim.stepCount() == 7, "seven steps (PPSE, AID, GPO, 3 records, GENERATE AC)");

        String all = sim.all();
        check(all.contains("FICTIONAL"), "labelled fictional");
        check(all.contains("TEST/CARDHOLDER"), "fictional cardholder name present");
        check(all.contains("TEST VISA"), "fictional application label present");
        check(!all.contains(Simulator.TEST_PAN),
                "test PAN never appears unmasked anywhere in simulator output");
        check(!all.contains(Simulator.TEST_TRACK2_HEX),
                "test track 2 never appears unmasked anywhere in simulator output");
        check(all.contains("MASKED") && all.contains("1111"),
                "test PAN renders masked with last 4, like a real card");
        check(all.contains("XXXXXXXXXXXX1111"),
                "displayed response hex has the PAN redacted");
        check(Simulator.TEST_TRACK2_HEX.length() % 2 == 0
                        && all.contains("XXXXXXXXXXXXXXXXXXXXXXXXXXXX1111"),
                "displayed response hex has the whole track 2 redacted");
        check(all.contains("000000001250"), "amount $12.50 encoded as 12 BCD digits of cents");
        check(all.contains("$12.50 AUD"), "amount shown in plain English");
        check(all.contains("DEADDEADDEADDEAD"), "clearly dummy cryptogram value shown");
        check(all.contains("secret key") && all.contains("NEVER leaves"),
                "GENERATE AC step explains the secret key never leaves the card");
        check(all.contains("cannot be turned into a working"),
                "explains why read data cannot clone a card");
        check(all.contains("Nothing was transmitted"),
                "states nothing was transmitted");

        String[] titles = {"SELECT PPSE", "SELECT AID", "GET PROCESSING OPTIONS",
                "READ RECORD file 1, record 1", "READ RECORD file 1, record 2",
                "READ RECORD file 2, record 1", "GENERATE AC"};
        for (int i = 0; i < titles.length; i++) {
            String step = sim.step(i);
            check(step.contains(titles[i]), "step " + (i + 1) + " is " + titles[i]);
            check(step.contains("Status word: 9000"),
                    "step " + (i + 1) + " response decodes with success status");
            check(!step.contains(Simulator.TEST_PAN),
                    "step " + (i + 1) + " contains no unmasked PAN");
        }

        // Amount parsing.
        check(Simulator.parseAmountCents("25") == 2500, "whole dollars parse");
        check(Simulator.parseAmountCents("$1,234.5") == 123450, "$, comma and 1dp parse");
        check(Simulator.parseAmountCents("0.01") == 1, "one cent parses");
        for (String bad : new String[]{"", "abc", "0", "0.00", "-5", "1.234", "99999999"}) {
            boolean threw = false;
            try {
                Simulator.parseAmountCents(bad);
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "rejects bad amount \"" + bad + "\"");
        }

        // Existing decoder masking still applies to a record like the simulator's.
        String decoded = Emv.decodePastedHex(
                "701C5A0841111111111111115F200F544553542F43415244484F4C4445529000");
        check(!decoded.contains(Simulator.TEST_PAN) && decoded.contains("MASKED"),
                "paste-hex decoder still masks the PAN");

        System.out.println("ALL " + checks + " CHECKS PASSED");
    }
}
