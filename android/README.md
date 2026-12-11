# BLACKBOX EMV / NFC Reader (native Android)

A read-only EMV/NFC reader for Android. Tap a payment card you own against
the back of the phone and it shows the card's full response decoded into
plain English: every TLV tag, what it means, the card scheme/AID, the
application label, expiry, and every record the card lists — with card
numbers and track data masked.

It also reads plain NFC (NDEF) tags, can write text onto blank tags you
own, has a paste-hex decoder for raw EMV responses, and includes an
in-app **test-card simulator**: a step-by-step walk through a fictional
contactless purchase (SELECT PPSE → SELECT AID → GET PROCESSING OPTIONS
→ READ RECORDs → GENERATE AC explained), with an editable simulated
amount, each command/response shown as APDU hex plus a plain-English
breakdown and decoded TLV. The web prototype in `../index.html` mirrors
the same simulator. It also has a manual **gift card balance checker**
helper for shopping-centre / supermarket gift cards (printed numbers,
no chip): local format check with masked summary, then a plain link to
the retailer's official balance page to type into yourself.

## Safety boundary (built in, non-negotiable)

- **Read-only EMV.** The only commands ever sent to a payment card are
  SELECT (directory and AID), GET PROCESSING OPTIONS, READ RECORD, and
  GET RESPONSE.
- It **never** writes to, clones, emulates or relays a payment card.
- No PIN entry or PIN verification commands. No GENERATE AC (no
  cryptograms). No issuer scripts.
- Card numbers (PAN, tag `5A`), Track 2 (`57`, `9F6B`) and Track 1
  discretionary data (`9F1F`) are **masked** in every screen, copy and
  share output. Raw response hex is never shown, because it would contain
  the full card number.
- The only writing the app does is plain text onto blank/writable NDEF
  tags.
- **Simulator is fictional-data only.** It is pure in-app software: it
  transmits nothing over NFC, has no host-card-emulation service, and
  accepts no card data as input (only the simulated amount), so there is
  nothing real to store or replay. Its test PAN, cardholder name
  ("TEST/CARDHOLDER") and cryptogram are invented; the number is masked
  and redacted in displayed hex exactly like a real card. The GENERATE
  AC step is explained, not performed — a real cryptogram needs the
  card's secret key, which never leaves the card, and that is why a
  read card cannot be cloned.
- **Gift card checker is manual-only.** Typed gift card numbers/PINs
  are format-checked locally and shown masked (last 4 only). They are
  never stored, logged, transmitted or pre-filled into the retailer's
  page (no URL parameters), and no balance check is automated or
  scraped. There is deliberately no copy-number button (clipboard
  contents can be read by other apps). Tap Clear to wipe the fields.
