package com.tunemind.app.domain.mpe

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.provider.TuneMindInAppPlayer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class OnDeviceMpeSummary(
    val canonicalTrackKey: String,
    val trackId: String?,
    val title: String,
    val artist: String,
    val durationMs: Long?,
    val sourceType: String,
    val sourceScope: String,
    val primaryBpm: Double?,
    val primaryBpmConfidence: Double?,
    val estimatedKey: String?,
    val estimatedScale: String?,
    val keyConfidence: Double?,
    val vocalPresenceRatio: Double?,
    val percussiveEnergyRatio: Double?,
    val timbralBrightness: Double?,
    val dynamicRangeDb: Double?,
    val meanRmsDb: Double?,
    val spectralCentroidHzMean: Double?,
    val overallConfidence: Double
)

/**
 * Lightweight, non-blocking on-device Musical Perception Engine (MPE) DSP extractor.
 *
 * Guarantees zero UI lag:
 * - Single MIN_PRIORITY background thread with bounded pending queue and 4.5s decode cap.
 * - Reusable primitive DoubleArray FFT buffers (zero per-frame allocations).
 * - Immediate cleanup of decoded/captured RAM buffers (never writes audio to storage).
 * - Never fabricates features on silent/unavailable inputs.
 */
object OnDeviceMpeExtractor {
    private const val TAG = "OnDeviceMpeExtractor"
    private const val TARGET_SR = 22050
    private const val FFT_N = 1024
    private const val HOP_N = 512
    private const val MAX_LOCAL_WINDOW_SEC = 12
    private const val LIVE_MIC_WINDOW_SEC = 10
    private const val MAX_PENDING_JOBS = 8

