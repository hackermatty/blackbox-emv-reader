package com.blackbox.emvreader;

/**
 * Gift card balance checker helper — manual and local only.
 *
 * Shopping-centre / supermarket gift cards usually have printed numbers
 * and a magstripe, no chip, so there is nothing to tap. This class only
 * checks the FORMAT of a number the user typed (digits, length, Luhn
 * typo check) and produces a masked summary. It never stores, logs or
 * transmits the number or PIN, and it never contacts a retailer.
 * Balance checking itself happens on the retailer's official page,
 * opened in the phone's browser, where the user types the details
 * themselves. Nothing is pre-filled via URL parameters.
 *
 * Pure Java, no Android imports, so it is unit-testable on the JVM.
 */
public final class GiftCard {

    private GiftCard() {}

    /** A retailer whose official balance-check page we link to. */
    public static final class Retailer {
        public final String name;
        public final String url;
        /** Plain-English note: what the official page asks for. */
        public final String note;
        /** Typical card-number length in digits, or 0 if it varies. */
        public final int typicalLength;

        Retailer(String name, String url, String note, int typicalLength) {
            this.name = name;
            this.url = url;
            this.note = note;
            this.typicalLength = typicalLength;
        }
    }

    /**
     * Official balance-check pages, verified 2026-12-12. Retailers may
     * move these pages; if a link stops working, go to the retailer's
     * own website and follow its gift-card links rather than trusting
     * a search-ad or third-party "balance checker" site.
     */
    public static final Retailer[] RETAILERS = {
        new Retailer(
            "Coles Group (Coles, Kmart, Target, Myer)",
            "https://www.giftcards.com.au/CheckBalance",
            "Official Coles Group page. It asks for the 17-digit card "
                + "number and the 4-digit access PIN printed on the card.",
            17),
        new Retailer(
            "Woolworths Group (Woolworths, BIG W, Dan Murphy's, BWS)",
            "https://giftcards.woolworths.com.au/check-balance",
            "Official Woolworths Group page. It asks for the card number "
                + "and access code. (On 2026-12-12 this page was showing "
                + "a temporary outage notice — try again later, or ask "
                + "in store.)",
            19),
        new Retailer(
            "Westfield (shopping centre gift card)",
            "https://www.westfield.com.au/giftcards",
            "Official Westfield page. It asks for the gift card number "
                + "and the reference number (not a PIN).",
            0),
    };

    /** Keep only the digits 0-9 from whatever was typed/pasted. */
    public static String digitsOnly(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    /** Group digits in fours for readability: 1234 5678 9012. */
    public static String grouped(String digits) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && i % 4 == 0) sb.append(' ');
            sb.append(digits.charAt(i));
        }
        return sb.toString();
    }

    /** Masked form showing only the last 4 digits. */
    public static String masked(String digits) {
        if (digits.length() <= 4) return digits.isEmpty() ? "(nothing entered)" : "••••";
        StringBuilder sb = new StringBuilder();
        int hidden = digits.length() - 4;
        for (int i = 0; i < hidden; i++) {
            if (i > 0 && i % 4 == 0) sb.append(' ');
            sb.append('•');
        }
        if (hidden % 4 != 0) sb.append(' ');
        sb.append(digits.substring(hidden));
        return sb.toString();
    }

    /**
     * Luhn checksum, used only as a typo warning. Some gift cards do
     * not use Luhn at all, so a failure is a warning, never a block.
     */
    public static boolean luhnOk(String digits) {
        if (digits.length() < 2) return false;
        int sum = 0;
        boolean dbl = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (dbl) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            dbl = !dbl;
        }
        return sum % 10 == 0;
    }

    /**
     * Plain-English format feedback for a typed card number + PIN.
     * Never includes the full number or the PIN in its output.
     */
    public static String feedback(Retailer retailer, String rawNumber, String rawPin) {
        String digits = digitsOnly(rawNumber);
        String pin = digitsOnly(rawPin);
        StringBuilder sb = new StringBuilder();
        sb.append("Card: ").append(masked(digits)).append('\n');
        if (digits.isEmpty()) {
            sb.append("No card number entered yet. Type the printed number "
                    + "from the card (spaces are fine).\n");
            return sb.toString();
        }
        sb.append("Digits entered: ").append(digits.length()).append('\n');
        if (retailer != null && retailer.typicalLength > 0) {
            if (digits.length() == retailer.typicalLength) {
                sb.append("Length matches a typical ").append(retailer.name)
                        .append(" card (").append(retailer.typicalLength)
                        .append(" digits).\n");
            } else {
                sb.append("Heads up: ").append(retailer.name)
                        .append(" cards are usually ").append(retailer.typicalLength)
                        .append(" digits. Double-check you typed the whole number — "
                                + "but some card types differ, so this is only a warning.\n");
            }
        } else if (digits.length() < 12 || digits.length() > 19) {
            sb.append("Heads up: most gift card numbers are 12–19 digits. "
                    + "Double-check the number — this is only a warning.\n");
        } else {
            sb.append("Length looks plausible for a gift card number.\n");
        }
        if (luhnOk(digits)) {
            sb.append("Checksum (Luhn) passes — no obvious typo.\n");
        } else {
            sb.append("Checksum (Luhn) does not pass. That can mean a typo, "
                    + "but some gift cards don't use this checksum at all, "
                    + "so it does not prove the number is wrong.\n");
        }
        if (pin.isEmpty()) {
            sb.append("No PIN/access code entered. Most official pages ask "
                    + "for the short code printed on the card as well.\n");
        } else {
            sb.append("PIN/access code entered (").append(pin.length())
                    .append(" digits, hidden). It is not stored or sent anywhere.\n");
        }
        sb.append("Next: tap \"Open official balance check\", then type the "
                + "number and code into the retailer's own page yourself. "
                + "This app never sends them anywhere. Tap Clear when you "
                + "are done so the number is wiped from the screen.");
        return sb.toString();
    }
}
