package com.scanbuddy.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scanbuddy.app.databinding.ActivityMainBinding
import com.scanbuddy.app.data.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private enum class Screen { CAMERA, CROP, RESULT }

    private lateinit var b: ActivityMainBinding
    private var imageCapture: ImageCapture? = null
    private lateinit var documentRepository: DocumentRepository
    private var currentDocumentId: Long? = null

    private val pages = mutableListOf<Bitmap>()
    private var photo: Bitmap? = null      // photo being cropped
    private var flat: Bitmap? = null       // straightened page, no filter
    private var shown: Bitmap? = null      // straightened page with filter applied
    private var filter = DocScanner.Filter.MAGIC
    private var screen = Screen.CAMERA

    private val askCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startCamera() else toast("Camera permission is needed to scan. You can still use Gallery.")
        }

    private val pickImage =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) { loadFromUri(uri) }
                if (bmp == null) toast("Could not open that image") else openCrop(bmp)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        documentRepository = DocumentRepository(this)
        currentDocumentId = intent.getLongExtra(EXTRA_DOCUMENT_ID, -1L).takeIf { it > 0L }
        currentDocumentId?.let { id ->
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) { documentRepository.loadPages(id) }
                pages.clear(); pages.addAll(saved)
                b.btnExport.text = "PDF (${pages.size})"
                if (saved.isNotEmpty()) toast("Loaded ${saved.size} saved pages")
            }
        }
        b.btnSavedDocuments.setOnClickListener { startActivity(Intent(this, DocumentListActivity::class.java)) }

        if (!DocScanner.init()) toast("Computer vision engine failed to load")

        b.btnCapture.setOnClickListener { capture() }
        b.btnGallery.setOnClickListener { pickImage.launch("image/*") }
        b.btnExport.setOnClickListener { exportPdf() }

        b.btnRetake.setOnClickListener { show(Screen.CAMERA) }
        b.btnAuto.setOnClickListener { photo?.let { openCrop(it) } }
        b.btnCropDone.setOnClickListener { finishCrop() }

        b.btnOriginal.setOnClickListener { setFilter(DocScanner.Filter.ORIGINAL) }
        b.btnGray.setOnClickListener { setFilter(DocScanner.Filter.GRAY) }
        b.btnBw.setOnClickListener { setFilter(DocScanner.Filter.BW) }
        b.btnMagic.setOnClickListener { setFilter(DocScanner.Filter.MAGIC) }
        b.btnRotate.setOnClickListener { rotatePage() }
        b.btnOcr.setOnClickListener { runOcr() }
        b.btnAddPage.setOnClickListener { addPage() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (screen == Screen.CAMERA) finish() else show(Screen.CAMERA)
            }
        })

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) startCamera() else askCamera.launch(Manifest.permission.CAMERA)
    }

    // ---------- screens ----------

    private fun show(s: Screen) {
        screen = s
        b.cameraGroup.visibility = if (s == Screen.CAMERA) android.view.View.VISIBLE else android.view.View.GONE
        b.cropGroup.visibility = if (s == Screen.CROP) android.view.View.VISIBLE else android.view.View.GONE
        b.resultGroup.visibility = if (s == Screen.RESULT) android.view.View.VISIBLE else android.view.View.GONE
    }

    // ---------- camera ----------

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build()
                .also { it.setSurfaceProvider(b.previewView.surfaceProvider) }
            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .build()
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capture() {
        val ic = imageCapture ?: return toast("Camera not ready")
        ic.takePicture(
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val rotation = image.imageInfo.rotationDegrees
                    val bmp = image.toBitmap()
                    image.close()
                    lifecycleScope.launch {
                        val ready = withContext(Dispatchers.Default) {
                            scaleDown(rotate(bmp, rotation))
                        }
                        openCrop(ready)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    toast("Capture failed: ${exception.message}")
                }
            }
        )
    }

    // ---------- crop ----------

    private fun openCrop(bmp: Bitmap) {
        photo = bmp
        lifecycleScope.launch {
            val corners = withContext(Dispatchers.Default) { DocScanner.detectCorners(bmp) }
            b.cropView.setImage(bmp, corners)
            show(Screen.CROP)
        }
    }

    private fun finishCrop() {
        val src = photo ?: return
        val corners = b.cropView.getCorners()
        lifecycleScope.launch {
            flat = withContext(Dispatchers.Default) { DocScanner.warp(src, corners) }
            setFilter(filter)
            show(Screen.RESULT)
        }
    }

    // ---------- result ----------

    private fun setFilter(f: DocScanner.Filter) {
        filter = f
        val base = flat ?: return
        lifecycleScope.launch {
            val out = withContext(Dispatchers.Default) { DocScanner.applyFilter(base, f) }
            shown = out
            b.resultImage.setImageBitmap(out)
        }
    }

    private fun rotatePage() {
        val base = flat ?: return
        lifecycleScope.launch {
            flat = withContext(Dispatchers.Default) { DocScanner.rotate90(base) }
            setFilter(filter)
        }
    }

    private fun addPage() {
        val page = shown ?: return
        pages.add(page)
        lifecycleScope.launch {
            val id = currentDocumentId ?: withContext(Dispatchers.IO) {
                documentRepository.createDocument("Scan ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date())}")
            }.also { currentDocumentId = it }
            withContext(Dispatchers.IO) { documentRepository.addPage(id, page) }
            b.btnExport.text = "PDF (${pages.size})"
            toast("Page ${pages.size} saved")
            show(Screen.CAMERA)
        }
    }

    private fun runOcr() {
        val page = shown ?: return
        toast("Reading text...")
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(page, 0))
            .addOnSuccessListener { result ->
                val text = result.text.ifBlank { "No text found on this page." }
                MaterialAlertDialogBuilder(this)
                    .setTitle("Extracted text")
                    .setMessage(text)
                    .setPositiveButton("Copy") { _, _ ->
                        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("ScanBuddy", text))
                        toast("Copied")
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }
            .addOnFailureListener { toast("OCR failed: ${it.message}") }
    }

    // ---------- PDF ----------

    private fun exportPdf() {
        if (pages.isEmpty()) return toast("Scan a page and tap Add page first")
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { PdfExporter.export(this@MainActivity, pages) }
            val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Save or share PDF"))
        }
    }

    // ---------- bitmap helpers ----------

    private fun rotate(bmp: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bmp
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun scaleDown(bmp: Bitmap, maxDim: Int = 2400): Bitmap {
        val big = max(bmp.width, bmp.height)
        if (big <= maxDim) return bmp
        val f = maxDim.toFloat() / big
        return Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
    }

    private fun loadFromUri(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
        val bmp = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val orientation = contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
        return rotate(bmp, degrees)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object { const val EXTRA_DOCUMENT_ID = "com.scanbuddy.app.EXTRA_DOCUMENT_ID" }
}