    private val workerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tunemind-mpe-dsp").apply {
            priority = Thread.MIN_PRIORITY
            isDaemon = true
        }
    }

    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val liveMicActive = AtomicBoolean(false)

    private fun runOnMain(block: () -> Unit) {
        val looper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (looper != null) {
            Handler(looper).post(block)
        } else {
            block()
        }
    }

    private val HANN_WINDOW = DoubleArray(FFT_N) { i ->
        0.5 * (1.0 - cos(2.0 * PI * i / (FFT_N - 1)))
    }

    private val KEY_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    private val KRUMHANSL_MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val KRUMHANSL_MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun enqueueLocalUri(
        context: Context,
        uri: Uri,
        title: String,
        artist: String,
        trackId: String? = null,
        durationMs: Long = 0L
    ) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim().ifBlank { "Unknown Artist" }
        if (cleanTitle.isBlank()) return
        val key = TrackIdentityResolver.buildNormalizedMatchKey(cleanTitle, cleanArtist).ifBlank { return }
        if (MpeTelemetrySync.wasRecentlyAnalyzed(context, key) || inFlightKeys.size >= MAX_PENDING_JOBS) return
        if (!inFlightKeys.add(key)) return

        val appCtx = context.applicationContext
        workerExecutor.execute {
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val pcm = decodeLocalClipPcm(appCtx, uri) ?: return@runCatching
                val summary = analyzeMonoPcm(
                    pcm = pcm,
                    sampleRate = TARGET_SR,
                    canonicalTrackKey = key,
                    trackId = trackId,
                    title = cleanTitle,
                    artist = cleanArtist,
                    durationMs = durationMs.takeIf { it > 0L },
                    sourceType = "android_local_file"
                ) ?: return@runCatching
                MpeTelemetrySync.uploadSummarySync(appCtx, summary)
            }.onFailure { err ->
                Log.d(TAG, "Local MPE extraction notice ($cleanTitle): ${err.message}")
            }
            inFlightKeys.remove(key)
        }
    }

    fun enqueueIfLocalAudioMatches(
        context: Context,
        title: String,
        artist: String,
        trackId: String? = null
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return
        val key = TrackIdentityResolver.buildNormalizedMatchKey(cleanTitle, artist.ifBlank { "Unknown Artist" })
        if (key.isBlank() || MpeTelemetrySync.wasRecentlyAnalyzed(context, key) || inFlightKeys.size >= MAX_PENDING_JOBS) {
            return
        }
        val appCtx = context.applicationContext
        workerExecutor.execute {
            runCatching {
                val localMatch = TuneMindInAppPlayer.findMatchingLocalAudio(appCtx, cleanTitle, artist) ?: return@runCatching
                if (!inFlightKeys.add(key)) return@runCatching
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    val pcm = decodeLocalClipPcm(appCtx, localMatch.contentUri) ?: return@runCatching
                    val summary = analyzeMonoPcm(
                        pcm = pcm,
                        sampleRate = TARGET_SR,
                        canonicalTrackKey = key,
                        trackId = trackId,
                        title = localMatch.title.ifBlank { cleanTitle },
                        artist = localMatch.artist.ifBlank { artist.ifBlank { "Unknown Artist" } },
                        durationMs = localMatch.durationMs.takeIf { it > 0L },
                        sourceType = "android_local_file"
                    ) ?: return@runCatching
                    MpeTelemetrySync.uploadSummarySync(appCtx, summary)
                } finally {
                    inFlightKeys.remove(key)
                }
            }
        }
    }

    /**
     * Scans up to [maxTracks] local songs (prioritizing recent history matches, then MediaStore songs)
     * once in the background so users build real MPE acoustic DNA without needing to replay tracks first.
     */
    fun warmupLocalLibraryAsync(
        context: Context,
        preferredHints: List<Pair<String, String>> = emptyList(),
        maxTracks: Int = 3
    ) {
        val appCtx = context.applicationContext
        workerExecutor.execute {
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                var queued = 0
                for ((t, a) in preferredHints.take(6)) {
                    if (queued >= maxTracks) break
                    val match = TuneMindInAppPlayer.findMatchingLocalAudio(appCtx, t, a) ?: continue
                    val key = TrackIdentityResolver.buildNormalizedMatchKey(match.title, match.artist.ifBlank { a })
                    if (key.isBlank() || MpeTelemetrySync.wasRecentlyAnalyzed(appCtx, key)) continue
                    enqueueLocalUri(appCtx, match.contentUri, match.title, match.artist.ifBlank { a }, durationMs = match.durationMs)
                    queued += 1
                }
                if (queued < maxTracks) {
                    val libSongs = TuneMindInAppPlayer.queryLocalAudioLibrary(appCtx, limit = 12)
                    for (song in libSongs) {
                        if (queued >= maxTracks) break
                        val key = TrackIdentityResolver.buildNormalizedMatchKey(song.title, song.artist)
                        if (key.isBlank() || MpeTelemetrySync.wasRecentlyAnalyzed(appCtx, key)) continue
                        enqueueLocalUri(appCtx, song.contentUri, song.title, song.artist, durationMs = song.durationMs)
                        queued += 1
                    }
                }
            }
        }
    }

    /**
     * Explicit opt-in live room ear (`RECORD_AUDIO`) for speaker playback.
     * Captures up to 10 seconds directly into RAM, extracts MPE features, discards buffer immediately.
     */
    fun listenRoomSampleAsync(
        context: Context,
        titleHint: String?,
        artistHint: String?,
        onProgress: (Boolean) -> Unit,
        onComplete: (OnDeviceMpeSummary?, String?) -> Unit
    ) {
        val appCtx = context.applicationContext
        if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runOnMain { onComplete(null, "Microphone permission is needed to listen to speaker audio.") }
            return
        }
        if (!liveMicActive.compareAndSet(false, true)) {
            runOnMain { onComplete(null, "Already listening…") }
            return
        }
        val postProgress: (Boolean) -> Unit = { active -> runOnMain { onProgress(active) } }
        val postDone: (OnDeviceMpeSummary?, String?) -> Unit = { s, err -> runOnMain { onComplete(s, err) } }
        postProgress(true)

        workerExecutor.execute {
            var recorder: AudioRecord? = null
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val targetSamples = TARGET_SR * LIVE_MIC_WINDOW_SEC
                val minBuf = AudioRecord.getMinBufferSize(
                    TARGET_SR,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    TARGET_SR,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    postDone(null, "Microphone unavailable right now.")
                    return@execute
                }

                val pcm = FloatArray(targetSamples)
                val chunk = ShortArray(2048)
                var written = 0
                val deadline = SystemClock.elapsedRealtime() + (LIVE_MIC_WINDOW_SEC * 1000L) + 1500L

                recorder.startRecording()
                while (written < targetSamples && liveMicActive.get() && SystemClock.elapsedRealtime() < deadline) {
                    val read = recorder.read(chunk, 0, min(chunk.size, targetSamples - written))
                    if (read > 0) {
                        for (i in 0 until read) {
                            pcm[written + i] = chunk[i] / 32768f
                        }
                        written += read
                    }
                }
                runCatching { recorder.stop() }

                if (written < TARGET_SR * 3) {
                    postDone(null, "Not enough audio captured yet.")
                    return@execute
                }
                val clippedPcm = if (written == pcm.size) pcm else pcm.copyOf(written)
                val resolvedTitle = titleHint?.trim()?.takeIf { it.isNotBlank() } ?: "Live Acoustic Session"
                val resolvedArtist = artistHint?.trim()?.takeIf { it.isNotBlank() } ?: "Detected Playback"
                val key = TrackIdentityResolver.buildNormalizedMatchKey(resolvedTitle, resolvedArtist)

                val summary = analyzeMonoPcm(
                    pcm = clippedPcm,
                    sampleRate = TARGET_SR,
                    canonicalTrackKey = key,
                    trackId = null,
                    title = resolvedTitle,
                    artist = resolvedArtist,
                    durationMs = null,
                    sourceType = "android_live_mic"
                )
                if (summary == null) {
                    postDone(null, "Audio too quiet — play music louder on speaker to capture MPE.")
                    return@execute
                }
                if (!titleHint.isNullOrBlank()) {
                    MpeTelemetrySync.uploadSummarySync(appCtx, summary)
                }
                postDone(summary, null)
            } catch (e: Exception) {
                postDone(null, "Live MPE listen error: ${e.message}")
            } finally {
                runCatching { recorder?.release() }
                liveMicActive.set(false)
                postProgress(false)
            }
        }
    }

    fun cancelLiveListen() {
        liveMicActive.set(false)
    }

    private fun decodeLocalClipPcm(context: Context, uri: Uri): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null
            extractor.selectTrack(audioTrackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            if (durationUs in 1L..5_000_000L) return null

            if (durationUs > 20_000_000L) {
                val seekUs = min((durationUs * 0.25).toLong(), 45_000_000L)
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2

            val maxSamples = TARGET_SR * MAX_LOCAL_WINDOW_SEC
            val outPcm = FloatArray(maxSamples)
            var outCount = 0
            var resamplePhase = 0.0

            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            val deadline = SystemClock.elapsedRealtime() + 4_500L

            while (!sawOutputEos && outCount < maxSamples && SystemClock.elapsedRealtime() < deadline) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val size = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val newFmt = codec.outputFormat
                    if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcSampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                    }
                    if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcChannels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                    }
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalFrames = shortBuf.remaining() / srcChannels
                        val step = srcSampleRate.toDouble() / TARGET_SR.toDouble()

                        var srcPos = resamplePhase
                        while (srcPos < totalFrames && outCount < maxSamples) {
                            val frameIdx = srcPos.toInt()
                            var monoSum = 0.0f
                            val base = frameIdx * srcChannels
                            for (ch in 0 until srcChannels) {
                                monoSum += shortBuf.get(base + ch) / 32768f
                            }
                            outPcm[outCount++] = monoSum / srcChannels
                            srcPos += step
                        }
                        resamplePhase = srcPos - totalFrames
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true
                    }
                }
            }

            if (outCount < TARGET_SR * 3) return null
            return if (outCount == outPcm.size) outPcm else outPcm.copyOf(outCount)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    internal fun analyzeMonoPcm(
        pcm: FloatArray,
        sampleRate: Int,
        canonicalTrackKey: String,
        trackId: String?,
        title: String,
        artist: String,
        durationMs: Long?,
        sourceType: String
    ): OnDeviceMpeSummary? {
        if (pcm.size < sampleRate * 2) return null

        val nFrames = ((pcm.size - FFT_N) / HOP_N) + 1
        if (nFrames < 16) return null

        val re = DoubleArray(FFT_N)
        val im = DoubleArray(FFT_N)
        val mag = DoubleArray(FFT_N / 2)
        val prevMag = DoubleArray(FFT_N / 2)

        val rmsDbList = DoubleArray(nFrames)
        val fluxList = DoubleArray(nFrames)
        val centroidList = DoubleArray(nFrames)
        val brightnessList = DoubleArray(nFrames)
        val vocalFrameScore = DoubleArray(nFrames)
        val chromaSum = DoubleArray(12)

        val hzPerBin = sampleRate.toDouble() / FFT_N.toDouble()
        val bin300 = max(1, (300.0 / hzPerBin).roundToInt())
        val bin3400 = min(FFT_N / 2 - 1, (3400.0 / hzPerBin).roundToInt())
        val bin2000 = min(FFT_N / 2 - 1, (2000.0 / hzPerBin).roundToInt())
        val bin3500 = min(FFT_N / 2 - 1, (3500.0 / hzPerBin).roundToInt())
        val bin8000 = min(FFT_N / 2 - 1, (8000.0 / hzPerBin).roundToInt())
        val binLowMax = min(FFT_N / 2 - 1, (2000.0 / hzPerBin).roundToInt())

        val binPitchClass = IntArray(FFT_N / 2) { b ->
            val f = b * hzPerBin
            if (f in 75.0..2100.0) {
                (((12.0 * (ln(f / 440.0) / ln(2.0)) + 69.0).roundToInt() % 12) + 12) % 12
            } else -1
        }

        var activeFrames = 0
        var sumRmsDb = 0.0
        var peakAmp = 0.0

        for (fIdx in 0 until nFrames) {
            val offset = fIdx * HOP_N
            var frameSq = 0.0
            for (i in 0 until FFT_N) {
                val s = pcm[offset + i].toDouble()
                val absS = kotlin.math.abs(s)
                if (absS > peakAmp) peakAmp = absS
                frameSq += s * s
                re[i] = s * HANN_WINDOW[i]
                im[i] = 0.0
            }
            val rms = sqrt(frameSq / FFT_N)
            val rmsDb = 20.0 * log10(max(rms, 1e-7))
            rmsDbList[fIdx] = rmsDb

            fftRadix2(re, im)

            var magSum = 1e-9
            var weightedFreqSum = 0.0
            var highEnergy = 0.0
            var totalEnergy = 1e-12
            var vocalBandEnergy = 0.0
            var airBandEnergy = 0.0
            var flux = 0.0
            var magGeoLogSum = 0.0
            var magArithSum = 0.0
            var vocalBins = 0

            for (b in 1 until FFT_N / 2) {
                val m = sqrt(re[b] * re[b] + im[b] * im[b])
                mag[b] = m
                val p = m * m
                totalEnergy += p
                magSum += m
                weightedFreqSum += (b * hzPerBin) * m
                if (b >= bin2000) highEnergy += p
                if (b in bin300..bin3400) {
                    vocalBandEnergy += p
                    magGeoLogSum += ln(max(m, 1e-9))
                    magArithSum += m
                    vocalBins += 1
                }
                if (b in bin3500..bin8000) airBandEnergy += p
                if (fIdx > 0) {
                    val diff = m - prevMag[b]
                    if (diff > 0.0) flux += diff
                }
                val pc = binPitchClass[b]
                if (pc >= 0 && b <= binLowMax && rmsDb > -52.0) {
                    chromaSum[pc] += m
                }
                prevMag[b] = m
            }

            fluxList[fIdx] = flux / max(magSum, 1e-6)
            centroidList[fIdx] = weightedFreqSum / magSum
            brightnessList[fIdx] = highEnergy / totalEnergy

            if (rmsDb > -52.0) {
                activeFrames += 1
                sumRmsDb += rmsDb
                val midRatio = vocalBandEnergy / totalEnergy
                val airRatio = airBandEnergy / totalEnergy
                val geom = kotlin.math.exp(magGeoLogSum / max(1, vocalBins))
                val arith = magArithSum / max(1, vocalBins)
                val flatness = geom / max(arith, 1e-9)
                // Moderate vocal cues: presence in 300-3400Hz + moderate air + non-noisy tonality
                vocalFrameScore[fIdx] = (
                    0.50 * min(1.0, midRatio / 0.55) +
                    0.30 * min(1.0, airRatio / 0.04) +
                    0.20 * (1.0 - min(1.0, flatness / 0.65))
                )
            }
        }

        if (activeFrames < 10) return null
        val meanRmsDb = sumRmsDb / activeFrames
        if (meanRmsDb < -52.0 || peakAmp < 1e-4) return null

        val sortedDb = rmsDbList.copyOf().apply { sort() }
        val p10 = sortedDb[(sortedDb.size * 0.10).toInt().coerceIn(0, sortedDb.lastIndex)]
        val p95 = sortedDb[(sortedDb.size * 0.95).toInt().coerceIn(0, sortedDb.lastIndex)]
        val dynamicRangeDb = max(0.0, p95 - p10)

        // Percussive energy ratio from transient normalized spectral flux spikes
        val meanFlux = fluxList.average()
        val percussiveRatio = min(0.95, max(0.02, (meanFlux - 0.06) / 0.32))

        val meanCentroid = centroidList.average()
        val meanBrightness = min(1.0, max(0.0, brightnessList.average() * 2.2))

        // Vocal presence modulated by active temporal flux variance (rejects static organ/piano sustain)
        var modFlux = 0.0
        for (i in 1 until nFrames) {
            modFlux += kotlin.math.abs(vocalFrameScore[i] - vocalFrameScore[i - 1])
        }
        val avgVocalMod = modFlux / max(1, nFrames - 1)
        val modulationGate = min(1.0, avgVocalMod / 0.045)
        var voicedFrames = 0
        for (i in 0 until nFrames) {
            if (rmsDbList[i] > -52.0 && vocalFrameScore[i] * (0.4 + 0.6 * modulationGate) >= 0.48) {
                voicedFrames += 1
            }
        }
        val vocalPresenceRatio = (voicedFrames.toDouble() / activeFrames).coerceIn(0.0, 1.0)

        // Tempo estimation via onset flux autocorrelation across [60..185 BPM]
        val fps = sampleRate.toDouble() / HOP_N.toDouble()
        val (bpm, bpmConf) = estimateTempoAutocorr(fluxList, fps)

        // Key estimation via Krumhansl-Schmuckler major/minor template matching
        val (estKey, estScale, keyConf) = estimateKey(chromaSum)

        val overallConf = ((bpmConf * 0.4 + keyConf * 0.3 + min(1.0, activeFrames / 120.0) * 0.3)).coerceIn(0.25, 0.92)

        return OnDeviceMpeSummary(
            canonicalTrackKey = canonicalTrackKey,
            trackId = trackId,
            title = title,
            artist = artist,
            durationMs = durationMs,
            sourceType = sourceType,
            sourceScope = "preview_clip",
            primaryBpm = (bpm * 100.0).roundToInt() / 100.0,
            primaryBpmConfidence = (bpmConf * 1000.0).roundToInt() / 1000.0,
            estimatedKey = estKey,
            estimatedScale = estScale,
            keyConfidence = (keyConf * 1000.0).roundToInt() / 1000.0,
            vocalPresenceRatio = (vocalPresenceRatio * 1000.0).roundToInt() / 1000.0,
            percussiveEnergyRatio = (percussiveRatio * 1000.0).roundToInt() / 1000.0,
            timbralBrightness = (meanBrightness * 1000.0).roundToInt() / 1000.0,
            dynamicRangeDb = (dynamicRangeDb * 100.0).roundToInt() / 100.0,
            meanRmsDb = (meanRmsDb * 100.0).roundToInt() / 100.0,
            spectralCentroidHzMean = (meanCentroid * 100.0).roundToInt() / 100.0,
            overallConfidence = (overallConf * 1000.0).roundToInt() / 1000.0
        )
    }

    private fun estimateTempoAutocorr(flux: DoubleArray, fps: Double): Pair<Double, Double> {
        val mean = flux.average()
        val centered = DoubleArray(flux.size) { max(0.0, flux[it] - mean) }
        val minLag = max(8, ((60.0 / 185.0) * fps).roundToInt())
        val maxLag = min(flux.size / 2, ((60.0 / 60.0) * fps).roundToInt())
        if (maxLag <= minLag) return 100.0 to 0.35

        var bestLag = minLag
        var bestScore = -1.0
        val scores = DoubleArray(maxLag - minLag + 1)

        for (lag in minLag..maxLag) {
            var num = 0.0
            var denA = 0.0
            var denB = 0.0
            val limit = centered.size - lag
            for (i in 0 until limit) {
                val a = centered[i]
                val b = centered[i + lag]
                num += a * b
                denA += a * a
                denB += b * b
            }
            val norm = if (denA * denB > 1e-12) num / sqrt(denA * denB) else 0.0
            scores[lag - minLag] = norm
            if (norm > bestScore) {
                bestScore = norm
                bestLag = lag
            }
        }
        val sorted = scores.copyOf().apply { sort() }
        val med = sorted[sorted.size / 2]
        val bpm = (60.0 * fps) / bestLag.toDouble()
        val conf = min(0.92, max(0.25, bestScore - med * 0.5 + 0.25))
        return bpm to conf
    }

    private fun estimateKey(chroma: DoubleArray): Triple<String?, String?, Double> {
        val sum = chroma.sum()
        if (sum <= 1e-6) return Triple(null, null, 0.2)
        val normChroma = DoubleArray(12) { chroma[it] / sum }

        var bestRoot = 0
        var bestScale = "major"
        var bestCorr = -1.0
        var secondCorr = -1.0

        for (root in 0 until 12) {
            val majCorr = pearsonRotate(normChroma, KRUMHANSL_MAJOR, root)
            val minCorr = pearsonRotate(normChroma, KRUMHANSL_MINOR, root)
            for ((scale, corr) in listOf("major" to majCorr, "minor" to minCorr)) {
                if (corr > bestCorr) {
                    secondCorr = bestCorr
                    bestCorr = corr
                    bestRoot = root
                    bestScale = scale
                } else if (corr > secondCorr) {
                    secondCorr = corr
                }
            }
        }
        if (bestCorr < 0.28) return Triple(null, null, 0.3)
        val margin = max(0.0, bestCorr - secondCorr)
        val conf = min(0.88, max(0.35, 0.45 + margin * 1.4 + (bestCorr - 0.3) * 0.3))
        return Triple(KEY_NAMES[bestRoot], bestScale, conf)
    }

    private fun pearsonRotate(a: DoubleArray, template: DoubleArray, shift: Int): Double {
        var meanA = 0.0
        var meanB = 0.0
        for (i in 0 until 12) {
            meanA += a[(i + shift) % 12]
            meanB += template[i]
        }
        meanA /= 12.0
        meanB /= 12.0
        var num = 0.0
        var da = 0.0
        var db = 0.0
        for (i in 0 until 12) {
            val x = a[(i + shift) % 12] - meanA
            val y = template[i] - meanB
            num += x * y
            da += x * x
            db += y * y
        }
        val denom = sqrt(da * db)
        return if (denom > 1e-9) num / denom else 0.0
    }

    private fun fftRadix2(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = -2.0 * PI / len
            val wStepRe = cos(ang)
            val wStepIm = sin(ang)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vIdx = i + k + half
                    val vRe = re[vIdx] * wRe - im[vIdx] * wIm
                    val vIm = re[vIdx] * wIm + im[vIdx] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[vIdx] = uRe - vRe
                    im[vIdx] = uIm - vIm
                    val nextWRe = wRe * wStepRe - wIm * wStepIm
                    wIm = wRe * wStepIm + wIm * wStepRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