- Only permission requested: **NFC**. No internet, no storage, nothing
  leaves the phone. (Opening the retailer's page hands a plain link
  to the phone's browser, which needs no permission.)
- Use it only on cards and tags you own or are authorised to test.

## Install the APK (plain English)

1. Copy `blackbox-emv-reader-debug.apk` to the phone (USB cable, or
   download it on the phone).
2. Open the **Files** app, find the APK, and tap it.
3. Android will warn about installing from an unknown source. Tap
   **Settings**, allow installs from that app, go back, and tap
   **Install**. (This is a debug build signed with a local debug key, so
   Android treats it as a sideloaded app — that warning is expected.)
4. Open **BLACKBOX EMV Reader**, make sure NFC is on
   (Settings → Connected devices → NFC), and hold a card flat against the
   back of the phone for a few seconds.

Tip: the NFC antenna is usually in the upper-middle of the phone's back.
Hold the card still until the report appears.

## What it does, step by step

1. SELECTs the contactless directory (`2PAY.SYS.DDF01`, falling back to
   `1PAY.SYS.DDF01`) and lists the applications (AIDs) on the card.
2. SELECTs the first application (others are listed in the report).
3. Sends GET PROCESSING OPTIONS, filling in whatever the card's PDOL
   asks for with harmless defaults (AUD, Australia, amount 1.00).
4. READs every RECORD listed in the Application File Locator.
5. Decodes everything into a human-readable report you can copy or share.
   `61xx` (GET RESPONSE) and `6Cxx` (retry with correct length) replies
   are handled automatically.

## Rebuild from source

No Gradle, no AndroidX — one activity, plain Java, manual APK pipeline.

Requirements: JDK 17+, Android SDK with `platforms;android-35` and
`build-tools;35.0.0`.

```bash
export ANDROID_HOME=$HOME/workspace/android-sdk   # wherever your SDK lives
cd emv-nfc-reader/android
bash build.sh
```

That compiles with `javac` against `android.jar`, dexes with `d8`,
packages with `aapt2`, aligns with `zipalign`, signs with a locally
generated debug key via `apksigner`, then verifies the APK and prints its
size and SHA-256. Output: `build/blackbox-emv-reader-debug.apk`.

To install the SDK pieces from scratch:

```bash
mkdir -p $ANDROID_HOME/cmdline-tools
# download commandlinetools-linux from developer.android.com, unzip so that
# $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager exists, then:
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager \
  "platforms;android-35" "build-tools;35.0.0"
```

## Project layout

- `AndroidManifest.xml` — NFC permission only, min SDK 26, target SDK 35
- `src/com/blackbox/emvreader/MainActivity.java` — UI, NFC reader mode,
  NDEF tag read/write, copy/share, paste-hex decoder
- `src/com/blackbox/emvreader/Emv.java` — read-only EMV flow, TLV decoder,
  masking, human-readable explanations
- `src/com/blackbox/emvreader/EmvTags.java` — EMV tag dictionary and
  status-word table (ported from the web prototype in `../index.html`)
- `src/com/blackbox/emvreader/GiftCard.java` — gift card format
  helper + official retailer links (pure Java, no storage/network)
- `src/com/blackbox/emvreader/Simulator.java` — fictional test-card
  transaction simulator (pure software, no NFC; see safety boundary)
- `test/com/blackbox/emvreader/GiftCardTest.java` — plain-JVM checks
  for gift card validation/masking (fake numbers only)
- `test/com/blackbox/emvreader/SimulatorTest.java` — plain-JVM checks
  for simulator decoding/masking (not shipped in the APK; run
  instructions in the file header)
- `build.sh` — manual build pipeline described above

## Limitations

- Debug-signed sideload build, not a Play Store release.
- Reads the first payment application on multi-application cards (the
  rest are listed, not read).
- Some cards refuse GET PROCESSING OPTIONS without a full terminal
  profile; the report says so plainly when that happens.
- Not tested on physical hardware from the build machine — first tap on
  the phone is the real test.

## Gift card balance checker (manual helper)

Shopping-centre / supermarket gift cards have printed numbers and a
magstripe, no chip — so there is nothing to tap. The checker section
(in both the Android app and the web prototype) is a manual helper:

1. Pick the retailer.
2. Type the printed card number (and PIN/access code if printed) to
   check its format locally: digit count, typical length for that
   retailer, and a Luhn checksum typo warning (some gift cards do not
   use Luhn, so it only ever warns, never blocks). The summary shows
   the number masked, last 4 digits only.
3. Tap **Open official balance check** and type the details into the
   retailer's own page yourself, in your browser.

Official pages linked (verified 2026-12-12; retailers may move them —
if a link dies, go to the retailer's own website rather than trusting
a third-party "balance checker" site):

- Coles Group: https://www.giftcards.com.au/CheckBalance
  (17-digit number + 4-digit access PIN)
- Woolworths Group: https://giftcards.woolworths.com.au/check-balance
  (card number + access code; showing a temporary outage notice on
  2026-12-12)
- Westfield: https://www.westfield.com.au/giftcards
  (card number + reference number, not a PIN)

Boundary: the app never stores, logs or transmits the gift card
number or PIN, never pre-fills the retailer's form (no URL
parameters), and never automates or scrapes a balance check. There
is deliberately no "copy number" button, because clipboard contents
can be read by other apps. Tap **Clear** when done to wipe the
fields. Opening the retailer's page uses a normal browser link, so
the Android app still needs no internet permission.
