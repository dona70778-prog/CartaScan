# CartaScan for Android

[Italiano](README.md) · **English**

An original Android document scanner with an Italian or English interface, a **steel and silver home screen**, illustrated icons and an on-device archive. Scan, edit a page, then choose between keeping the image and exporting its text. No account required.

**[Download CartaScan 1.4.0 from GitHub](https://github.com/dona70778-prog/CartaScan/releases/latest)** · Android 9 or later · `it.cartascan.app`

## What's new in 1.4.0

- **Read recognized text aloud** using the Android speech engine. Choose from the reading languages available on your device.
- **Merge multiple PDFs** into a new document. To reorder or extract individual pages, import them first and use the controls in the archive’s document view. Imports create image pages rather than an exact copy of the original PDF.
- **Import images and PDFs from archives**: this version includes a ZIP/7z reader. Password-protected ZIPs are not supported. The code accepts passwords for 7z files, but protected 7z compatibility on Android has not been verified.

[1.4.0 release notes](https://github.com/dona70778-prog/CartaScan/releases/tag/v1.4.0)

## Tools for working with multiple documents

- **Import Office files** (DOCX, XLSX and PPTX) to extract text on the device. Graphics, formulas and page layout are not reconstructed.
- **Turn multiple images into an A4 PDF**, compress PDFs at one of three quality levels, or queue several documents for **batch OCR**.
- **Export a multi-format ZIP** containing selected PDF, JPG, TXT and Office outputs. This is a sharing bundle, not an encrypted archive backup.
- **Annotate pages** with a highlighter, shapes, arrows and stamps. Business card, receipt and contract templates are available for DOCX export.

Use **Language** on the home screen to choose Italian or English. Interface language, OCR script and reading voice are separate settings. Android and Google scanner screens may follow the phone’s language.

## From photo to document

1. **Scan** with Google ML Kit to crop borders, correct perspective, rotate and apply filters. Capture up to 20 pages per document. Use **Import photos** to pick an image, or **Photo from Files** to browse files. The Google Play Services scanning component may need an initial download.
2. **Organize** in the private archive: search by name, use folders, rename and reorder pages. Extract selected pages or merge two documents into a new copy.
3. **Edit** a copy with text, a drawn signature, a watermark or opaque redaction. A drawn signature is not a digital signature. To keep redacted information private, share only the edited copy, not the original.
4. **Export** a multipage PDF or share PDF and JPG files with other Android apps. Use on-device OCR when you need editable text.

## OCR, PDF and Office

| Format | What you get |
| --- | --- |
| **TXT** and clipboard | On-device OCR with Latin, Chinese, Japanese, Korean and Devanagari script options. |
| **Searchable PDF** | The scan remains visible, with an invisible text layer for searching and selecting. The searchable text uses Latin script in this format. |
| **Image PDF** | Pages as images. The separate **password-protected** option creates an AES-256 copy, not a searchable PDF. |
| **Word · Excel · PowerPoint** | Editable DOCX, XLSX and PPTX files from OCR. The three home buttons open the document picker. Excel arranges text by page and line rather than reconstructing columns or formulas. |

OCR cannot reliably reconstruct handwriting, tables or complex layouts. Importing an unprotected PDF makes image copies of its pages (up to **20 pages and 80 MB**). The new copy does not preserve selectable text, interactive fields or existing signatures. The original file is not changed.

## QR codes, ID capture and photo tools

- **Scan QR** from the home screen or read a code from an imported page. The result is displayed as text you can copy. **Links never open automatically.** Direct camera scanning uses a Google Play Services component that may need an initial download.
- **ID capture** guides you through both sides of an ID card or one passport page. It does not read chips, verify identity or transmit the document.
- **Measure**: calibrate with two points and a known distance. Reference and object must be on the same plane in a front-facing photo. Distance and area are 2D estimates, not AR or a tool for safety, work or purchasing measurements.
- **Count**: tap objects to place numbered markers. Counting is manual and assisted, not automatic. The photo tools do not change the stored scan.

## Privacy, protection and updates

- Scans stay in the app’s private archive. OCR runs on-device; CartaScan does not sync documents or backups and does not require an account. Sharing is explicitly initiated through Android.
- The optional **archive lock** uses Android credentials. It restricts access inside the app but **does not encrypt the local archive**. The exported **encrypted backup** uses AES-GCM and a passphrase of at least 12 characters. Keep the passphrase safe: there is no recovery service. Restoring a backup does not overwrite existing documents.
- **Aggiorna (Update)**, the orange button at the **top right**, only checks stable releases in the official GitHub repo. It does not send documents. It verifies APK size, SHA-256, version, package and signature, and Android still asks you to confirm installation. Export a backup before uninstalling: removing the app also removes its local archive.
- CartaScan is an independent project, not a version of iScanner or AppTecnico. It does not import AppTecnico archives or extract customer records. A JPG can be explicitly shared with another compatible app.

## Gallery

**Illustrative interface mockups, not Galaxy screenshots.** All shown data is fictional.

| Steel home screen | Page editor | Office export |
| --- | --- | --- |
| [<img src="docs/images/home-acciaio.png" width="270" alt="Mockup of the CartaScan steel home screen with scanning, QR, archive and Update">](docs/images/home-acciaio.png) | [<img src="docs/images/editor.png" width="270" alt="Mockup of the page editor with its preview and editing controls">](docs/images/editor.png) | [<img src="docs/images/office.png" width="270" alt="Mockup of the Word, Excel and PowerPoint export options">](docs/images/office.png) |

## Build and verification

Native Java Android app. Requirements: **JDK 17+**, **Android SDK 36** and **Gradle 9.3.1** via the wrapper. The project uses `minSdk 28` and `targetSdk 35`; release 1.4.0 has `versionCode 14`. Set `ANDROID_HOME` or open the project in Android Studio.

```powershell
.\gradlew.bat :app:assembleDebug
python tools/verify_searchable.py
python tools/verify_office.py
```

The PDF check requires `pypdf` and `pymupdf`. The fixtures cover text extraction, Italian characters, PDF rendering and Office package structure, among other checks. They do not replace a real-phone camera test. Debug builds are for development. To reproduce signing continuity from the beta channel, use `-PcartascanBetaContinuity=true` only on the already configured release machine and verify its certificate against the previous build. Never publish keys or passwords. The stable APK is not debuggable, and CartaScan is not distributed through Google Play.

SDK references: [document scanner](https://developers.google.com/ml-kit/vision/doc-scanner/android) · [text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) · [QR scanner](https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner).
