package com.example.whiteboardnotes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

enum class Mode { DRAW, LASSO, PENDING_PASTE }

data class ViewTransform(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun toScreen(p: Offset) = Offset(p.x * scale + offset.x, p.y * scale + offset.y)
    fun toWorld(p: Offset) = Offset((p.x - offset.x) / scale, (p.y - offset.y) / scale)
}

data class ClipboardImage(val imageId: String, val width: Int, val height: Int)

data class PendingPaste(
    val imageId: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

class WhiteboardController(context: Context) {
    private val appContext = context.applicationContext
    private val filesDir = appContext.filesDir
    private val pastesDir = File(filesDir, "pastes").apply { mkdirs() }
    private val stateFile = File(filesDir, "whiteboard_state.json")
    private val density = appContext.resources.displayMetrics.density

    var elements by mutableStateOf<List<Element>>(emptyList())
        private set
    val pasteBitmaps = mutableStateMapOf<String, Bitmap>()
    var colorIndex by mutableIntStateOf(0)
        private set
    var sizeIndex by mutableIntStateOf(2) // 默认 8px
        private set
    var mode by mutableStateOf(Mode.DRAW)
        private set
    /** 非空时显示“复制/粘贴”浮动按钮，值为按钮组左上角的屏幕像素坐标。 */
    var floatingPos by mutableStateOf<Offset?>(null)
        private set
    var paletteOpen by mutableStateOf(false)
        private set
    var textDialogOpen by mutableStateOf(false)
        private set
    var currentStroke by mutableStateOf<Element.Stroke?>(null)
        private set
    var lassoPoints by mutableStateOf<List<Offset>>(emptyList())
        private set
    var pendingPaste by mutableStateOf<PendingPaste?>(null)
        private set
    var viewportSize by mutableStateOf(IntSize.Zero)
        private set
    var viewTransform by mutableStateOf(ViewTransform())
        private set

    /** 世界坐标里的“页面”范围，仅用于旋转屏幕时把内容整体适配进新视口。 */
    private var page = Rect(0f, 0f, 0f, 0f)
    private var clipboard: ClipboardImage? = null
    private var floatReturnPos: Offset? = null
    private var savedViewport: IntSize? = null
    private var savedTransform: ViewTransform? = null
    private val history = ArrayDeque<List<Element>>()
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveMutex = Mutex()
    private var saveSeq = 0L
    private var savedSeq = 0L

    init {
        load()
    }

    // ---------------- 视口与坐标 ----------------

    fun onViewportChanged(size: IntSize) {
        if (size.width <= 0 || size.height <= 0 || size == viewportSize) return
        val first = viewportSize == IntSize.Zero
        viewportSize = size
        if (first) {
            val sv = savedViewport
            val st = savedTransform
            savedViewport = null
            savedTransform = null
            if (sv != null && st != null && sv == size) {
                viewTransform = st
                return
            }
            if (page.width <= 0f) {
                page = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())
            }
        }
        fitPage()
        scheduleSave()
    }

    private fun fitPage() {
        val vw = viewportSize.width.toFloat()
        val vh = viewportSize.height.toFloat()
        if (vw <= 0f || vh <= 0f || page.width <= 0f || page.height <= 0f) return
        val s = min(vw / page.width, vh / page.height)
        val offX = (vw - page.width * s) / 2f - page.left * s
        val offY = (vh - page.height * s) / 2f - page.top * s
        viewTransform = ViewTransform(s, Offset(offX, offY))
    }

    fun screenToWorld(p: Offset): Offset = viewTransform.toWorld(p)

    private fun visibleWorldCenter(): Offset =
        viewTransform.toWorld(Offset(viewportSize.width / 2f, viewportSize.height / 2f))

    // ---------------- 绘画 ----------------

    fun startStroke(world: Offset) {
        if (mode != Mode.DRAW) return
        val width = BRUSH_SIZES[sizeIndex] / viewTransform.scale
        currentStroke = Element.Stroke(
            points = listOf(world),
            color = PALETTE_COLORS[colorIndex],
            width = width,
        )
    }

    fun addStrokePoint(world: Offset) {
        val s = currentStroke ?: return
        val last = s.points.last()
        if ((world - last).getDistance() < 0.3f) return
        currentStroke = s.copy(points = s.points + world)
    }

    fun finishStroke() {
        val s = currentStroke ?: return
        currentStroke = null
        pushHistory()
        elements = elements + s
        expandPageFor(s)
        scheduleSave()
    }

    fun cancelStroke() {
        currentStroke = null
    }

    // ---------------- 长按菜单 ----------------

    fun onCanvasLongPress(screenPos: Offset) {
        if (mode != Mode.DRAW || paletteOpen || textDialogOpen) return
        val w = viewportSize.width.toFloat()
        val h = viewportSize.height.toFloat()
        val boxW = 140f * density
        val boxH = 48f * density
        val margin = 8f * density
        val bottomReserve = 88f * density
        var x = screenPos.x - boxW / 2f
        var y = screenPos.y - boxH - 16f * density
        if (y < margin) y = screenPos.y + 16f * density
        x = x.coerceIn(margin, max(margin, w - boxW - margin))
        y = y.coerceIn(margin, max(margin, h - bottomReserve - boxH - margin))
        floatingPos = Offset(x, y)
    }

    fun dismissFloating() {
        floatingPos = null
    }

    fun hasClipboard(): Boolean = clipboard != null

    // ---------------- 复制（自由画线框选） ----------------

    fun onCopyButtonClick() {
        if (mode != Mode.DRAW) return
        floatReturnPos = floatingPos
        floatingPos = null
        paletteOpen = false
        mode = Mode.LASSO
        lassoPoints = emptyList()
    }

    fun updateLasso(points: List<Offset>) {
        lassoPoints = points.toList()
    }

    fun finishLasso(screenPoints: List<Offset>) {
        if (mode != Mode.LASSO) return
        lassoPoints = emptyList()
        mode = Mode.DRAW
        if (screenPoints.size >= 3) {
            val worldPts = screenPoints.map { viewTransform.toWorld(it) }
            createClipboard(worldPts)
        }
        floatingPos = floatReturnPos
        floatReturnPos = null
    }

    fun cancelLasso() {
        lassoPoints = emptyList()
        mode = Mode.DRAW
        floatingPos = floatReturnPos
        floatReturnPos = null
    }

    private fun createClipboard(worldPts: List<Offset>) {
        val minX = worldPts.minOf { it.x }
        val maxX = worldPts.maxOf { it.x }
        val minY = worldPts.minOf { it.y }
        val maxY = worldPts.maxOf { it.y }
        val w = ceil(maxX - minX).toInt().coerceAtLeast(1)
        val h = ceil(maxY - minY).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val path = Path().apply {
            moveTo(worldPts[0].x - minX, worldPts[0].y - minY)
            for (i in 1 until worldPts.size) {
                lineTo(worldPts[i].x - minX, worldPts[i].y - minY)
            }
            close()
        }
        canvas.save()
        canvas.clipPath(path)
        canvas.drawColor(Color.WHITE)
        canvas.translate(-minX, -minY)
        BoardRenderer.drawElements(canvas, elements, pasteBitmaps)
        canvas.restore()
        val id = "clip_${System.currentTimeMillis()}_${System.nanoTime() % 100000}"
        pasteBitmaps[id] = bmp
        clipboard = ClipboardImage(id, w, h)
        cleanupUnusedBitmaps()
    }

    // ---------------- 粘贴 ----------------

    fun onPasteButtonClick() {
        val clip = clipboard ?: return
        val bmp = pasteBitmaps[clip.imageId] ?: return
        if (mode != Mode.DRAW) return
        floatingPos = null
        paletteOpen = false
        val center = visibleWorldCenter()
        pendingPaste = PendingPaste(
            imageId = clip.imageId,
            x = center.x - bmp.width / 2f,
            y = center.y - bmp.height / 2f,
            width = bmp.width.toFloat(),
            height = bmp.height.toFloat(),
        )
        mode = Mode.PENDING_PASTE
    }

    fun dragPendingPaste(deltaScreen: Offset) {
        val p = pendingPaste ?: return
        val s = viewTransform.scale
        if (s <= 0f) return
        pendingPaste = p.copy(
            x = p.x + deltaScreen.x / s,
            y = p.y + deltaScreen.y / s,
        )
    }

    fun confirmPendingPaste() {
        val p = pendingPaste ?: return
        if (mode != Mode.PENDING_PASTE) return
        pushHistory()
        val e = Element.PasteElement(p.imageId, p.x, p.y, p.width, p.height)
        elements = elements + e
        expandPageFor(e)
        pendingPaste = null
        mode = Mode.DRAW
        scheduleSave()
    }

    fun cancelPendingPaste() {
        pendingPaste = null
        mode = Mode.DRAW
    }

    // ---------------- 删除 / 撤销 / 清屏 ----------------

    private fun pushHistory() {
        history.addLast(elements)
        while (history.size > 100) history.removeFirst()
    }

    private fun performUndo() {
        if (history.isEmpty()) return
        elements = history.removeLast()
        cleanupUnusedBitmaps()
        scheduleSave()
    }

    fun onDeleteSingleClick() {
        paletteOpen = false
        when (mode) {
            Mode.LASSO -> cancelLasso()
            Mode.PENDING_PASTE -> cancelPendingPaste()
            Mode.DRAW -> performUndo()
        }
    }

    fun onDeleteLongPress() {
        paletteOpen = false
        textDialogOpen = false
        floatingPos = null
        lassoPoints = emptyList()
        floatReturnPos = null
        pendingPaste = null
        mode = Mode.DRAW
        currentStroke = null
        if (elements.isNotEmpty()) {
            pushHistory()
            elements = emptyList()
            cleanupUnusedBitmaps()
            scheduleSave()
        }
    }

    // ---------------- 颜色 / 粗细 / 文字 ----------------

    fun onColorButtonClick() {
        if (mode != Mode.DRAW) return
        floatingPos = null
        paletteOpen = !paletteOpen
    }

    fun closePalette() {
        paletteOpen = false
    }

    fun selectColor(index: Int) {
        if (index in PALETTE_COLORS.indices) {
            colorIndex = index
            scheduleSave()
        }
    }

    fun selectSize(index: Int) {
        if (index in BRUSH_SIZES.indices) {
            sizeIndex = index
            scheduleSave()
        }
    }

    fun onTextButtonClick() {
        if (mode != Mode.DRAW) return
        floatingPos = null
        paletteOpen = false
        textDialogOpen = true
    }

    fun closeTextDialog() {
        textDialogOpen = false
    }

    fun commitText(raw: String) {
        textDialogOpen = false
        val text = raw.trim()
        if (text.isEmpty()) return
        val fontSize = max(48f, BRUSH_SIZES[sizeIndex] * 6f) / viewTransform.scale
        val (tw, th) = BoardRenderer.measureText(text, fontSize)
        val center = visibleWorldCenter()
        val e = Element.TextElement(
            text = text,
            x = center.x - tw / 2f,
            y = center.y - th / 2f,
            color = PALETTE_COLORS[colorIndex],
            fontSize = fontSize,
        )
        pushHistory()
        elements = elements + e
        expandPageFor(e)
        scheduleSave()
    }

    // ---------------- 页面范围 ----------------

    private fun expandPageFor(e: Element) {
        var l: Float
        var t: Float
        var r: Float
        var b: Float
        when (e) {
            is Element.Stroke -> {
                val xs = e.points.map { it.x }
                val ys = e.points.map { it.y }
                val pad = e.width / 2f
                l = xs.min() - pad
                r = xs.max() + pad
                t = ys.min() - pad
                b = ys.max() + pad
            }
            is Element.TextElement -> {
                val (tw, th) = BoardRenderer.measureText(e.text, e.fontSize)
                l = e.x
                t = e.y
                r = e.x + tw
                b = e.y + th
            }
            is Element.PasteElement -> {
                l = e.x
                t = e.y
                r = e.x + e.width
                b = e.y + e.height
            }
        }
        if (page.width <= 0f) {
            page = Rect(l, t, r, b)
        } else {
            page = Rect(min(page.left, l), min(page.top, t), max(page.right, r), max(page.bottom, b))
        }
    }

    private fun cleanupUnusedBitmaps() {
        val referenced = HashSet<String>()
        fun collect(list: List<Element>) {
            for (e in list) {
                if (e is Element.PasteElement) referenced.add(e.imageId)
            }
        }
        collect(elements)
        for (h in history) collect(h)
        pendingPaste?.imageId?.let { referenced.add(it) }
        clipboard?.imageId?.let { referenced.add(it) }
        val unused = pasteBitmaps.keys.filter { it !in referenced }
        for (id in unused) pasteBitmaps.remove(id)
    }

    // ---------------- 持久化 ----------------

    fun saveNow() {
        scheduleSave()
    }

    private fun scheduleSave() {
        val seq = ++saveSeq
        val json = serializeState()
        val referencedIds = elements.mapNotNull { (it as? Element.PasteElement)?.imageId }.distinct()
        val bitmapsToSave = referencedIds.mapNotNull { id -> pasteBitmaps[id]?.let { id to it } }
        saveScope.launch {
            saveMutex.withLock {
                try {
                    if (seq < savedSeq) return@withLock
                    for ((id, bmp) in bitmapsToSave) {
                        val f = File(pastesDir, "$id.png")
                        if (!f.exists()) {
                            val tmp = File(pastesDir, "$id.png.tmp")
                            tmp.outputStream().use { out ->
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                            }
                            tmp.renameTo(f)
                        }
                    }
                    val tmp = File(filesDir, "whiteboard_state.json.tmp")
                    tmp.writeText(json)
                    if (!tmp.renameTo(stateFile)) {
                        stateFile.delete()
                        tmp.renameTo(stateFile)
                    }
                    savedSeq = seq
                } catch (e: Exception) {
                    Log.e("Whiteboard", "save failed", e)
                }
            }
        }
    }

    private fun serializeState(): String {
        val root = JSONObject()
        try {
            root.put("version", 1)
            root.put("pageL", page.left.toDouble())
            root.put("pageT", page.top.toDouble())
            root.put("pageW", page.width.toDouble())
            root.put("pageH", page.height.toDouble())
            root.put("colorIndex", colorIndex)
            root.put("sizeIndex", sizeIndex)
            if (viewportSize.width > 0 && viewportSize.height > 0) {
                root.put("viewW", viewportSize.width)
                root.put("viewH", viewportSize.height)
                root.put("viewScale", viewTransform.scale.toDouble())
                root.put("viewOffX", viewTransform.offset.x.toDouble())
                root.put("viewOffY", viewTransform.offset.y.toDouble())
            }
            val arr = JSONArray()
            for (e in elements) {
                val o = JSONObject()
                when (e) {
                    is Element.Stroke -> {
                        o.put("type", "stroke")
                        o.put("color", e.color)
                        o.put("width", e.width.toDouble())
                        val pa = JSONArray()
                        for (p in e.points) {
                            pa.put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble()))
                        }
                        o.put("points", pa)
                    }
                    is Element.TextElement -> {
                        o.put("type", "text")
                        o.put("text", e.text)
                        o.put("x", e.x.toDouble())
                        o.put("y", e.y.toDouble())
                        o.put("color", e.color)
                        o.put("fontSize", e.fontSize.toDouble())
                    }
                    is Element.PasteElement -> {
                        o.put("type", "paste")
                        o.put("imageId", e.imageId)
                        o.put("x", e.x.toDouble())
                        o.put("y", e.y.toDouble())
                        o.put("width", e.width.toDouble())
                        o.put("height", e.height.toDouble())
                    }
                }
                arr.put(o)
            }
            root.put("elements", arr)
        } catch (e: Exception) {
            Log.e("Whiteboard", "serialize failed", e)
        }
        return root.toString()
    }

    private fun load() {
        try {
            if (!stateFile.exists()) return
            val root = JSONObject(stateFile.readText())
            val pl = root.optDouble("pageL", 0.0).toFloat()
            val pt = root.optDouble("pageT", 0.0).toFloat()
            val pw = root.optDouble("pageW", 0.0).toFloat()
            val ph = root.optDouble("pageH", 0.0).toFloat()
            if (pw > 0f && ph > 0f) {
                page = Rect(pl, pt, pl + pw, pt + ph)
            }
            colorIndex = root.optInt("colorIndex", 0).coerceIn(PALETTE_COLORS.indices)
            sizeIndex = root.optInt("sizeIndex", 2).coerceIn(BRUSH_SIZES.indices)
            val vw = root.optInt("viewW", 0)
            val vh = root.optInt("viewH", 0)
            val vs = root.optDouble("viewScale", 1.0).toFloat()
            if (vw > 0 && vh > 0 && vs > 0f) {
                savedViewport = IntSize(vw, vh)
                savedTransform = ViewTransform(
                    scale = vs,
                    offset = Offset(
                        root.optDouble("viewOffX", 0.0).toFloat(),
                        root.optDouble("viewOffY", 0.0).toFloat(),
                    ),
                )
            }
            val arr = root.optJSONArray("elements") ?: return
            val list = ArrayList<Element>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                when (o.optString("type")) {
                    "stroke" -> {
                        val pa = o.optJSONArray("points") ?: continue
                        val pts = ArrayList<Offset>(pa.length())
                        for (j in 0 until pa.length()) {
                            val pair = pa.optJSONArray(j) ?: continue
                            pts.add(Offset(pair.optDouble(0).toFloat(), pair.optDouble(1).toFloat()))
                        }
                        if (pts.isNotEmpty()) {
                            list.add(
                                Element.Stroke(
                                    points = pts,
                                    color = o.optInt("color", Color.BLACK),
                                    width = o.optDouble("width", 4.0).toFloat(),
                                )
                            )
                        }
                    }
                    "text" -> {
                        val txt = o.optString("text")
                        if (txt.isNotEmpty()) {
                            list.add(
                                Element.TextElement(
                                    text = txt,
                                    x = o.optDouble("x", 0.0).toFloat(),
                                    y = o.optDouble("y", 0.0).toFloat(),
                                    color = o.optInt("color", Color.BLACK),
                                    fontSize = o.optDouble("fontSize", 48.0).toFloat(),
                                )
                            )
                        }
                    }
                    "paste" -> {
                        val id = o.optString("imageId")
                        if (id.isEmpty()) continue
                        val bmp = pasteBitmaps[id] ?: loadPasteBitmap(id)?.also { pasteBitmaps[id] = it }
                        if (bmp != null) {
                            list.add(
                                Element.PasteElement(
                                    imageId = id,
                                    x = o.optDouble("x", 0.0).toFloat(),
                                    y = o.optDouble("y", 0.0).toFloat(),
                                    width = o.optDouble("width", bmp.width.toDouble()).toFloat(),
                                    height = o.optDouble("height", bmp.height.toDouble()).toFloat(),
                                )
                            )
                        }
                    }
                }
            }
            elements = list
            // 重启后“删除上一步”仍可逐步撤销已保存的内容
            history.clear()
            for (i in max(0, list.size - 100) until list.size) {
                history.addLast(list.take(i))
            }
        } catch (e: Exception) {
            Log.e("Whiteboard", "load failed", e)
        }
    }

    private fun loadPasteBitmap(id: String): Bitmap? {
        val f = File(pastesDir, "$id.png")
        if (!f.exists()) return null
        return try {
            BitmapFactory.decodeFile(f.absolutePath)
        } catch (e: Exception) {
            Log.e("Whiteboard", "decode paste failed: $id", e)
            null
        }
    }
}
