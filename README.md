# ScanBuddy

A CamScanner-style document scanner for Android, built with Kotlin, CameraX and OpenCV.

## What it does

- Live camera scan, or pick a photo from the gallery
- Automatic edge detection (Canny edges, contour search, largest 4-corner shape)
- Drag the 4 corners to fix the edges by hand
- Perspective correction: a tilted photo becomes a flat, front-on page
- Filters: Original, Gray, B&W (adaptive threshold), Magic colour (shadow removal)
- Rotate, multi-page documents
- Export to PDF and share or save it
- OCR: extract text from a page and copy it (on-device, Latin script)
- Persistent local documents using Room: saved page images, document list, open, rename and delete

## Get the APK (easiest: no installs on your PC)

1. Create a new GitHub repository and upload this whole folder (including the hidden `.github` folder).
2. Open the **Actions** tab, choose **Build APK**, press **Run workflow**.
3. When it finishes (about 5-8 minutes), open the run and download **ScanBuddy-debug-apk**.
4. Unzip it, copy `app-debug.apk` to your phone and install it (allow "install unknown apps" if asked).

## Get the APK with Android Studio

1. Install Android Studio and open this folder.
2. Wait for Gradle sync to finish.
3. Menu: **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
4. The file appears in `app/build/outputs/apk/debug/app-debug.apk`.

## Project layout

| File | Job |
| --- | --- |
| `DocScanner.kt` | All OpenCV work: edges, corners, warp, filters |
| `CropView.kt` | Draggable 4-corner editor |
| `MainActivity.kt` | Camera, screens, OCR, PDF sharing |
| `PdfExporter.kt` | Builds the PDF |
| `data/ScanDatabase.kt` | Room entities, DAO and database |
| `data/DocumentRepository.kt` | Persists page images and document metadata |
| `DocumentListActivity.kt` | Browse, open, rename and delete saved documents |

## Not included yet

Cloud sync, accounts, e-signatures, watermark removal, password-protected PDFs,
Urdu/Arabic OCR, ID-card and batch modes. Each can be added on top of this base.

## Local storage details

Room stores document and page metadata in `scanbuddy.db`. Page images are JPEG files in the app-private `files/scans/pages` directory. They are not placed in shared storage. Deleting a document removes its image files and its Room rows. The app does not require storage permission.

## Page management (Room storage update)

Open **Saved documents** and tap **Pages** on a document to manage its saved pages.

- Rename a page (the name is stored in Room).
- Move a page up or down; PDF/page loading order follows the saved order.
- Delete an individual page; its private image file is deleted and remaining page positions are compacted.

The Room database is upgraded from schema version 1 to version 2 with a migration that adds `pageName`; existing documents and page records are retained.
