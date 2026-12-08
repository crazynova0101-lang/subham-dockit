# DocKit 2.0 – PDF Maker · PDF Tools · Scanner · Screen Recorder (Android)

**Download:** [Latest APK](../../releases/download/latest/DocKit.apk) · [AAB for Play Console](../../releases/download/latest/DocKit.aab) (every push to `main` builds new ones).
**Website / privacy policy:** https://crazynova0101-lang.github.io/subham-dockit/ · **Publishing guide:** [store/PLAY_STORE_GUIDE.md](store/PLAY_STORE_GUIDE.md)

## Features
### Create
* **PDF Maker** – photos (JPG/PNG/WEBP/HEIC), Word (.docx), Excel (.xlsx), PowerPoint (.pptx), text, HTML and PDF → one PDF. Reorder, rotate photos, page size, image quality, progress with cancel. *Share → DocKit* from any app.
  Optional **High quality (online)** conversion through CloudConvert (also .doc/.xls/.ppt/.odt/.rtf…).
* **Document Scanner** – Google ML Kit (auto edges, crop, clean-up), per-page filter/rotate/reorder, Hindi + English **OCR**, searchable PDF, save as PDF or JPG, automatic size optimisation.
* **QR / Barcode scanner** – links, Wi-Fi, UPI, contacts…, with history.
* **Screen Recorder** – up to 1440p / 60 fps, mic or internal audio (Android 10+), quality presets, countdown, **floating control bubble**, **Quick Settings tile**.

### PDF tools (text stays selectable – powered by PdfBox-Android)
Merge · Split / extract pages · Organize (reorder, rotate, delete with thumbnails) · Compress · Protect with password (AES) · Unlock · Watermark (any language) · Page numbers · Sign (draw & reuse signature) · PDF → JPG.

### App
* Built-in **PDF viewer** (pinch-zoom, password-protected files) – also "Open with DocKit".
* Files manager: search, sort, rename, multi-select share/delete, thumbnails.
* New Material 3 design, light/dark theme, wallpaper colours or 5 accent colours, onboarding, **English / हिंदी** in-app language switch.
* Output in the app's Files tab and in `Documents/DocKit`, `Pictures/DocKit`, `Movies/DocKit`.

### Monetization
* Google AdMob: adaptive banner on the main tabs, an interstitial after a finished task (max every 3 min, never the first), UMP consent form for EU/UK. Ad unit ids come from GitHub *Variables* `ADMOB_APP_ID`, `ADMOB_BANNER_ID`, `ADMOB_INTERSTITIAL_ID` (Google test ids otherwise).
* **DocKit Pro** – one-time Google Play purchase `dockit_pro` that removes all ads (Settings → DocKit Pro, with restore).

## Install / update
Download `DocKit.apk` from the release above and open it (allow "Install unknown apps").
Release builds are signed with the private upload key from the GitHub secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`. Without them CI falls back to the public debug key in this repo (`app/dockit-debug.keystore`), which is **not** for Play Store.
> Coming from v1.0? Uninstall it once (it used a different key), then install 2.0.

## Build
```bash
./gradlew :convert:test :app:assembleRelease :app:bundleRelease
```

## Structure
```
convert/   Pure Kotlin: DOCX/XLSX/PPTX → HTML, page-range parser (+ unit tests)
app/
  core/      PdfBuilder, HtmlRenderer, PdfPageLoader, storage, prefs
  pdf/       PDF Maker, file detection, CloudConvert client
  pdftools/  PdfBox tools, tool screens, organizer, signature
  viewer/    PDF viewer
  scanner/   Document scanner, OCR, QR scanner
  recorder/  Recorder service, floating controls, Quick Settings tile
  monetize/  AdMob + consent, Play Billing (Pro)
  files/ settings/ ui/
docs/      GitHub Pages site + privacy policy
store/     Play Store listing (en/hi), graphics, publishing guide
```
Requires Android 8.0+. Scanner/QR need Google Play services.
