# BLACKBOX EMV Reader

A read-only EMV / NFC card reader with maximum response, human readable.

Tap a payment card you own against the back of your Android phone and it
shows the card's full response decoded into plain English: every TLV tag
and what it means, the card scheme/AID, application label, expiry, and
every record the card lists — with card numbers and track data masked.

It also includes a fictional **test-card simulator** that walks through a
contactless purchase step by step (SELECT PPSE → SELECT AID → GET
PROCESSING OPTIONS → READ RECORDs → GENERATE AC explained), a paste-hex
decoder for raw EMV responses, and plain NDEF tag reading/writing for
blank tags you own.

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
- Android app requests only the **NFC** permission. No internet, no
  storage, nothing leaves the phone.
- Use it only on cards and tags you own or are authorised to test.

## Layout

- `android/` — native Android app (plain Java, no Gradle/AndroidX).
  See [`android/README.md`](android/README.md) for install and build
  instructions.
- `index.html` — web prototype: paste-hex decoder, Web NFC NDEF tag
  read/write where supported, and the same test-card simulator.

Part of the BLACKBOX X1 project.
