package com.blackbox.emvreader;

/**
 * Plain-JVM checks for the gift card format helper.
 * Not shipped in the APK (build.sh only compiles src/).
 * All numbers below are obviously fake test numbers.
 *
 * Run:
 *   javac -d /tmp/gctest \
 *     src/com/blackbox/emvreader/GiftCard.java \
 *     test/com/blackbox/emvreader/GiftCardTest.java
 *   java -cp /tmp/gctest com.blackbox.emvreader.GiftCardTest
 */
public final class GiftCardTest {

    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("ok " + checks + " - " + what);
    }

    public static void main(String[] args) {
        // Retailer links are official retailer domains, https, no params.
        check(GiftCard.RETAILERS.length == 3, "three retailers listed");
        for (GiftCard.Retailer r : GiftCard.RETAILERS) {
            check(r.url.startsWith("https://"), r.name + " link is https");
            check(!r.url.contains("?") && !r.url.contains("="),
                    r.name + " link has no pre-fill parameters");
        }
        check(GiftCard.RETAILERS[0].url.equals("https://www.giftcards.com.au/CheckBalance"),
                "Coles Group official balance page");
        check(GiftCard.RETAILERS[1].url.equals("https://giftcards.woolworths.com.au/check-balance"),
                "Woolworths Group official balance page");
        check(GiftCard.RETAILERS[2].url.equals("https://www.westfield.com.au/giftcards"),
                "Westfield official gift card page");

        // Digit extraction / grouping.
        check(GiftCard.digitsOnly("1234 5678-9012").equals("123456789012"),
                "spaces and dashes stripped");
        check(GiftCard.digitsOnly(null).equals(""), "null becomes empty");
        check(GiftCard.digitsOnly("no digits").equals(""), "letters stripped");
        check(GiftCard.grouped("123456789012").equals("1234 5678 9012"),
                "grouped in fours");

        // Masking shows last 4 only.
        String fake = "12345678901234567"; // 17 fake digits
        String m = GiftCard.masked(fake);
        check(m.endsWith("4567"), "mask keeps last 4");
        check(!m.contains("1234") && !m.contains("567890"),
                "mask hides everything except last 4");
        check(GiftCard.masked("").equals("(nothing entered)"), "empty mask");
        check(GiftCard.masked("123").equals("••••"), "short number fully masked");

        // Luhn: classic textbook example 79927398713 passes.
        check(GiftCard.luhnOk("79927398713"), "Luhn passes on textbook example");
        check(!GiftCard.luhnOk("79927398714"), "Luhn fails when last digit changed");
        check(!GiftCard.luhnOk(""), "Luhn fails on empty");

        // Feedback: masked, warns but never blocks, never echoes secrets.
        GiftCard.Retailer coles = GiftCard.RETAILERS[0];
        String fb = GiftCard.feedback(coles, "1234 5678 9012 3456 7", "9876");
        check(fb.contains("4567") && !fb.contains("12345678901234567")
                && !fb.contains("1234 5678"), "feedback masks the number");
        check(!fb.contains("9876"), "feedback never echoes the PIN");
        check(fb.contains("17") && fb.contains("matches"),
                "17-digit Coles length recognised");
        check(fb.contains("never sends"), "feedback states nothing is sent");

        String shortFb = GiftCard.feedback(coles, "123456", "");
        check(shortFb.contains("warning") || shortFb.contains("Heads up"),
                "wrong length is a warning, not a block");
        check(shortFb.contains("No PIN"), "missing PIN noted");

        String emptyFb = GiftCard.feedback(coles, "", "");
        check(emptyFb.contains("No card number"), "empty input handled");

        System.out.println("All " + checks + " gift card checks passed.");
    }
}
