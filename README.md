# BLACKBOX EMV Reader

A read-only EMV / NFC card reader with maximum response, human readable.

Tap a payment card you own against the back of your Android phone and it
shows the card's full response decoded into plain English: every TLV tag
and what it means, the card scheme/AID, application label, expiry, and
every record the card lists — with card numbers and track data masked.

It also includes a fictional **test-card simulator** that walks through a
contactless purchase step by step (SELECT PPSE → SELECT AID → GET
PROCESSING OPTIONS → READ RECORDs → GENERATE AC explained), a paste-hex
decoder for raw EMV responses, plain NDEF tag reading/writing for
blank tags you own, and a manual **gift card balance checker** helper
for shopping-centre / supermarket gift cards (printed numbers, no
chip).

## Safety boundary (built in, non-negotiable)

- **Read-only EMV.** The only commands ever sent to a payment card are
  SELECT, GET PROCESSING OPTIONS, READ RECORD, and GET RESPONSE.
- It never writes to, clones, emulates, or relays a payment card.
- No PIN commands, no GENERATE AC, no issuer scripts.
- Card numbers and track data are masked in every output; raw response
  hex from a real card is never shown.
- The simulator is fictional-data only: pure in-app software, nothing
  transmitted over NFC, no host-card-emulation service, and it accepts
  no card data as input. Its GENERATE AC step is explained, not
  performed — a real cryptogram needs the card's secret key, which
  never leaves the card.
- The only writing is plain text onto blank/writable NDEF tags.
- **Gift card checker is manual-only.** It checks a typed number's
  format locally, masks it, and links to the retailer's official
  balance page for you to type into yourself. It never stores, logs,
  transmits or pre-fills the number/PIN, and never automates a
  balance check.
- Android app requests only the **NFC** permission. No internet, no
  storage, nothing leaves the phone.
- Use it only on cards and tags you own or are authorised to test.

## Layout

- `android/` — native Android app (plain Java, no Gradle/AndroidX).
  See [`android/README.md`](android/README.md) for install and build
  instructions.
- `index.html` — web prototype: paste-hex decoder, Web NFC NDEF tag
  read/write where supported, the same test-card simulator, and the
  same gift card checker.

Part of the BLACKBOX X1 project.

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
