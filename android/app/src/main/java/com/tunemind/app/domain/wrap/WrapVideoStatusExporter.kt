package com.tunemind.app.domain.wrap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.tunemind.app.provider.UniversalTrackResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * Android-native 15-second 720x1280 (9:16 HD) MP4 Video Status exporter with embedded AAC audio.
 *
 * Designed specifically for WhatsApp Status / Instagram Reels / TikTok sharing:
 * - Renders the high-res TuneMind Wrap card onto a Surface-backed H.264 encoder with a subtle
 *   animated soundtrack progress bar and #1 track pill.
 * - Remuxes AAC (.m4a) previews directly with zero quality loss, or transcodes MP3 previews
 *   to AAC-LC cleanly via Android MediaCodec.
 * - Falls back gracefully to a crisp silent 15s animated MP4 if offline or no preview is available.
 */
object WrapVideoStatusExporter {
    private const val TAG = "WrapVideoStatusExporter"
    private const val VIDEO_WIDTH = 720
    private const val VIDEO_HEIGHT = 1280
    private const val VIDEO_FPS = 10
    private const val DURATION_SECONDS = 15
    private const val TOTAL_FRAMES = VIDEO_FPS * DURATION_SECONDS
    private const val MAX_DURATION_US = DURATION_SECONDS * 1_000_000L
    private const val FRAME_DURATION_US = 1_000_000L / VIDEO_FPS

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    data class VideoExportResult(
        val uri: Uri,
        val includesAudio: Boolean,
        val soundtrackLabel: String?,
    )

    suspend fun exportStatusVideoToCacheUri(
        context: Context,
        card: WrapCard,
        period: WrapPeriod,
        dna: MusicalDnaProfile?,
        topSongTitle: String?,
        topSongArtist: String?,
        topSongPreviewUrl: String?,
        config: WrapSharePrivacyConfig,
    ): VideoExportResult? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
        // Prune temporary videos older than 20 minutes
        val cutoff = System.currentTimeMillis() - 20 * 60_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { runCatching { it.delete() } }

        val storyConfig = config.copy(format = WrapShareFormat.STORY_9_16)
        val rawBitmap = WrapShareExporter.renderCardBitmap(card, period, dna, storyConfig)
        val scaledBitmap = Bitmap.createScaledBitmap(rawBitmap, VIDEO_WIDTH, VIDEO_HEIGHT, true)
        if (scaledBitmap !== rawBitmap) rawBitmap.recycle()

        val resolvedPreviewUrl = topSongPreviewUrl?.takeIf { it.isNotBlank() }
            ?: if (!topSongTitle.isNullOrBlank()) {
                runCatching {
                    UniversalTrackResolver.resolveTrackBlocking(
                        context = context,
                        cleanTitle = topSongTitle,
                        cleanArtist = topSongArtist.orEmpty(),
                    )?.let { links ->
                        links.previewUrl?.takeIf { it.isNotBlank() }
                            ?: links.audiusStreamUrl?.takeIf { it.isNotBlank() }
                    }
                }.getOrNull()
            } else null

        val downloadedAudio = resolvedPreviewUrl?.let { downloadToTempFile(dir, it) }
        val aacReadyFile = downloadedAudio?.let { prepareAacAudioTrack(dir, it) }
        val soundtrackLabel = topSongTitle?.takeIf { it.isNotBlank() }?.let { t ->
            val artistPart = topSongArtist?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            "$t$artistPart"
        }

        val outFile = File(dir, "tunemind_status_${card.templateId}_${System.currentTimeMillis()}.mp4")
        val accentColor = runCatching { Color.parseColor(card.accentHex) }
            .getOrDefault(Color.parseColor("#F59E0B"))

