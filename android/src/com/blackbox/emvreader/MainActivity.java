package com.blackbox.emvreader;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.nfc.FormatException;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Arrays;

/**
 * BLACKBOX EMV / NFC Reader — native Android version.
 *
 * Read-only EMV: tap a card you own and get a maximum-detail,
 * human-readable report with card numbers masked. This app never
 * writes to, clones, emulates or relays payment cards. The only
 * writing it does is plain text onto blank NDEF tags you own.
 * The test-card simulator is pure in-app software with fictional
 * data: it transmits nothing over NFC and accepts no card data.
 * The gift card checker is manual and local only: it checks the
 * format of a typed number, stores/sends nothing, and opens the
 * retailer's official balance page in the browser for the user to
 * type into themselves.
 */
public class MainActivity extends Activity implements NfcAdapter.ReaderCallback {

    private static final int BG = Color.parseColor("#070A07");
    private static final int PANEL = Color.parseColor("#10160F");
    private static final int TXT = Color.parseColor("#E8F5E3");
    private static final int MUT = Color.parseColor("#9DB894");
    private static final int ACC = Color.parseColor("#7DFF5E");
    private static final int WARN = Color.parseColor("#FFD75E");

    private NfcAdapter nfc;
    private TextView status;
    private TextView report;
    private EditText hexInput;
    private EditText ndefInput;
    private EditText simAmountInput;
    private EditText giftNumberInput;
    private EditText giftPinInput;
    private TextView giftStatus;
    private int giftRetailer = 0;
    private Simulator simulator;
    private int simStepShown = 0;
    private final StringBuilder simLog = new StringBuilder();
    private volatile boolean writeArmed = false;
    private volatile boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        nfc = NfcAdapter.getDefaultAdapter(this);
        setContentView(buildUi());
        updateNfcStatus();
    }

    // ------------------------------------------------------------------ UI

    private TextView text(String s, float size, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 6, 0, 6);
        return t;
    }

    private Button button(String label, boolean primary, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.parseColor("#061106") : ACC);
        b.setBackgroundColor(primary ? ACC : PANEL);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 6, 0, 6);
        b.setLayoutParams(lp);
        return b;
    }

    private EditText input(String hint, boolean multiline) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUT);
        e.setTextColor(TXT);
        e.setBackgroundColor(Color.parseColor("#050705"));
        e.setPadding(24, 18, 24, 18);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(14);
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            e.setSingleLine(true);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 6, 0, 6);
        e.setLayoutParams(lp);
        return e;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(36, 36, 36, 36);

        root.addView(text("BLACKBOX EMV / NFC READER", 21, ACC, true));
        root.addView(text("Tap a card you own against the back of the phone. "
                + "You get the full response decoded into plain English, "
                + "with card numbers masked. Nothing leaves this phone.", 14, MUT, false));

        status = text("", 15, TXT, true);
        root.addView(status);

        root.addView(button("Open NFC settings", false, v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            }
        }));

        report = text("Ready. Hold a card or tag against the back of the phone.", 13, TXT, false);
        report.setTypeface(Typeface.MONOSPACE);
        report.setTextIsSelectable(true);
        report.setBackgroundColor(Color.parseColor("#050705"));
        report.setPadding(24, 18, 24, 18);
        root.addView(report);

        root.addView(button("Copy report", true, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("EMV report", report.getText()));
            Toast.makeText(this, "Report copied (card numbers stay masked)", Toast.LENGTH_SHORT).show();
        }));
        root.addView(button("Share report", false, v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "BLACKBOX EMV report (masked)");
            send.putExtra(Intent.EXTRA_TEXT, report.getText().toString());
            startActivity(Intent.createChooser(send, "Share report"));
        }));

        root.addView(text("Simulate a test card (fictional — no NFC)", 15, TXT, true));
        root.addView(text("Walk through a made-up contactless purchase step by step: "
                + "SELECT, processing options, records, and the cryptogram step explained. "
                + "Entirely inside the app with invented test data — nothing is transmitted, "
                + "and it cannot clone or emulate a real card.", 13, MUT, false));
        simAmountInput = input("Simulated amount, e.g. 25.00", false);
        simAmountInput.setText("25.00");
        simAmountInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        root.addView(simAmountInput);
        root.addView(button("Start simulation", true, v -> startSimulation()));
        root.addView(button("Next step", false, v -> nextSimulationStep()));
        root.addView(button("Run all steps", false, v -> runAllSimulation()));


        root.addView(text("Gift card balance checker (manual — nothing stored or sent)", 15, TXT, true));
        root.addView(text("For shopping centre / supermarket gift cards with printed numbers "
                + "and no chip. Pick the retailer, type the number to check its format, "
                + "then open the retailer's official balance page and type the details "
                + "in there yourself. This app never stores, logs or transmits the "
                + "number or PIN, and never checks a balance for you.", 13, MUT, false));
        for (int i = 0; i < GiftCard.RETAILERS.length; i++) {
            final int idx = i;
            root.addView(button(GiftCard.RETAILERS[i].name, false, v -> {
                giftRetailer = idx;
                giftStatus.setText(GiftCard.RETAILERS[idx].note
                        + "\nOfficial page: " + GiftCard.RETAILERS[idx].url);
            }));
        }
        giftNumberInput = input("Gift card number (printed on the card)", false);
        giftNumberInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        root.addView(giftNumberInput);
        giftPinInput = input("PIN / access code (if printed on the card)", false);
        giftPinInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(giftPinInput);
        giftStatus = text(GiftCard.RETAILERS[0].note
                + "\nOfficial page: " + GiftCard.RETAILERS[0].url, 13, MUT, false);
        root.addView(giftStatus);
        root.addView(button("Check number format (on this phone only)", true, v ->
                giftStatus.setText(GiftCard.feedback(
                        GiftCard.RETAILERS[giftRetailer],
                        giftNumberInput.getText().toString(),
                        giftPinInput.getText().toString()))));
        root.addView(button("Open official balance check in browser", false, v -> {
            // Plain link to the retailer's page: no number/PIN is put
            // in the URL or anywhere else. The user types it there.
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(GiftCard.RETAILERS[giftRetailer].url)));
            } catch (Exception e) {
                Toast.makeText(this, "No browser found. Official page: "
                        + GiftCard.RETAILERS[giftRetailer].url, Toast.LENGTH_LONG).show();
            }
        }));
        root.addView(button("Clear gift card number and PIN", false, v -> {
            giftNumberInput.setText("");
            giftPinInput.setText("");
            giftStatus.setText("Cleared. Nothing was stored or sent.");
        }));

        root.addView(text("Paste a raw EMV response (hex)", 15, TXT, true));
        hexInput = input("e.g. 6F1A840E325041592E5359532E4444463031A5088801025F2D02656E9000", true);
        root.addView(hexInput);
        root.addView(button("Decode pasted response", true,
                v -> showReport(Emv.decodePastedHex(hexInput.getText().toString()))));
        root.addView(button("Load sample response", false, v -> {
            hexInput.setText("6F38840E325041592E5359532E4444463031A526BF0C2361214F07A00000000310105004564953418701019F380C9F66049F02069F1A029F37049000");
            showReport(Emv.decodePastedHex(hexInput.getText().toString()));
        }));

        root.addView(text("Write text to a blank NFC tag (your own tags only)", 15, TXT, true));
        ndefInput = input("BLACKBOX X1 test tag", false);
        root.addView(ndefInput);
        root.addView(button("Write text to next tag tapped", false, v -> {
            if (ndefInput.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, "Type the text to write first", Toast.LENGTH_SHORT).show();
                return;
            }
            writeArmed = true;
            setStatus("Write armed: hold a blank/writable tag against the phone.");
        }));

        TextView warn = text("Safety boundary built in: this tool reads and explains. "
                + "It does not write to, clone or emulate payment cards, it never asks for a PIN, "
                + "and it masks card numbers and track data in every report. "
                + "Use it only on cards and tags you own or are authorised to test.", 13, WARN, false);
        root.addView(warn);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.addView(root);
        return scroll;
    }

    // ------------------------------------------------------- simulator UI
    // Pure in-app simulation with fictional data. No NFC is used here:
    // starting/stepping the simulator never arms a tag write and never
    // sends anything to a card or terminal.

    private boolean newSimulator() {
        try {
            simulator = new Simulator(simAmountInput.getText().toString());
            simStepShown = 0;
            simLog.setLength(0);
            simLog.append(Simulator.intro());
            return true;
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void startSimulation() {
        if (!newSimulator()) return;
        nextSimulationStep();
        setStatus("Simulation started (fictional). Tap \"Next step\" to continue.");
    }

    private void nextSimulationStep() {
        if (simulator == null) {
            startSimulation();
            return;
        }
        if (simStepShown >= simulator.stepCount()) {
            setStatus("Simulation finished. Tap \"Start simulation\" to run it again "
                    + "(change the amount first if you like).");
            return;
        }
        simLog.append('\n').append(simulator.step(simStepShown));
        simStepShown++;
        showReport(simLog.toString());
        setStatus(simStepShown >= simulator.stepCount()
                ? "Simulation finished — fictional purchase complete, nothing transmitted."
                : "Step " + simStepShown + " of " + simulator.stepCount()
                        + " shown. Tap \"Next step\".");
    }

    private void runAllSimulation() {
        if (!newSimulator()) return;
        simStepShown = simulator.stepCount();
        simLog.setLength(0);
        simLog.append(simulator.all());
        showReport(simLog.toString());
        setStatus("Simulation finished — fictional purchase complete, nothing transmitted.");
    }

    private void setStatus(final String s) {
        runOnUiThread(() -> status.setText(s));
    }

    private void showReport(final String s) {
        runOnUiThread(() -> report.setText(s));
    }

    private void updateNfcStatus() {
        if (nfc == null) {
            status.setText("This phone reports no NFC hardware, so card tapping will not work. "
                    + "The paste-hex decoder below still works.");
        } else if (!nfc.isEnabled()) {
            status.setText("NFC is switched off. Turn it on in Settings, then come back here.");
        } else {
            status.setText("NFC ready. Hold a card or tag against the back of the phone.");
        }
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        updateNfcStatus();
        if (nfc != null && nfc.isEnabled()) {
            Bundle opts = new Bundle();
            opts.putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250);
            nfc.enableReaderMode(this, this,
                    NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                            | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V
                            | NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                    opts);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfc != null) nfc.disableReaderMode(this);
    }

    // ------------------------------------------------------------ NFC events

    @Override
    public void onTagDiscovered(final Tag tag) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                handleTag(tag);
            } finally {
                busy = false;
            }
        }).start();
    }

    private void handleTag(Tag tag) {
        String[] techs = tag.getTechList();
        String uid = Emv.bytesToHex(tag.getId());

        if (writeArmed) {
            writeArmed = false;
            writeNdefTag(tag, ndefInput.getText().toString().trim());
            return;
        }

        IsoDep iso = IsoDep.get(tag);
        if (iso != null) {
            setStatus("Card detected. Reading (read-only)\u2026 hold it still.");
            String result = Emv.readCard(iso);
            showReport("Tag UID: " + uid + "\nTechnologies: "
                    + Arrays.toString(techs) + "\n\n" + result);
            setStatus("Done. Tap another card, or copy/share the report.");
            return;
        }

        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            showReport(readNdefTag(tag, ndef, uid, techs));
            setStatus("Tag read. Tap another tag or card any time.");
            return;
        }

        showReport("Tag UID: " + uid + "\nTechnologies: " + Arrays.toString(techs)
                + "\n\nThis tag is not an EMV card (no IsoDep) and holds no NDEF data, "
                + "so there is nothing more to decode.");
        setStatus("That was not a payment card or NDEF tag.");
    }

    private String readNdefTag(Tag tag, Ndef ndef, String uid, String[] techs) {
        StringBuilder sb = new StringBuilder();
        sb.append("NFC TAG REPORT\n");
        sb.append("Tag UID: ").append(uid).append('\n');
        sb.append("Technologies: ").append(Arrays.toString(techs)).append('\n');
        try {
            ndef.connect();
            sb.append("Type: ").append(ndef.getType()).append('\n');
            sb.append("Max size: ").append(ndef.getMaxSize()).append(" bytes\n");
            sb.append("Writable: ").append(ndef.isWritable() ? "yes" : "no (locked)").append("\n\n");
            NdefMessage msg = ndef.getNdefMessage();
            if (msg == null) {
                sb.append("Tag is empty (no NDEF message).");
            } else {
                for (NdefRecord rec : msg.getRecords()) {
                    sb.append("\u2022 Record type: ")
                            .append(new String(rec.getType(), Charset.forName("US-ASCII")))
                            .append(" (TNF ").append(rec.getTnf()).append(")\n");
                    sb.append("  Value: ").append(decodeRecordPayload(rec)).append("\n");
                }
            }
        } catch (IOException | FormatException e) {
            sb.append("Could not read tag: ").append(e.getMessage())
                    .append("\nHold it still against the back of the phone and try again.");
        } finally {
            try { ndef.close(); } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    private String decodeRecordPayload(NdefRecord rec) {
        byte[] payload = rec.getPayload();
        try {
            if (rec.getTnf() == NdefRecord.TNF_WELL_KNOWN
                    && Arrays.equals(rec.getType(), NdefRecord.RTD_TEXT)
                    && payload.length > 0) {
                int langLen = payload[0] & 0x3F;
                boolean utf16 = (payload[0] & 0x80) != 0;
                return new String(payload, 1 + langLen,
                        payload.length - 1 - langLen,
                        Charset.forName(utf16 ? "UTF-16" : "UTF-8"));
            }
            if (rec.getTnf() == NdefRecord.TNF_WELL_KNOWN
                    && Arrays.equals(rec.getType(), NdefRecord.RTD_URI)) {
                return new String(payload, Charset.forName("UTF-8"));
            }
            return new String(payload, Charset.forName("UTF-8"));
        } catch (Exception e) {
            return "(binary data, " + payload.length + " bytes)";
        }
    }

    private void writeNdefTag(Tag tag, String text) {
        NdefRecord record = NdefRecord.createTextRecord("en", text);
        NdefMessage message = new NdefMessage(new NdefRecord[]{record});
        try {
            Ndef ndef = Ndef.get(tag);
            if (ndef != null) {
                ndef.connect();
                if (!ndef.isWritable()) {
                    showReport("That tag is locked/read-only, so nothing was written.");
                    setStatus("Tag is read-only.");
                    return;
                }
                if (message.getByteArrayLength() > ndef.getMaxSize()) {
                    showReport("Text is too long for that tag ("
                            + message.getByteArrayLength() + " bytes needed, tag holds "
                            + ndef.getMaxSize() + "). Nothing was written.");
                    setStatus("Text too long for that tag.");
                    return;
                }
                ndef.writeNdefMessage(message);
                showReport("Written to tag: " + text);
                setStatus("Tag written.");
                ndef.close();
                return;
            }
            NdefFormatable formatable = NdefFormatable.get(tag);
            if (formatable != null) {
                formatable.connect();
                formatable.format(message);
                showReport("Tag formatted and written: " + text);
                setStatus("Tag written.");
                formatable.close();
                return;
            }
            showReport("That is not a writable NDEF tag, so nothing was written. "
                    + "Payment cards cannot and will not be written by this app.");
            setStatus("Not a writable tag.");
        } catch (IOException | FormatException e) {
            showReport("Write failed: " + e.getMessage()
                    + "\nHold a blank tag still against the phone and try again.");
            setStatus("Write failed.");
        }
    }
}
