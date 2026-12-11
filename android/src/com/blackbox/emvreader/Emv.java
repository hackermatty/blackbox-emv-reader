package com.blackbox.emvreader;

import android.nfc.tech.IsoDep;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Read-only EMV reader + TLV decoder.
 *
 * Safety boundary (non-negotiable): this class only ever sends
 *   SELECT (PPSE/PSE and an AID), GET PROCESSING OPTIONS, READ RECORD,
 *   and GET RESPONSE (to collect a 61xx response).
 * It never writes to, clones, emulates or relays a payment card.
 * No PIN commands, no GENERATE AC, no issuer scripts.
 * PAN (5A), Track 2 (57, 9F6B) and Track 1 discretionary data (9F1F)
 * are masked in every report this class produces. Raw response hex is
 * never included in a report, because it would contain the full PAN.
 */
final class Emv {

    private Emv() {}

    // ---------------------------------------------------------------- hex

    static String cleanHex(String s) {
        return s.replaceAll("(?i)0x", "").replaceAll("[^0-9a-fA-F]", "").toUpperCase(Locale.ROOT);
    }

    static byte[] hexToBytes(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    static String bytesToHex(byte[] b) {
        return bytesToHex(b, 0, b.length);
    }

    static String bytesToHex(byte[] b, int off, int len) {
        StringBuilder sb = new StringBuilder(len * 2);
        for (int i = off; i < off + len && i < b.length; i++) {
            sb.append(String.format(Locale.ROOT, "%02X", b[i] & 0xFF));
        }
        return sb.toString();
    }

    private static String asciiOf(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length);
        for (byte x : b) {
            int v = x & 0xFF;
            sb.append(v >= 32 && v < 127 ? (char) v : '.');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------- masking

    private static boolean isSensitive(String tag) {
        return tag.equals("5A") || tag.equals("57") || tag.equals("9F6B") || tag.equals("9F1F");
    }

    private static String maskValue(String tag, byte[] val) {
        if (!isSensitive(tag)) return null;
        String digits = bytesToHex(val).replaceAll("F+$", "");
        String last4 = digits.length() >= 4 ? digits.substring(digits.length() - 4) : digits;
        return "MASKED  \u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022 "
                + last4 + "  (" + digits.length() + " digits, full value hidden)";
    }

    // ------------------------------------------------------------ explain

    private static final Map<String, String> KNOWN_AIDS = new HashMap<>();
    static {
        KNOWN_AIDS.put("A0000000031010", "Visa Credit/Debit");
        KNOWN_AIDS.put("A0000000032010", "Visa Electron");
        KNOWN_AIDS.put("A0000000033010", "Visa Interlink");
        KNOWN_AIDS.put("A0000000041010", "Mastercard Credit/Debit");
        KNOWN_AIDS.put("A0000000043060", "Maestro");
        KNOWN_AIDS.put("A0000000044010", "Mastercard US Maestro");
        KNOWN_AIDS.put("A000000025010801", "American Express");
        KNOWN_AIDS.put("A0000000651010", "JCB");
        KNOWN_AIDS.put("A000000333010101", "UnionPay Credit");
        KNOWN_AIDS.put("A000000333010102", "UnionPay Debit");
        KNOWN_AIDS.put("A0000001523010", "Discover");
        KNOWN_AIDS.put("A0000003841001", "eftpos (Australia)");
        KNOWN_AIDS.put("325041592E5359532E4444463031", "PPSE directory (2PAY.SYS.DDF01)");
        KNOWN_AIDS.put("315041592E5359532E4444463031", "PSE directory (1PAY.SYS.DDF01)");
    }

    static String schemeName(String aidHex) {
        String exact = KNOWN_AIDS.get(aidHex);
        if (exact != null) return exact;
        // Fall back to the registered application provider identifier (RID).
        if (aidHex.startsWith("A000000003")) return "Visa";
        if (aidHex.startsWith("A000000004")) return "Mastercard";
        if (aidHex.startsWith("A000000025")) return "American Express";
        if (aidHex.startsWith("A000000065")) return "JCB";
        if (aidHex.startsWith("A000000333")) return "UnionPay";
        if (aidHex.startsWith("A000000152")) return "Discover";
        if (aidHex.startsWith("A000000384")) return "eftpos (Australia)";
        return null;
    }

    private static String explain(String tag, byte[] val) {
        String h = bytesToHex(val);
        String a = asciiOf(val);
        switch (tag) {
            case "84": case "4F": case "9F06": {
                String scheme = schemeName(h);
                return (scheme != null ? scheme + " \u2014 " : "") + "AID " + h;
            }
            case "50": case "9F12": case "5F20": case "5F2D":
                return "\"" + a.trim() + "\"";
            case "5F24": case "5F25":
                if (h.length() == 6) {
                    return "20" + h.substring(0, 2) + "-" + h.substring(2, 4) + "-" + h.substring(4, 6);
                }
                return "";
            case "82": {
                if (val.length < 2) return "";
                int v = ((val[0] & 0xFF) << 8) | (val[1] & 0xFF);
                List<String> bits = new ArrayList<>();
                if ((v & 0x4000) != 0) bits.add("offline static data authentication");
                if ((v & 0x2000) != 0) bits.add("offline dynamic data authentication");
                if ((v & 0x1000) != 0) bits.add("cardholder verification supported");
                if ((v & 0x0800) != 0) bits.add("terminal risk management to be performed");
                if ((v & 0x0400) != 0) bits.add("issuer authentication supported");
                if ((v & 0x0200) != 0) bits.add("on-device CVM supported");
                if ((v & 0x0100) != 0) bits.add("combined DDA / cryptogram generation");
                return bits.isEmpty() ? "no AIP features flagged" : String.join(", ", bits);
            }
            case "94": {
                List<String> recs = new ArrayList<>();
                for (int i = 0; i + 3 < val.length; i += 4) {
                    recs.add("SFI " + ((val[i] & 0xFF) >> 3)
                            + ", records " + (val[i + 1] & 0xFF) + "\u2013" + (val[i + 2] & 0xFF)
                            + ", " + (val[i + 3] & 0xFF) + " offline-auth record(s)");
                }
                return String.join("; ", recs);
            }
            case "9F27": {
                if (val.length < 1) return "";
                switch (val[0] & 0xC0) {
                    case 0x00: return "AAC \u2014 transaction declined offline";
                    case 0x40: return "TC \u2014 approved offline";
                    case 0x80: return "ARQC \u2014 go online for authorisation";
                    default: return "cryptogram type byte " + h;
                }
            }
            case "88":
                return val.length >= 1 ? "SFI " + (val[0] & 0xFF) : "";
            case "87":
                if (val.length < 1) return "";
                return "priority " + (val[0] & 0x0F)
                        + ((val[0] & 0x80) != 0 ? ", confirmation required" : "");
            case "5F28": case "9F1A": case "5F2A": case "9F42":
                if (h.equals("0036")) return "Australia / AUD (036)";
                return "numeric code " + h.replaceFirst("^0+", "");
            case "9F38": case "8C": case "8D": {
                // Data object list: tag/length pairs the card wants filled in.
                List<String> items = new ArrayList<>();
                int i = 0;
                while (i < val.length) {
                    int start = i;
                    StringBuilder t = new StringBuilder(
                            String.format(Locale.ROOT, "%02X", val[i++] & 0xFF));
                    if ((val[start] & 0x1F) == 0x1F) {
                        while (i < val.length) {
                            int x = val[i++] & 0xFF;
                            t.append(String.format(Locale.ROOT, "%02X", x));
                            if ((x & 0x80) == 0) break;
                        }
                    }
                    if (i >= val.length) break;
                    int l = val[i++] & 0xFF;
                    String name = EmvTags.TAGS.get(t.toString());
                    items.add(t + (name != null ? " " + name : "") + " (" + l + " bytes)");
                }
                return "card wants: " + String.join("; ", items);
            }
            case "8E":
                return "cardholder verification rules (amount thresholds + CVM codes)";
            case "9F26":
                return "one-off cryptogram proving the real card was present";
            case "9F36":
                return val.length == 2
                        ? "transaction counter = " + (((val[0] & 0xFF) << 8) | (val[1] & 0xFF))
                        : "";
            case "5F34":
                return val.length >= 1 ? "card sequence number " + (val[0] & 0xFF) : "";
            case "8F":
                return val.length >= 1 ? "CA public key index " + (val[0] & 0xFF) : "";
            case "9F10":
                return "issuer data for the bank to check the transaction";
            default:
                if (a.matches("[\\x20-\\x7E]+") && a.trim().length() > 2) {
                    return "\"" + a.trim() + "\"";
                }
                return "";
        }
    }

    // ---------------------------------------------------------- TLV decode

    /** One parsed TLV node, kept for directory/AFL extraction. */
    static final class Tlv {
        final String tag;
        final byte[] value;
        final List<Tlv> children = new ArrayList<>();
        Tlv(String tag, byte[] value) { this.tag = tag; this.value = value; }
    }

    static List<Tlv> parseTlv(byte[] b, int start, int end) {
        List<Tlv> out = new ArrayList<>();
        int i = start;
        while (i < end) {
            if (b[i] == 0x00 || b[i] == (byte) 0xFF) { i++; continue; }
            int tagStart = i;
            StringBuilder tag = new StringBuilder(
                    String.format(Locale.ROOT, "%02X", b[i++] & 0xFF));
            boolean constructed = (b[tagStart] & 0x20) != 0;
            if ((b[tagStart] & 0x1F) == 0x1F) {
                while (i < end) {
                    int x = b[i++] & 0xFF;
                    tag.append(String.format(Locale.ROOT, "%02X", x));
                    if ((x & 0x80) == 0) break;
                }
            }
            if (i >= end) break;
            int len = b[i++] & 0xFF;
            if ((len & 0x80) != 0) {
                int n = len & 0x7F;
                len = 0;
                for (int k = 0; k < n && i < end; k++) len = (len << 8) | (b[i++] & 0xFF);
            }
            int avail = Math.max(0, Math.min(len, end - i));
            byte[] val = Arrays.copyOfRange(b, i, i + avail);
            Tlv node = new Tlv(tag.toString(), val);
            if (constructed && val.length > 0) {
                node.children.addAll(parseTlv(val, 0, val.length));
            }
            out.add(node);
            i += len;
        }
        return out;
    }

    /** Find every node with the given tag, searching constructed templates too. */
    static void findAll(List<Tlv> nodes, String tag, List<Tlv> found) {
        for (Tlv n : nodes) {
            if (n.tag.equals(tag)) found.add(n);
            findAll(n.children, tag, found);
        }
    }

    static Tlv findFirst(List<Tlv> nodes, String tag) {
        List<Tlv> found = new ArrayList<>();
        findAll(nodes, tag, found);
        return found.isEmpty() ? null : found.get(0);
    }

    private static void renderTlv(List<Tlv> nodes, int depth, StringBuilder sb) {
        String pad = "";
        for (int i = 0; i < depth; i++) pad += "  ";
        for (Tlv n : nodes) {
            String name = EmvTags.TAGS.getOrDefault(n.tag, "Unknown / proprietary tag");
            String masked = maskValue(n.tag, n.value);
            sb.append(pad).append("\u2022 ").append(n.tag).append("  ").append(name).append('\n');
            sb.append(pad).append("    length: ").append(n.value.length).append(" byte(s)\n");
            // Never print a constructed template's raw value: its contents
            // are decoded below, and the raw hex could contain a full PAN
            // or track data nested inside (e.g. tag 70 wrapping 5A/57).
            sb.append(pad).append("    value:  ")
                    .append(masked != null ? masked
                            : (!n.children.isEmpty() ? "(template \u2014 contents decoded below)"
                            : (n.value.length == 0 ? "(empty)" : bytesToHex(n.value))))
                    .append('\n');
            if (masked == null && n.children.isEmpty()) {
                String exp = explain(n.tag, n.value);
                if (!exp.isEmpty()) {
                    sb.append(pad).append("    means:  ").append(exp).append('\n');
                }
            }
            renderTlv(n.children, depth + 1, sb);
        }
    }

    static String statusWordText(String sw) {
        String known = EmvTags.SW.get(sw);
        if (known != null) return known;
        if (sw.startsWith("61")) {
            return "More data available (" + Integer.parseInt(sw.substring(2), 16)
                    + " bytes) \u2014 GET RESPONSE";
        }
        if (sw.startsWith("6C")) return "Wrong Le \u2014 retry with Le = " + sw.substring(2);
        if (sw.startsWith("62") || sw.startsWith("63")) return "Warning \u2014 state may have changed";
        return "see ISO 7816 status table";
    }

    /** Decode one full APDU response (data + SW1SW2) into a human-readable block. */
    static String decodeResponse(byte[] resp) {
        StringBuilder sb = new StringBuilder();
        if (resp.length < 2) {
            sb.append("Response too short (").append(resp.length).append(" byte(s)).\n");
            return sb.toString();
        }
        String sw = bytesToHex(resp, resp.length - 2, 2);
        sb.append("Status word: ").append(sw).append(" \u2014 ").append(statusWordText(sw)).append('\n');
        byte[] body = Arrays.copyOf(resp, resp.length - 2);
        if (body.length == 0) {
            sb.append("(no data body \u2014 status word only)\n");
        } else {
            renderTlv(parseTlv(body, 0, body.length), 0, sb);
        }
        return sb.toString();
    }

    /** Paste-hex fallback: same report the web prototype produces. */
    static String decodePastedHex(String input) {
        String h = cleanHex(input);
        if (h.isEmpty() || (h.length() % 2) != 0) {
            return "Paste an even-length hex response first.";
        }
        byte[] b = hexToBytes(h);
        return "BLACKBOX EMV RESPONSE REPORT\n"
                + "Total: " + b.length + " bytes\n"
                + decodeResponse(b);
    }

    // ------------------------------------------------------- APDU plumbing

    /**
     * Send one read-only command, transparently handling 61xx (GET RESPONSE)
     * and 6Cxx (retry with the Le the card asked for).
     */
    private static byte[] transceive(IsoDep iso, byte[] cmd) throws IOException {
        byte[] resp = iso.transceive(cmd);
        for (int guard = 0; guard < 16; guard++) {
            if (resp.length < 2) return resp;
            int sw1 = resp[resp.length - 2] & 0xFF;
            int sw2 = resp[resp.length - 1] & 0xFF;
            if (sw1 == 0x61) {
                byte[] getResp = new byte[]{0x00, (byte) 0xC0, 0x00, 0x00, (byte) sw2};
                byte[] more = iso.transceive(getResp);
                ByteArrayOutputStream joined = new ByteArrayOutputStream();
                joined.write(resp, 0, resp.length - 2);
                joined.write(more, 0, more.length);
                resp = joined.toByteArray();
            } else if (sw1 == 0x6C) {
                byte[] retry = Arrays.copyOf(cmd, cmd.length + 1);
                // Replace Le if the command already ends with one we added,
                // otherwise append it. Our commands either end in Le=00 or
                // have no Le; both are safe to overwrite/append here because
                // the last byte of a data-bearing command is Lc-counted data
                // only when Lc is present, which we detect below.
                if (hasLe(cmd)) {
                    retry = Arrays.copyOf(cmd, cmd.length);
                    retry[retry.length - 1] = (byte) sw2;
                } else {
                    retry[retry.length - 1] = (byte) sw2;
                }
                resp = iso.transceive(retry);
            } else {
                return resp;
            }
        }
        return resp;
    }

    /** True when the command shape is CLA INS P1 P2 [Lc data] Le. */
    private static boolean hasLe(byte[] cmd) {
        if (cmd.length == 5) return true;               // header + Le
        if (cmd.length > 5) {
            int lc = cmd[4] & 0xFF;
            return cmd.length == 5 + lc + 1;            // header + Lc + data + Le
        }
        return false;
    }

    private static boolean isSuccess(byte[] resp) {
        return resp.length >= 2
                && resp[resp.length - 2] == (byte) 0x90
                && resp[resp.length - 1] == 0x00;
    }

    private static byte[] selectCommand(byte[] name) {
        ByteArrayOutputStream c = new ByteArrayOutputStream();
        c.write(0x00); c.write(0xA4); c.write(0x04); c.write(0x00);
        c.write(name.length);
        c.write(name, 0, name.length);
        c.write(0x00); // Le
        return c.toByteArray();
    }

    // ------------------------------------------------------------ PDOL/GPO

    /** Build the PDOL data block the card asked for, with harmless defaults. */
    private static byte[] buildPdolData(byte[] pdol) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int i = 0;
        while (i < pdol.length) {
            int tagStart = i;
            StringBuilder tag = new StringBuilder(
                    String.format(Locale.ROOT, "%02X", pdol[i++] & 0xFF));
            if ((pdol[tagStart] & 0x1F) == 0x1F) {
                while (i < pdol.length) {
                    int x = pdol[i++] & 0xFF;
                    tag.append(String.format(Locale.ROOT, "%02X", x));
                    if ((x & 0x80) == 0) break;
                }
            }
            if (i >= pdol.length) break;
            int len = pdol[i++] & 0xFF;
            byte[] value = pdolDefault(tag.toString(), len);
            data.write(value, 0, value.length);
        }
        return data.toByteArray();
    }

    private static byte[] pdolDefault(String tag, int len) {
        String hex;
        switch (tag) {
            case "9F66": hex = "36000000"; break;          // terminal transaction qualifiers
            case "9F02": hex = "000000000100"; break;      // amount authorised: 1.00
            case "9F03": hex = "000000000000"; break;      // amount other: 0
            case "9F1A": hex = "0036"; break;              // terminal country: Australia
            case "5F2A": hex = "0036"; break;              // currency: AUD
            case "95":   hex = "0000000000"; break;        // TVR: all clear
            case "9C":   hex = "00"; break;                // transaction type: purchase
            case "9A":   hex = new SimpleDateFormat("yyMMdd", Locale.ROOT)
                                 .format(new Date()); break;
            case "9F37": {                                   // unpredictable number
                byte[] r = new byte[len];
                new SecureRandom().nextBytes(r);
                return r;
            }
            case "9F35": hex = "22"; break;                // terminal type
            case "9F33": hex = "E0F8C8"; break;            // terminal capabilities
            case "9F40": hex = "F000F0A001"; break;        // additional terminal capabilities
            case "9F6C": hex = "0000"; break;              // card transaction qualifiers (terminal side)
            default:     hex = ""; break;
        }
        byte[] full = hexToBytes(hex);
        byte[] out = new byte[len];
        int copy = Math.min(len, full.length);
        // Right-align numeric values, left-align the rest; either is accepted
        // by cards for a read-only GPO in practice.
        System.arraycopy(full, full.length - copy, out, len - copy, copy);
        return out;
    }

    // ---------------------------------------------------------- card flow

    private static final String[] FALLBACK_AIDS = {
            "A0000000031010", "A0000000041010", "A0000003841001",
            "A000000025010801", "A0000000043060", "A0000000032010",
            "A000000333010101", "A000000333010102", "A0000001523010",
            "A0000000651010"
    };

    /**
     * Run the full read-only flow against a tapped card and return the
     * human-readable report. Runs on a background thread (NFC callback).
     */
    static String readCard(IsoDep iso) {
        StringBuilder report = new StringBuilder();
        report.append("BLACKBOX EMV CARD REPORT (read-only)\n");
        report.append("Card numbers and track data are masked. Nothing was written to the card.\n\n");
        try {
            iso.setTimeout(5000);
            if (!iso.isConnected()) iso.connect();

            // 1. Directory: PPSE first (contactless), then PSE.
            List<String> aids = new ArrayList<>();
            List<String> aidNotes = new ArrayList<>();
            byte[] dirResp = null;
            String dirName = null;
            for (String dir : new String[]{"2PAY.SYS.DDF01", "1PAY.SYS.DDF01"}) {
                byte[] resp = transceive(iso, selectCommand(dir.getBytes("US-ASCII")));
                if (isSuccess(resp)) {
                    dirResp = resp;
                    dirName = dir;
                    break;
                }
            }
            if (dirResp != null) {
                report.append("== SELECT ").append(dirName).append(" (directory) ==\n");
                report.append(decodeResponse(dirResp)).append('\n');
                byte[] body = Arrays.copyOf(dirResp, dirResp.length - 2);
                List<Tlv> nodes = parseTlv(body, 0, body.length);
                List<Tlv> templates = new ArrayList<>();
                findAll(nodes, "61", templates);
                if (templates.isEmpty()) {
                    List<Tlv> rawAids = new ArrayList<>();
                    findAll(nodes, "4F", rawAids);
                    for (Tlv t : rawAids) aids.add(bytesToHex(t.value));
                } else {
                    for (Tlv t : templates) {
                        Tlv aid = findFirst(t.children, "4F");
                        if (aid == null) continue;
                        String aidHex = bytesToHex(aid.value);
                        aids.add(aidHex);
                        Tlv label = findFirst(t.children, "50");
                        Tlv prio = findFirst(t.children, "87");
                        StringBuilder note = new StringBuilder(aidHex);
                        String scheme = schemeName(aidHex);
                        if (scheme != null) note.append(" (").append(scheme).append(')');
                        if (label != null) note.append(" label \"").append(asciiOf(label.value).trim()).append('"');
                        if (prio != null && prio.value.length > 0) {
                            note.append(" priority ").append(prio.value[0] & 0x0F);
                        }
                        aidNotes.add(note.toString());
                    }
                }
            } else {
                report.append("No PPSE/PSE directory answered. Trying well-known AIDs directly.\n\n");
            }

            if (aids.isEmpty()) {
                aids.addAll(Arrays.asList(FALLBACK_AIDS));
            } else if (aidNotes.size() > 1) {
                report.append("Applications found on card (reading the first):\n");
                for (String n : aidNotes) report.append("  - ").append(n).append('\n');
                report.append('\n');
            }

            // 2. SELECT the first AID that answers.
            byte[] selectResp = null;
            String chosenAid = null;
            for (String aidHex : aids) {
                byte[] resp = transceive(iso, selectCommand(hexToBytes(aidHex)));
                if (isSuccess(resp)) {
                    selectResp = resp;
                    chosenAid = aidHex;
                    break;
                }
            }
            if (selectResp == null) {
                report.append("No EMV payment application answered on this card.\n");
                report.append("It may not be a payment card, or it may need the chip contacts instead of NFC.\n");
                return report.toString();
            }
            String scheme = schemeName(chosenAid);
            report.append("== SELECT AID ").append(chosenAid);
            if (scheme != null) report.append(" (").append(scheme).append(')');
            report.append(" ==\n");
            report.append(decodeResponse(selectResp)).append('\n');

            // 3. GET PROCESSING OPTIONS, honouring the card's PDOL.
            byte[] selBody = Arrays.copyOf(selectResp, selectResp.length - 2);
            Tlv pdol = findFirst(parseTlv(selBody, 0, selBody.length), "9F38");
            byte[] pdolData = pdol != null ? buildPdolData(pdol.value) : new byte[0];
            ByteArrayOutputStream gpo = new ByteArrayOutputStream();
            gpo.write(0x80); gpo.write(0xA8); gpo.write(0x00); gpo.write(0x00);
            gpo.write(pdolData.length + 2);
            gpo.write(0x83); gpo.write(pdolData.length);
            gpo.write(pdolData, 0, pdolData.length);
            gpo.write(0x00); // Le
            byte[] gpoResp = transceive(iso, gpo.toByteArray());
            report.append("== GET PROCESSING OPTIONS ==\n");
            report.append(decodeResponse(gpoResp)).append('\n');
            if (!isSuccess(gpoResp)) {
                report.append("The card refused GET PROCESSING OPTIONS, so no records were read.\n");
                return report.toString();
            }

            // 4. Work out the AFL (format 1 tag 80, or format 2 tags 82+94).
            byte[] gpoBody = Arrays.copyOf(gpoResp, gpoResp.length - 2);
            List<Tlv> gpoNodes = parseTlv(gpoBody, 0, gpoBody.length);
            byte[] afl = null;
            Tlv t94 = findFirst(gpoNodes, "94");
            if (t94 != null) {
                afl = t94.value;
            } else {
                Tlv t80 = findFirst(gpoNodes, "80");
                if (t80 != null && t80.value.length > 2) {
                    // Format 1: AIP (2 bytes) followed by AFL.
                    report.append("AIP: ").append(bytesToHex(t80.value, 0, 2))
                            .append(" \u2014 ")
                            .append(explain("82", Arrays.copyOf(t80.value, 2))).append("\n\n");
                    afl = Arrays.copyOfRange(t80.value, 2, t80.value.length);
                }
            }
            if (afl == null || afl.length < 4) {
                report.append("No Application File Locator returned, so there are no records to read.\n");
                return report.toString();
            }

            // 5. READ RECORD for everything the AFL lists (capped for safety).
            int read = 0;
            for (int i = 0; i + 3 < afl.length && read < 32; i += 4) {
                int sfi = (afl[i] & 0xFF) >> 3;
                int first = afl[i + 1] & 0xFF;
                int last = afl[i + 2] & 0xFF;
                for (int rec = first; rec <= last && read < 32; rec++, read++) {
                    byte[] cmd = new byte[]{0x00, (byte) 0xB2, (byte) rec,
                            (byte) ((sfi << 3) | 0x04), 0x00};
                    byte[] resp = transceive(iso, cmd);
                    report.append("== READ RECORD SFI ").append(sfi)
                            .append(" record ").append(rec).append(" ==\n");
                    report.append(decodeResponse(resp)).append('\n');
                }
            }
            report.append("Done. ").append(read).append(" record(s) read. ")
                    .append("Read-only: no PIN, no cryptogram, nothing written.\n");
            return report.toString();
        } catch (IOException e) {
            report.append("\nCard communication stopped: ").append(e.getMessage()).append('\n');
            report.append("Hold the card still against the back of the phone and tap again.\n");
            return report.toString();
        } catch (Exception e) {
            report.append("\nUnexpected error: ").append(e.getMessage()).append('\n');
            return report.toString();
        } finally {
            try { iso.close(); } catch (Exception ignored) {}
        }
    }
}
