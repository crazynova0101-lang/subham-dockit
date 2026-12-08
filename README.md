# DocKit – PDF Maker · Document Scanner · Screen Recorder (Android)

Ek Android app (Kotlin + Jetpack Compose) jisme teen tools hain:

| Tool | Kya karta hai |
|---|---|
| **PDF Maker** | Photos (JPG/PNG/WEBP/HEIC), Word (.docx), Excel (.xlsx), PowerPoint (.pptx), Text, HTML aur PDF files ko **ek PDF** me jodta hai. Order badal sakte hain, page size (A4/Letter/Legal/Fit) chun sakte hain. Kisi bhi app se *Share → DocKit* karke bhi file bhej sakte hain. |
| **Merge PDFs** | Kai PDF ko ek PDF me jodta hai. |
| **Document Scanner** | Google ML Kit scanner: auto edge detection, crop, rotate, filters, gallery import, multi-page. Uske baad apne filters (Grayscale / B&W / Enhance), **OCR** (Hindi + English), aur **searchable PDF** (invisible text layer). |
| **Screen Recorder** | 480p–1440p, 24/30/60 fps, audio: none / microphone / internal audio (Android 10+). Notification se Pause/Resume/Stop. |

Bani hui files **Files** tab me dikhti hain, aur Android 10+ par `Documents/DocKit` aur `Movies/DocKit` me bhi copy hoti hain.

## Office → PDF: offline vs online
* **Offline (default)** – `convert` module DOCX/XLSX/PPTX ko HTML banata hai (headings, bold/italic, colours, lists, tables, images, slide positions), phir off-screen WebView use page-by-page PDF me draw karta hai. Complex formatting (charts, SmartArt, themes) thodi alag ho sakti hai.
* **High quality (online)** – Settings me [CloudConvert](https://cloudconvert.com) API key daalein (scopes `task.read`, `task.write`). Phir PDF Maker me toggle on karke exact conversion milta hai, aur purane formats (.doc, .xls, .ppt, .odt, .rtf, …) bhi chalte hain. Is option me file CloudConvert par upload hoti hai.
* **Print / Save via system** – ek single document ke liye Android ka print dialog ("Save as PDF") bhi use kar sakte hain.

## APK kaise milega
Har push par GitHub Actions (`.github/workflows/android.yml`) tests chalata hai aur debug APK banata hai:
**Actions → latest "Android build" run → Artifacts → `DocKit-debug-apk`** download karein, unzip karke `app-debug.apk` phone par install karein ("Install unknown apps" allow karna hoga).

Local build (Android Studio ya SDK ke saath):
```bash
./gradlew :convert:test :app:assembleDebug
```

## Project structure
```
convert/   Pure Kotlin (JVM) DOCX/XLSX/PPTX → HTML converters + unit tests
app/       Android app
  core/      PdfBuilder, HtmlRenderer (HTML → PDF pages), storage, sharing, prefs
  pdf/       PDF Maker screen, file-type detection, CloudConvert client
  scanner/   ML Kit document scanner, filters, OCR, searchable PDF
  recorder/  Foreground service (MediaProjection + MediaRecorder / MediaCodec for internal audio)
  files/ settings/ ui/
```

Requirements: Android 8.0+ (minSdk 26). Scanner ke liye Google Play services chahiye.
