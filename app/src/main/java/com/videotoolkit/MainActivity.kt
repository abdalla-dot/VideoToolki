package com.videotoolkit

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale

class MainActivity : Activity(), TimelineView.Listener {

    // ------------------------------------------------------------ بيانات الصيغ
    private class VFmt(val label: String, val ext: String, val mime: String, val enc: (Int) -> List<List<String>>)
    private class AFmt(val label: String, val ext: String, val mime: String, val args: List<String>, val useBitrate: Boolean)

    private fun bitrateFor(crf: Int): Long =
        (8_000_000.0 / Math.pow(2.0, (crf - 18) / 6.0)).toLong().coerceAtLeast(500_000L)

    private fun h264(crf: Int, extra: List<String> = emptyList()): List<List<String>> = listOf(
        listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "$crf", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "160k") + extra,
        // بديل إن لم تتوفر libx264 في المكتبة: ترميز عتادي بالهاتف
        listOf("-c:v", "h264_mediacodec", "-b:v", bitrateFor(crf).toString(),
            "-c:a", "aac", "-b:a", "160k") + extra
    )

    private val videoFormats = listOf(
        VFmt("MP4 (H.264 + AAC)", ".mp4", "video/mp4") { h264(it, listOf("-movflags", "+faststart")) },
        VFmt("MKV (H.264 + AAC)", ".mkv", "video/x-matroska") { h264(it) },
        VFmt("MOV (H.264 + AAC)", ".mov", "video/quicktime") { h264(it) },
        VFmt("WEBM (VP9 + Opus)", ".webm", "video/webm") { crf ->
            listOf(
                listOf("-c:v", "libvpx-vp9", "-b:v", "0", "-crf", "$crf", "-deadline", "good",
                    "-cpu-used", "4", "-c:a", "libopus"),
                listOf("-c:v", "libvpx", "-b:v", bitrateFor(crf).toString(), "-c:a", "libvorbis")
            )
        },
        VFmt("AVI (MPEG-4 + MP3)", ".avi", "video/x-msvideo") {
            listOf(listOf("-c:v", "mpeg4", "-q:v", "4", "-c:a", "libmp3lame"))
        },
        VFmt("WMV (WMV2 + WMA)", ".wmv", "video/x-ms-wmv") {
            listOf(listOf("-c:v", "wmv2", "-c:a", "wmav2"))
        },
        VFmt("FLV (FLV + AAC)", ".flv", "video/x-flv") {
            listOf(listOf("-c:v", "flv", "-c:a", "aac"))
        },
        VFmt("MPEG (MPEG-2 + MP2)", ".mpg", "video/mpeg") {
            listOf(listOf("-c:v", "mpeg2video", "-q:v", "4", "-c:a", "mp2"))
        }
    )

    private val audioFormats = listOf(
        AFmt("MP3", ".mp3", "audio/mpeg", listOf("-c:a", "libmp3lame"), true),
        AFmt("AAC (m4a)", ".m4a", "audio/mp4", listOf("-c:a", "aac"), true),
        AFmt("WAV", ".wav", "audio/x-wav", listOf("-c:a", "pcm_s16le"), false),
        AFmt("FLAC", ".flac", "audio/flac", listOf("-c:a", "flac"), false),
        AFmt("OGG (Vorbis)", ".ogg", "audio/ogg", listOf("-c:a", "libvorbis"), true),
        AFmt("OPUS", ".opus", "audio/ogg", listOf("-c:a", "libopus"), true),
        AFmt("WMA", ".wma", "audio/x-ms-wma", listOf("-c:a", "wmav2"), true)
    )

    private val audioCodecs = listOf(
        "AAC" to "aac", "MP3" to "libmp3lame", "AC3" to "ac3", "Opus" to "libopus",
        "FLAC" to "flac", "Vorbis" to "libvorbis", "PCM (WAV)" to "pcm_s16le"
    )
    private val containers = listOf(
        ".mp4" to "video/mp4", ".mkv" to "video/x-matroska", ".mov" to "video/quicktime",
        ".avi" to "video/x-msvideo", ".webm" to "video/webm"
    )
    private val bitrates = listOf("64k", "96k", "128k", "160k", "192k", "256k", "320k")
    private val resolutions = listOf("الأصلية" to 0, "1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360)

    // ------------------------------------------------------------ الحالة
    private var uri: Uri? = null
    private var baseName = "video"
    private var origExt = ".mp4"
    private var durationMs = 0L
    private var busy = false
    private var playingSel = false
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var video: VideoView
    private lateinit var timeline: TimelineView
    private lateinit var tvFile: TextView
    private lateinit var tvInfo: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnPlay: Button
    private lateinit var btnCancel: Button
    private lateinit var progress: ProgressBar

    private lateinit var spVFmt: Spinner
    private lateinit var spCrf: Spinner
    private lateinit var spRes: Spinner
    private lateinit var spAFmt: Spinner
    private lateinit var spABr1: Spinner
    private lateinit var spACodec: Spinner
    private lateinit var spABr2: Spinner
    private lateinit var spCont: Spinner
    private lateinit var spCutMode: Spinner
    private lateinit var spCutAudio: Spinner

    private lateinit var panelConvert: LinearLayout
    private lateinit var panelAudio: LinearLayout
    private lateinit var panelCut: LinearLayout

    // ------------------------------------------------------------ أدوات واجهة
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun btn(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 15f
        setPadding(0, dp(8), 0, dp(2))
    }

    private fun spinner(items: List<String>, sel: Int = 0) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(sel)
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (v in views) addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun fmt(ms: Long): String {
        val t = ms.coerceAtLeast(0L)
        val h = t / 3_600_000
        val m = (t % 3_600_000) / 60_000
        val s = (t % 60_000) / 1000.0
        return String.format(Locale.US, "%02d:%02d:%06.3f", h, m, s)
    }

    private fun sec(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)

    // ------------------------------------------------------------ بناء الواجهة
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = col().apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        root.addView(btn("فتح ملف فيديو") { pickVideo() })
        tvFile = TextView(this).apply { text = "لم يتم اختيار ملف"; setPadding(0, dp(4), 0, dp(4)) }
        root.addView(tvFile)

        video = VideoView(this)
        root.addView(video, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(230)).apply {
            setMargins(0, dp(4), 0, dp(4))
        })
        video.setBackgroundColor(Color.BLACK)

        timeline = TimelineView(this).apply {
            setBackgroundColor(0xFF202020.toInt())
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            listener = this@MainActivity
        }
        root.addView(timeline, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)))

        btnPlay = btn("▶ تشغيل") { togglePlay() }
        root.addView(row(
            btnPlay,
            btn("◀ 1ث") { stepBy(-1000) },
            btn("1ث ▶") { stepBy(1000) }
        ))
        root.addView(row(
            btn("[ تعيين البداية") { setStart() },
            btn("تعيين النهاية ]") { setEnd() },
            btn("تشغيل المحدد") { playSelection() }
        ))
        tvInfo = TextView(this).apply { textSize = 13f; setPadding(0, dp(6), 0, dp(6)) }
        root.addView(tvInfo)

        // التبويبات
        panelConvert = buildConvertPanel()
        panelAudio = buildAudioPanel()
        panelCut = buildCutPanel()
        root.addView(row(
            btn("تحويل الصيغة") { showPanel(0) },
            btn("صوت الفيديو") { showPanel(1) },
            btn("تقطيع") { showPanel(2) }
        ))
        root.addView(panelConvert)
        root.addView(panelAudio)
        root.addView(panelCut)
        showPanel(0)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        root.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(10), 0, 0)
        })
        tvStatus = TextView(this).apply { text = "جاهز" }
        root.addView(tvStatus)
        btnCancel = btn("إلغاء العملية") { FFmpegKit.cancel() }
        btnCancel.isEnabled = false
        root.addView(btnCancel)

        updateInfo()
        handler.post(ticker)
    }

    private fun buildConvertPanel(): LinearLayout {
        val p = col()
        p.addView(label("الصيغة المطلوبة"))
        spVFmt = spinner(videoFormats.map { it.label })
        p.addView(spVFmt)
        p.addView(label("الجودة (CRF): الأقل = جودة أعلى وحجم أكبر. الافتراضي 23"))
        spCrf = spinner((18..32).map { it.toString() }, 5)
        p.addView(spCrf)
        p.addView(label("الدقة"))
        spRes = spinner(resolutions.map { it.first })
        p.addView(spRes)
        p.addView(btn("تحويل ▶") { doConvert() })
        return p
    }

    private fun buildAudioPanel(): LinearLayout {
        val p = col()
        p.addView(label("أ) استخراج الصوت فقط إلى ملف صوتي"))
        spAFmt = spinner(audioFormats.map { it.label })
        p.addView(spAFmt)
        p.addView(label("معدل البت"))
        spABr1 = spinner(bitrates, 4)
        p.addView(spABr1)
        p.addView(btn("استخراج الصوت ▶") { doExtractAudio() })

        p.addView(label("ب) تغيير ترميز الصوت داخل الفيديو (الصورة تبقى بدون إعادة ترميز)"))
        spACodec = spinner(audioCodecs.map { it.first })
        p.addView(spACodec)
        p.addView(label("معدل البت"))
        spABr2 = spinner(bitrates, 4)
        p.addView(spABr2)
        p.addView(label("الحاوية"))
        spCont = spinner(containers.map { it.first }, 1)
        p.addView(spCont)
        p.addView(btn("تحويل الصوت ▶") { doChangeAudioCodec() })
        return p
    }

    private fun buildCutPanel(): LinearLayout {
        val p = col()
        p.addView(label("يستخدم الفترة بين مؤشري البداية (أخضر) والنهاية (أحمر)."))
        p.addView(label("طريقة القص"))
        spCutMode = spinner(listOf("سريع بدون إعادة ترميز (قد يكون تقريبياً)", "دقيق مع إعادة ترميز (أبطأ)"))
        p.addView(spCutMode)
        p.addView(label("الصوت"))
        spCutAudio = spinner(listOf("الاحتفاظ بالصوت", "حذف الصوت"))
        p.addView(spCutAudio)
        p.addView(btn("قص وحفظ ▶") { doCut() })
        return p
    }

    private fun showPanel(i: Int) {
        panelConvert.visibility = if (i == 0) View.VISIBLE else View.GONE
        panelAudio.visibility = if (i == 1) View.VISIBLE else View.GONE
        panelCut.visibility = if (i == 2) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------ اختيار الملف
    private fun pickVideo() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) {
            data?.data?.let { onPicked(it) }
        }
    }

    private fun onPicked(u: Uri) {
        var name = "video.mp4"
        try {
            contentResolver.query(u, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
        } catch (_: Exception) {
        }
        var dur = 0L
        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(this, u)
            dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            r.release()
        } catch (_: Exception) {
        }
        if (dur <= 0) {
            Toast.makeText(this, "تعذّر قراءة الفيديو", Toast.LENGTH_LONG).show()
            return
        }
        uri = u
        val dot = name.lastIndexOf('.')
        baseName = (if (dot > 0) name.substring(0, dot) else name).replace(Regex("[^\\p{L}\\p{N} ._-]"), "_")
        origExt = if (dot > 0) name.substring(dot).lowercase(Locale.US) else ".mp4"
        durationMs = dur
        timeline.durationMs = dur
        timeline.startMs = 0
        timeline.endMs = dur
        timeline.posMs = 0
        playingSel = false
        tvFile.text = name
        video.setVideoURI(u)
        video.setOnPreparedListener { video.seekTo(1) }
        updateInfo()
    }

    // ------------------------------------------------------------ المعاينة والتحكم
    private val ticker = object : Runnable {
        override fun run() {
            if (uri != null) {
                if (video.isPlaying) {
                    val p = video.currentPosition.toLong()
                    timeline.posMs = p
                    if (playingSel && p >= timeline.endMs) {
                        video.pause()
                        playingSel = false
                    }
                    updateInfo()
                }
                btnPlay.text = if (video.isPlaying) "⏸ إيقاف" else "▶ تشغيل"
            }
            handler.postDelayed(this, 100)
        }
    }

    private fun need(): Boolean {
        if (uri == null) {
            Toast.makeText(this, "افتح ملف فيديو أولاً", Toast.LENGTH_SHORT).show()
            return false
        }
        if (busy) {
            Toast.makeText(this, "هناك عملية قيد التنفيذ", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun togglePlay() {
        if (uri == null) return
        playingSel = false
        if (video.isPlaying) video.pause() else video.start()
    }

    private fun stepBy(ms: Long) {
        if (uri == null) return
        val t = (video.currentPosition + ms).coerceIn(0L, durationMs)
        video.seekTo(t.toInt())
        timeline.posMs = t
        updateInfo()
    }

    private fun setStart() {
        if (uri == null) return
        timeline.startMs = minOf(video.currentPosition.toLong(), timeline.endMs)
        updateInfo()
    }

    private fun setEnd() {
        if (uri == null) return
        timeline.endMs = maxOf(video.currentPosition.toLong(), timeline.startMs)
        updateInfo()
    }

    private fun playSelection() {
        if (uri == null) return
        video.seekTo(timeline.startMs.toInt())
        video.start()
        playingSel = true
    }

    override fun onStartChanged(ms: Long) = updateInfo()
    override fun onEndChanged(ms: Long) = updateInfo()
    override fun onSeek(ms: Long) {
        if (uri != null) video.seekTo(ms.toInt())
        updateInfo()
    }

    private fun updateInfo() {
        tvInfo.text = "الموضع: ${fmt(timeline.posMs)}\n" +
            "البداية: ${fmt(timeline.startMs)}   النهاية: ${fmt(timeline.endMs)}\n" +
            "مدة المقطع: ${fmt(maxOf(0L, timeline.endMs - timeline.startMs))}"
    }

    // ------------------------------------------------------------ تنفيذ ffmpeg
    private fun inArg(): String =
        FFmpegKitConfig.getSafParameterForRead(this, uri!!) ?: uri.toString()

    private fun startJob(attempts: List<List<String>>, ext: String, mime: String, totalMs: Long, suffix: String) {
        busy = true
        btnCancel.isEnabled = true
        progress.progress = 0
        tvStatus.text = "جارٍ التنفيذ..."
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val out = File(cacheDir, "job_${System.currentTimeMillis()}$ext")
        runAttempt(0, attempts, out, totalMs, "$baseName$suffix$ext", mime)
    }

    private fun runAttempt(i: Int, attempts: List<List<String>>, out: File, total: Long, outName: String, mime: String) {
        val args = (listOf("-y", "-hide_banner") + attempts[i] + listOf(out.absolutePath)).toTypedArray()
        FFmpegKit.executeWithArgumentsAsync(args, { session ->
            val rc = session.returnCode
            runOnUiThread {
                when {
                    ReturnCode.isSuccess(rc) -> {
                        tvStatus.text = "جارٍ الحفظ..."
                        Thread {
                            val ok = saveToDownloads(out, outName, mime)
                            runOnUiThread {
                                finishJob()
                                if (ok) {
                                    progress.progress = 100
                                    tvStatus.text = "تم. الملف في: التنزيلات/VideoToolkit/$outName"
                                } else {
                                    tvStatus.text = "فشل حفظ الملف"
                                }
                            }
                        }.start()
                    }
                    ReturnCode.isCancel(rc) -> {
                        out.delete()
                        finishJob()
                        tvStatus.text = "تم الإلغاء"
                    }
                    i + 1 < attempts.size -> {
                        out.delete()
                        runAttempt(i + 1, attempts, out, total, outName, mime)
                    }
                    else -> {
                        val log = session.allLogsAsString ?: ""
                        out.delete()
                        finishJob()
                        tvStatus.text = "فشلت العملية"
                        AlertDialog.Builder(this)
                            .setTitle("فشلت العملية")
                            .setMessage(log.takeLast(1500))
                            .setPositiveButton("حسناً", null)
                            .show()
                    }
                }
            }
        }, { /* log */ }, { st ->
            val t = st.time.toLong()
            if (total > 0) {
                val pct = (t * 100 / total).toInt().coerceIn(0, 100)
                runOnUiThread {
                    progress.progress = pct
                    tvStatus.text = "جارٍ التنفيذ... $pct%"
                }
            }
        })
    }

    private fun finishJob() {
        busy = false
        btnCancel.isEnabled = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun saveToDownloads(src: File, name: String, mime: String): Boolean {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VideoToolkit")
            }
            val dst = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            val os = contentResolver.openOutputStream(dst) ?: return false
            os.use { o -> src.inputStream().use { it.copyTo(o) } }
            true
        } catch (e: Exception) {
            false
        } finally {
            src.delete()
        }
    }

    // ------------------------------------------------------------ العمليات
    private fun doConvert() {
        if (!need()) return
        val f = videoFormats[spVFmt.selectedItemPosition]
        val crf = spCrf.selectedItem.toString().toInt()
        val h = resolutions[spRes.selectedItemPosition].second
        val vf = if (h > 0) listOf("-vf", "scale=-2:$h") else emptyList()
        val head = listOf("-i", inArg(), "-map", "0:v:0", "-map", "0:a:0?")
        val attempts = f.enc(crf).map { head + vf + it }
        startJob(attempts, f.ext, f.mime, durationMs, "_converted")
    }

    private fun doExtractAudio() {
        if (!need()) return
        val a = audioFormats[spAFmt.selectedItemPosition]
        var args = listOf("-i", inArg(), "-vn", "-map", "0:a:0") + a.args
        if (a.useBitrate) args = args + listOf("-b:a", spABr1.selectedItem.toString())
        startJob(listOf(args), a.ext, a.mime, durationMs, "_audio")
    }

    private fun doChangeAudioCodec() {
        if (!need()) return
        val codec = audioCodecs[spACodec.selectedItemPosition].second
        val (ext, mime) = containers[spCont.selectedItemPosition]
        var args = listOf("-i", inArg(), "-map", "0:v:0?", "-map", "0:a?", "-c:v", "copy", "-c:a", codec)
        if (codec != "flac" && codec != "pcm_s16le") args = args + listOf("-b:a", spABr2.selectedItem.toString())
        startJob(listOf(args), ext, mime, durationMs, "_newaudio")
    }

    private fun doCut() {
        if (!need()) return
        val s = timeline.startMs
        val e = timeline.endMs
        if (e - s < 50) {
            Toast.makeText(this, "حدد فترة صالحة بين المؤشرين", Toast.LENGTH_SHORT).show()
            return
        }
        val dur = e - s
        val noAudio = spCutAudio.selectedItemPosition == 1
        val head = listOf("-ss", sec(s), "-i", inArg(), "-t", sec(dur), "-map", "0:v:0", "-map", "0:a:0?")
        val tail = if (noAudio) listOf("-an") else emptyList()
        if (spCutMode.selectedItemPosition == 0) {
            val ext = if (origExt.length in 3..5) origExt else ".mp4"
            val mime = if (ext == ".mkv") "video/x-matroska" else if (ext == ".webm") "video/webm" else "video/mp4"
            val args = head + listOf("-c", "copy", "-avoid_negative_ts", "make_zero") + tail
            startJob(listOf(args), ext, mime, dur, "_cut")
        } else {
            val attempts = h264(20, listOf("-movflags", "+faststart")).map { head + it + tail }
            startJob(attempts, ".mp4", "video/mp4", dur, "_cut")
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }
}
