package com.scanbuddy.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max

/** All computer-vision work lives here: edge detection, auto-crop, perspective fix, filters. */
object DocScanner {

    enum class Filter { ORIGINAL, GRAY, BW, MAGIC }

    private var ready = false

    fun init(): Boolean {
        if (!ready) ready = OpenCVLoader.initLocal()
        return ready
    }

    /**
     * Finds the document edges: blur -> Canny edges -> contours -> largest 4-point convex shape.
     * Returns corners in bitmap coordinates, ordered top-left, top-right, bottom-right, bottom-left.
     */
    fun detectCorners(bitmap: Bitmap): List<PointF> {
        val full = Mat()
        Utils.bitmapToMat(bitmap, full)

        // Work on a smaller copy: faster and less noisy
        val workHeight = 600.0
        val ratio = full.rows() / workHeight
        val small = Mat()
        Imgproc.resize(full, small, Size(full.cols() / ratio, workHeight))

        val gray = Mat()
        Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)

        val edges = Mat()
        Imgproc.Canny(gray, edges, 60.0, 180.0)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        Imgproc.dilate(edges, edges, kernel)

        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        contours.sortByDescending { Imgproc.contourArea(it) }

        val minArea = small.rows() * small.cols() * 0.15
        var found: List<Point>? = null
        for (c in contours.take(8)) {
            if (Imgproc.contourArea(c) < minArea) break
            val c2f = MatOfPoint2f(*c.toArray())
            val peri = Imgproc.arcLength(c2f, true)
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(c2f, approx, 0.02 * peri, true)
            if (approx.total() == 4L && Imgproc.isContourConvex(MatOfPoint(*approx.toArray()))) {
                found = approx.toArray().toList()
                break
            }
        }

        val result = if (found != null) {
            order(found.map { PointF((it.x * ratio).toFloat(), (it.y * ratio).toFloat()) })
        } else {
            // Nothing detected: start with a frame slightly inside the photo, user can drag it
            val mx = bitmap.width * 0.05f
            val my = bitmap.height * 0.05f
            listOf(
                PointF(mx, my),
                PointF(bitmap.width - mx, my),
                PointF(bitmap.width - mx, bitmap.height - my),
                PointF(mx, bitmap.height - my)
            )
        }
        listOf(full, small, gray, edges, kernel).forEach { it.release() }
        return result
    }

    /** Orders 4 points as TL, TR, BR, BL. */
    private fun order(p: List<PointF>): List<PointF> {
        val tl = p.minBy { it.x + it.y }
        val br = p.maxBy { it.x + it.y }
        val tr = p.minBy { it.y - it.x }
        val bl = p.maxBy { it.y - it.x }
        return listOf(tl, tr, br, bl)
    }

    /** Straightens the area inside the 4 corners into a flat, front-on page. */
    fun warp(bitmap: Bitmap, corners: List<PointF>): Bitmap {
        val (tl, tr, br, bl) = corners
        val w = max(dist(tl, tr), dist(bl, br)).toInt().coerceAtLeast(10)
        val h = max(dist(tl, bl), dist(tr, br)).toInt().coerceAtLeast(10)

        val src = Mat()
        Utils.bitmapToMat(bitmap, src)
        val from = MatOfPoint2f(
            Point(tl.x.toDouble(), tl.y.toDouble()),
            Point(tr.x.toDouble(), tr.y.toDouble()),
            Point(br.x.toDouble(), br.y.toDouble()),
            Point(bl.x.toDouble(), bl.y.toDouble())
        )
        val to = MatOfPoint2f(
            Point(0.0, 0.0), Point(w - 1.0, 0.0),
            Point(w - 1.0, h - 1.0), Point(0.0, h - 1.0)
        )
        val m = Imgproc.getPerspectiveTransform(from, to)
        val dst = Mat()
        Imgproc.warpPerspective(src, dst, m, Size(w.toDouble(), h.toDouble()))
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(dst, out)
        listOf(src, dst, m, from, to).forEach { it.release() }
        return out
    }

    fun applyFilter(bitmap: Bitmap, filter: Filter): Bitmap {
        if (filter == Filter.ORIGINAL) return bitmap
        val src = Mat()
        Utils.bitmapToMat(bitmap, src)
        val out = Mat()

        when (filter) {
            Filter.GRAY -> {
                val g = Mat()
                Imgproc.cvtColor(src, g, Imgproc.COLOR_RGBA2GRAY)
                Imgproc.cvtColor(g, out, Imgproc.COLOR_GRAY2RGBA)
                g.release()
            }
            Filter.BW -> {
                // Adaptive threshold: crisp black text, white paper, even on uneven lighting
                val g = Mat()
                Imgproc.cvtColor(src, g, Imgproc.COLOR_RGBA2GRAY)
                val t = Mat()
                Imgproc.adaptiveThreshold(
                    g, t, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    Imgproc.THRESH_BINARY, 25, 12.0
                )
                Imgproc.cvtColor(t, out, Imgproc.COLOR_GRAY2RGBA)
                g.release(); t.release()
            }
            Filter.MAGIC -> {
                // Remove shadows: divide each pixel by the blurred "paper background", keep colour
                val rgb = Mat()
                Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
                val bg = Mat()
                val k = (max(rgb.cols(), rgb.rows()) / 20) or 1
                Imgproc.GaussianBlur(rgb, bg, Size(k.toDouble(), k.toDouble()), 0.0)
                val norm = Mat()
                Core.divide(rgb, bg, norm, 255.0)
                val boosted = Mat()
                norm.convertTo(boosted, CvType.CV_8UC3, 1.15, -15.0)
                Imgproc.cvtColor(boosted, out, Imgproc.COLOR_RGB2RGBA)
                listOf(rgb, bg, norm, boosted).forEach { it.release() }
            }
            else -> {}
        }
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(out, result)
        src.release(); out.release()
        return result
    }

    fun rotate90(bitmap: Bitmap): Bitmap {
        val m = Matrix().apply { postRotate(90f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    private fun dist(a: PointF, b: PointF) = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
}