        try {
            val includedAudio = encodeAndMuxStatusMp4(
                cardBitmap = scaledBitmap,
                aacAudioFile = aacReadyFile,
                outFile = outFile,
                accentColor = accentColor,
                soundtrackLabel = if (aacReadyFile != null) soundtrackLabel else null,
            )
            if (!outFile.exists() || outFile.length() < 1024L) return@withContext null
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            VideoExportResult(
                uri = uri,
                includesAudio = includedAudio,
                soundtrackLabel = soundtrackLabel,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "MP4 status export failed: ${t.message}", t)
            runCatching { outFile.delete() }
            null
        } finally {
            scaledBitmap.recycle()
            if (downloadedAudio != null && downloadedAudio != aacReadyFile) {
                runCatching { downloadedAudio.delete() }
            }
            if (aacReadyFile != null) {
                runCatching { aacReadyFile.delete() }
            }
        }
    }

    private fun downloadToTempFile(dir: File, url: String): File? {
        return runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body ?: return@runCatching null
                val ext = if (url.contains(".m4a", ignoreCase = true)) "m4a" else "mp3"
                val tmp = File(dir, "anthem_src_${System.currentTimeMillis()}.$ext")
                FileOutputStream(tmp).use { out ->
                    body.byteStream().copyTo(out)
                }
                if (tmp.length() > 2048L) tmp else {
                    tmp.delete()
                    null
                }
            }
        }.getOrNull()
    }

    /**
     * Ensures we have an MP4-compatible AAC (`audio/mp4a-latm`) file ready for fast muxing.
     * - If input is already AAC (e.g. iTunes `.m4a`), returns it directly (zero transcoding).
     * - If input is MP3 (e.g. Deezer `.mp3`), transcodes first 15s to AAC-LC `.m4a`.
     */
    private fun prepareAacAudioTrack(dir: File, srcFile: File): File? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(srcFile.absolutePath)
            var audioIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioIdx < 0 || inputFormat == null) return null
            val mime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                return srcFile
            }
            transcodeToAacM4a(dir, srcFile, audioIdx, inputFormat)
        } catch (t: Throwable) {
            Log.w(TAG, "Audio inspect/prepare failed: ${t.message}")
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun transcodeToAacM4a(
        dir: File,
        srcFile: File,
        audioIdx: Int,
        inputFormat: MediaFormat,
    ): File? {
        val outAac = File(dir, "anthem_aac_${System.currentTimeMillis()}.m4a")
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(srcFile.absolutePath)
            extractor.selectTrack(audioIdx)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44_100
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65_536)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(outAac.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrackIdx = -1
            var muxStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            val pcmQueue = ArrayDeque<Pair<ByteArray, Long>>()

            while (!encoderDone) {
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        val pts = extractor.sampleTime
                        if (sampleSize < 0 || pts > MAX_DURATION_US) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && decInfo.size > 0 && decInfo.presentationTimeUs <= MAX_DURATION_US) {
                            val pcm = ByteArray(decInfo.size)
                            outBuf.position(decInfo.offset)
                            outBuf.get(pcm)
                            pcmQueue.addLast(pcm to decInfo.presentationTimeUs)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                }

                while (pcmQueue.isNotEmpty()) {
                    val encInIdx = encoder.dequeueInputBuffer(5_000L)
                    if (encInIdx < 0) break
                    val encInBuf = encoder.getInputBuffer(encInIdx)!!
                    val (pcm, pts) = pcmQueue.removeFirst()
                    encInBuf.clear()
                    val toCopy = pcm.size.coerceAtMost(encInBuf.capacity())
                    encInBuf.put(pcm, 0, toCopy)
                    encoder.queueInputBuffer(encInIdx, 0, toCopy, pts, 0)
                }

                if (decoderDone && pcmQueue.isEmpty()) {
                    val encInIdx = encoder.dequeueInputBuffer(5_000L)
                    if (encInIdx >= 0) {
                        encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                }

                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000L)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxStarted) {
                            muxTrackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxStarted = true
                        }
                    }
                    encOutIdx >= 0 -> {
                        val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                        if (encOutBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxStarted) {
                            encOutBuf.position(encInfo.offset)
                            encOutBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxTrackIdx, encOutBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                        }
                    }
                }
            }

            if (muxStarted) outAac else null
        } catch (t: Throwable) {
            Log.w(TAG, "MP3->AAC transcode failed: ${t.message}")
            runCatching { outAac.delete() }
            null
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.stop(); muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodeAndMuxStatusMp4(
        cardBitmap: Bitmap,
        aacAudioFile: File?,
        outFile: File,
        accentColor: Int,
        soundtrackLabel: String?,
    ): Boolean {
        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var audioExtractor: MediaExtractor? = null
        var audioSrcTrack = -1
        var audioFormat: MediaFormat? = null

        if (aacAudioFile != null && aacAudioFile.exists()) {
            runCatching {
                val ex = MediaExtractor()
                ex.setDataSource(aacAudioFile.absolutePath)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC) {
                        audioSrcTrack = i
                        audioFormat = f
                        ex.selectTrack(i)
                        audioExtractor = ex
                        break
                    }
                }
                if (audioExtractor == null) ex.release()
            }
        }

        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false
        var audioWritten = false

        val srcRect = Rect(0, 0, cardBitmap.width, cardBitmap.height)
        val dstRect = Rect(0, 0, VIDEO_WIDTH, VIDEO_HEIGHT)
        val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) }
        val barFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 12, 8, 20) }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        try {
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var emittedFrames = 0L

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    encoder.signalEndOfInputStream()
                }
                while (true) {
                    val status = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                                if (audioFormat != null) {
                                    audioTrackIndex = muxer.addTrack(audioFormat!!)
                                }
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        status >= 0 -> {
                            val encoded = encoder.getOutputBuffer(status)
                            if (encoded != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                val outInfo = MediaCodec.BufferInfo().apply {
                                    offset = bufferInfo.offset
                                    size = bufferInfo.size
                                    flags = bufferInfo.flags
                                    presentationTimeUs = emittedFrames * FRAME_DURATION_US
                                }
                                muxer.writeSampleData(videoTrackIndex, encoded, outInfo)
                                emittedFrames++
                            }
                            encoder.releaseOutputBuffer(status, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            // Render 150 frames (15.0s @ 10 fps) with animated status progress bar & #1 soundtrack badge
            for (frame in 0 until TOTAL_FRAMES) {
                val canvas: Canvas = inputSurface.lockCanvas(null)
                try {
                    canvas.drawBitmap(cardBitmap, srcRect, dstRect, null)
                    val progress = (frame + 1).toFloat() / TOTAL_FRAMES.toFloat()
                    val barLeft = 56f
                    val barRight = VIDEO_WIDTH - 56f
                    val barTop = VIDEO_HEIGHT - 36f
                    canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + 8f), 4f, 4f, barBgPaint)
                    canvas.drawRoundRect(
                        RectF(barLeft, barTop, barLeft + (barRight - barLeft) * progress, barTop + 8f),
                        4f,
                        4f,
                        barFgPaint,
                    )
                    if (!soundtrackLabel.isNullOrBlank()) {
                        val badgeText = "♪  ${soundtrackLabel.take(40)}"
                        val tw = badgeTextPaint.measureText(badgeText)
                        val pillW = (tw + 38f).coerceAtMost(VIDEO_WIDTH - 96f)
                        val pillX = (VIDEO_WIDTH - pillW) / 2f
                        val pillY = 36f
                        canvas.drawRoundRect(RectF(pillX, pillY, pillX + pillW, pillY + 42f), 21f, 21f, badgeBgPaint)
                        canvas.drawText(badgeText, pillX + 19f, pillY + 29f, badgeTextPaint)
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
                drainEncoder(endOfStream = false)
            }
            drainEncoder(endOfStream = true)
            inputSurface.release()

            // Mux up to 15s of AAC audio samples into the MP4 container
            if (muxerStarted && audioExtractor != null && audioTrackIndex >= 0 && audioSrcTrack >= 0) {
                val audioBuf = ByteBuffer.allocate(65_536)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    audioInfo.offset = 0
                    audioInfo.size = audioExtractor!!.readSampleData(audioBuf, 0)
                    if (audioInfo.size < 0) break
                    val pts = audioExtractor!!.sampleTime
                    if (pts > MAX_DURATION_US) break
                    audioInfo.presentationTimeUs = pts.coerceAtLeast(0L)
                    audioInfo.flags = if ((audioExtractor!!.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(audioTrackIndex, audioBuf, audioInfo)
                    audioWritten = true
                    audioExtractor!!.advance()
                }
            }
            return audioWritten
        } finally {
            runCatching { encoder.stop(); encoder.release() }
            runCatching { if (muxerStarted) muxer.stop() }
            runCatching { muxer.release() }
            runCatching { audioExtractor?.release() }
        }
    }
}
