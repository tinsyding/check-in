package com.jf.checkin.logic.aiwen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.jf.checkin.data.remote.AiwenClassroomClient
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min

/**
 * 爱问云「录制微课」离线 MP4 合成器：
 * 1. 通过 STS 拉取微课目录下的 `info.plist`、录音文件（`upime.mp3` 等）与插入的课件图片；
 * 2. 将 MP3 等音频通过 Android `MediaCodec` 转码为标准 AAC-LC（`.m4a` 临时文件）；
 * 3. 按 15 fps 增量推进 [UpimeTimeline.PlaybackState]，由 [UpimeCanvasRenderer] 绘制板书帧，
 *    借助 `MediaCodec` (H.264) + `MediaMuxer` 封装为带原声的通用 `.mp4` 视频。
 */
object AiwenMiniMp4Exporter {

    private const val VIDEO_FPS = 15
    private const val VIDEO_BITRATE = 1_500_000
    private const val VIDEO_IFRAME_INTERVAL_SEC = 2
    private const val AUDIO_AAC_BITRATE = 96_000
    private const val CODEC_TIMEOUT_US = 10_000L

    data class ExportProgress(
        val stage: String,
        val percent: Int? = null
    )

    data class ExportResult(
        val mp4File: File,
        val displayName: String,
        val durationMs: Long,
        val width: Int,
        val height: Int
    )

    fun exportRecordedMini(
        client: AiwenClassroomClient,
        item: AiwenClassroomClient.CloudItem,
        detail: AiwenClassroomClient.MiniFileDetail,
        cacheDir: File,
        onProgress: (ExportProgress) -> Unit = {}
    ): ExportResult {
        checkNotCancelled()
        val locPath = detail.locationPath.ifBlank { item.locationPath }
        val loc = detail.location.ifBlank { item.location }.trimEnd('/')
        if (locPath.isEmpty() || loc.isEmpty()) {
            throw AiwenClassroomClient.Problem("该微课缺少资源路径，无法导出")
        }

        onProgress(ExportProgress("正在获取微课授权…", 2))
        val sts = client.getOssReadSts(locPath)

        onProgress(ExportProgress("正在下载板书轨迹…", 6))
        val plistUrl = AiwenClassroomClient.buildOssSignedGetUrl(sts, "$loc/info.plist")
        val plistBytes = AiwenClassroomClient.download(plistUrl)
        val doc = try {
            UpimeTimeline.parse(
                jsonText = String(plistBytes, StandardCharsets.UTF_8),
                fallbackDurationSec = max(detail.durationSec, item.duration)
            )
        } catch (e: IllegalArgumentException) {
            throw AiwenClassroomClient.Problem(e.message ?: "微课板书数据解析失败")
        }

        val workDir = File(cacheDir, "aiwen_mini_work_${System.currentTimeMillis()}").apply { mkdirs() }
        val displayName = AiwenCloudFileHelper.normalizeMiniVideoName(detail.name.ifBlank { item.name })
        val (outFile, safeName) = AiwenCloudFileHelper.createDownloadCacheFile(cacheDir, displayName)
        val loadedImages = HashMap<String, Bitmap>()
        var succeeded = false

        try {
            // 1. 下载课件插图
            val refImages = doc.referencedImages.toList()
            if (refImages.isNotEmpty()) {
                onProgress(ExportProgress("正在下载课件图片（0/${refImages.size}）…", 10))
                refImages.forEachIndexed { idx, addr ->
                    checkNotCancelled()
                    val bmp = downloadImageBestEffort(sts, loc, addr)
                    if (bmp != null) {
                        loadedImages[addr] = bmp
                        loadedImages[addr.substringAfterLast('/')] = bmp
                    }
                    val pct = 10 + ((idx + 1) * 8 / refImages.size)
                    onProgress(ExportProgress("正在下载课件图片（${idx + 1}/${refImages.size}）…", pct))
                }
            }

            // 2. 下载并准备音频（转为标准 AAC .m4a）
            var preparedAudioM4a: File? = null
            var audioDurationMs = 0L
            val audioName = doc.audioPath
            if (!audioName.isNullOrBlank()) {
                checkNotCancelled()
                onProgress(ExportProgress("正在下载微课录音…", 20))
                val rawAudioFile = downloadAudioBestEffort(client, sts, loc, audioName, workDir)
                if (rawAudioFile != null && rawAudioFile.length() > 0L) {
                    onProgress(ExportProgress("正在转码音频…", 26))
                    val transcodeOut = File(workDir, "audio_aac.m4a")
                    audioDurationMs = prepareAacAudioTrack(rawAudioFile, transcodeOut)
                    if (transcodeOut.exists() && transcodeOut.length() > 0L) {
                        preparedAudioM4a = transcodeOut
                    }
                }
            }

            // 3. 合成 H.264 + AAC 到目标 MP4
            val totalDurationMs = max(doc.durationMs, audioDurationMs).coerceAtLeast(1000L)
            val (outW, outH) = UpimeTimeline.computeOutputDimensions(doc.viewportWidth, doc.viewportHeight)

            encodeWhiteboardAndMux(
                doc = doc,
                images = loadedImages,
                audioM4aFile = preparedAudioM4a,
                totalDurationMs = totalDurationMs,
                outWidth = outW,
                outHeight = outH,
                outputMp4 = outFile,
                onProgress = { ratio, currentMs ->
                    val pct = (30 + (ratio * 66f).toInt()).coerceIn(30, 96)
                    onProgress(
                        ExportProgress(
                            stage = "正在合成视频 ${formatClock(currentMs)} / ${formatClock(totalDurationMs)}…",
                            percent = pct
                        )
                    )
                }
            )

            onProgress(ExportProgress("正在完成封装…", 99))
            if (!outFile.exists() || outFile.length() <= 0L) {
                throw AiwenClassroomClient.Problem("视频合成失败，未生成有效 MP4 文件")
            }
            succeeded = true
            return ExportResult(
                mp4File = outFile,
                displayName = safeName,
                durationMs = totalDurationMs,
                width = outW,
                height = outH
            )
        } finally {
            loadedImages.values.distinct().forEach { runCatching { it.recycle() } }
            loadedImages.clear()
            workDir.deleteRecursively()
            if (!succeeded) {
                runCatching { outFile.delete() }
            }
        }
    }

    private fun downloadImageBestEffort(
        sts: AiwenClassroomClient.OssReadSts,
        loc: String,
        addr: String
    ): Bitmap? {
        val candidates = ArrayList<String>(3)
        if (addr.startsWith("https://")) {
            candidates.add(addr)
        } else {
            val clean = addr.trimStart('/')
            candidates.add(AiwenClassroomClient.buildOssSignedGetUrl(sts, "$loc/$clean"))
            if (!clean.startsWith("Resources/")) {
                candidates.add(AiwenClassroomClient.buildOssSignedGetUrl(sts, "$loc/Resources/$clean"))
            }
        }
        for (url in candidates) {
            val bytes = runCatching { AiwenClassroomClient.download(url) }.getOrNull() ?: continue
            val bmp = decodeScaledBitmap(bytes, maxEdge = 1600)
            if (bmp != null) return bmp
        }
        return null
    }

    private fun decodeScaledBitmap(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (max(w / sample, h / sample) > maxEdge) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun downloadAudioBestEffort(
        client: AiwenClassroomClient,
        sts: AiwenClassroomClient.OssReadSts,
        loc: String,
        audioPath: String,
        workDir: File
    ): File? {
        val fileName = audioPath.substringAfterLast('/').ifBlank { "upime.mp3" }
        val candidates = LinkedHashSet<String>()
        if (audioPath.startsWith("https://")) {
            candidates.add(audioPath)
        } else {
            val clean = audioPath.trimStart('/')
            candidates.add(AiwenClassroomClient.buildOssSignedGetUrl(sts, "$loc/$clean"))
            candidates.add(AiwenClassroomClient.buildOssSignedGetUrl(sts, "$loc/$fileName"))
            candidates.add(AiwenClassroomClient.buildOssSignedGetUrl(sts, "$loc/Resources/$fileName"))
        }
        val target = File(workDir, "audio_src_$fileName")
        for (url in candidates) {
            checkNotCancelled()
            val ok = runCatching {
                client.downloadFileTo(url, target)
                target.exists() && target.length() > 0L
            }.getOrDefault(false)
            if (ok) return target
        }
        return null
    }

    /**
     * 将任意可解码的录音文件（常见为 `upime.mp3`）转为标准 AAC-LC `.m4a`；
     * 若源文件本身已是 AAC，则直接无损封装。返回音频时长（毫秒）。
     */
    private fun prepareAacAudioTrack(inputFile: File, outputM4a: File): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || inputFormat == null) return 0L
            extractor.selectTrack(audioTrackIdx)

            val mime = inputFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            // 已是 AAC 时直接透传封装，避免二次有损压缩
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                val muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    val outTrack = muxer.addTrack(inputFormat)
                    muxer.start()
                    val buf = ByteBuffer.allocate(256 * 1024)
                    val info = MediaCodec.BufferInfo()
                    var lastPts = -1L
                    while (true) {
                        checkNotCancelled()
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) break
                        val rawPts = extractor.sampleTime.coerceAtLeast(0L)
                        info.offset = 0
                        info.size = sampleSize
                        info.presentationTimeUs = if (rawPts <= lastPts) lastPts + 1L else rawPts
                        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(outTrack, buf, info)
                        lastPts = info.presentationTimeUs
                        extractor.advance()
                    }
                    return max(durationUs / 1000L, lastPts / 1000L)
                } finally {
                    runCatching { muxer.stop() }
                    runCatching { muxer.release() }
                }
            }

            // 解码 MP3/其他音频 -> PCM -> AAC-LC 编码并写入临时 .m4a
            val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val decoder = MediaCodec.createDecoderByType(mime)
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            val muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            try {
                decoder.configure(inputFormat, null, null, 0)
                decoder.start()

                val encFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    sampleRate,
                    channelCount
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_AAC_BITRATE)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                }
                encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()

                val decInfo = MediaCodec.BufferInfo()
                val encInfo = MediaCodec.BufferInfo()
                var extractorDone = false
                var decoderDone = false
                var encoderInputEosSent = false
                var encoderDone = false
                var muxerStarted = false
                var outTrack = -1
                var totalPcmSamplesPerChannel = 0L
                var lastMuxPtsUs = -1L

                // 待送入 AAC 编码器的 PCM 字节缓冲
                var pendingPcm: ByteArray? = null
                var pendingOffset = 0
                var pendingPtsUs = 0L

                while (!encoderDone) {
                    checkNotCancelled()

                    // 1) 送数据到解码器
                    if (!extractorDone) {
                        val inIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                extractorDone = true
                            } else {
                                decoder.queueInputBuffer(
                                    inIdx, 0, sampleSize,
                                    extractor.sampleTime.coerceAtLeast(0L), 0
                                )
                                extractor.advance()
                            }
                        }
                    }

                    // 2) 若没有挂起 PCM，从解码器取一块 PCM
                    if (pendingPcm == null && !decoderDone) {
                        val outIdx = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                        if (outIdx >= 0) {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (decInfo.size > 0 && outBuf != null) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                val chunk = ByteArray(decInfo.size)
                                outBuf.get(chunk)
                                pendingPcm = chunk
                                pendingOffset = 0
                                pendingPtsUs = (totalPcmSamplesPerChannel * 1_000_000L) / sampleRate
                                totalPcmSamplesPerChannel += (decInfo.size / (2 * channelCount))
                            }
                            val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            decoder.releaseOutputBuffer(outIdx, false)
                            if (isEos) {
                                decoderDone = true
                            }
                        }
                    }

                    // 3) 将 PCM 送入 AAC 编码器
                    val curPcm = pendingPcm
                    if (curPcm != null) {
                        val encInIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                        if (encInIdx >= 0) {
                            val encInBuf = encoder.getInputBuffer(encInIdx)!!
                            encInBuf.clear()
                            val remain = curPcm.size - pendingOffset
                            val toCopy = min(remain, encInBuf.remaining())
                            encInBuf.put(curPcm, pendingOffset, toCopy)
                            val chunkPts = pendingPtsUs +
                                ((pendingOffset / (2 * channelCount)) * 1_000_000L) / sampleRate
                            encoder.queueInputBuffer(encInIdx, 0, toCopy, chunkPts, 0)
                            pendingOffset += toCopy
                            if (pendingOffset >= curPcm.size) {
                                pendingPcm = null
                            }
                        }
                    } else if (decoderDone && !encoderInputEosSent) {
                        val encInIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                        if (encInIdx >= 0) {
                            encoder.queueInputBuffer(
                                encInIdx, 0, 0,
                                (totalPcmSamplesPerChannel * 1_000_000L) / sampleRate,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            encoderInputEosSent = true
                        }
                    }

                    // 4) 从 AAC 编码器拉取输出并写入 muxer
                    drainLoop@ while (true) {
                        val encOutIdx = encoder.dequeueOutputBuffer(encInfo, CODEC_TIMEOUT_US)
                        when {
                            encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break@drainLoop
                            encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                if (!muxerStarted) {
                                    outTrack = muxer.addTrack(encoder.outputFormat)
                                    muxer.start()
                                    muxerStarted = true
                                }
                            }
                            encOutIdx >= 0 -> {
                                val outBuf = encoder.getOutputBuffer(encOutIdx)
                                val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                                if (!isConfig && encInfo.size > 0 && outBuf != null && muxerStarted) {
                                    outBuf.position(encInfo.offset)
                                    outBuf.limit(encInfo.offset + encInfo.size)
                                    val safePts = if (encInfo.presentationTimeUs <= lastMuxPtsUs) {
                                        lastMuxPtsUs + 1L
                                    } else {
                                        encInfo.presentationTimeUs
                                    }
                                    encInfo.presentationTimeUs = safePts
                                    muxer.writeSampleData(outTrack, outBuf, encInfo)
                                    lastMuxPtsUs = safePts
                                }
                                val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                                encoder.releaseOutputBuffer(encOutIdx, false)
                                if (isEos) {
                                    encoderDone = true
                                    break@drainLoop
                                }
                            }
                        }
                    }
                }

                val computedMs = (totalPcmSamplesPerChannel * 1000L) / sampleRate
                return max(durationUs / 1000L, max(computedMs, lastMuxPtsUs / 1000L))
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        } catch (e: InterruptedIOException) {
            throw e
        } catch (_: Exception) {
            // 音频若损坏或无法解码，降级为无声视频而非整体失败
            runCatching { outputM4a.delete() }
            return 0L
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun encodeWhiteboardAndMux(
        doc: UpimeTimeline.UpimeDocument,
        images: Map<String, Bitmap>,
        audioM4aFile: File?,
        totalDurationMs: Long,
        outWidth: Int,
        outHeight: Int,
        outputMp4: File,
        onProgress: (ratio: Float, currentMs: Long) -> Unit
    ) {
        val state = UpimeTimeline.PlaybackState(doc)
        val renderer = UpimeCanvasRenderer(outWidth, outHeight, images)
        val frameBitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)

        val argbPixels = IntArray(outWidth * outHeight)
        val ySize = outWidth * outHeight
        val uvSize = (outWidth / 2) * (outHeight / 2)
        val yPlane = ByteArray(ySize)
        val uPlane = ByteArray(uvSize)
        val vPlane = ByteArray(uvSize)

        // 若有 AAC 音频，先打开提取器读取音轨 MediaFormat
        var audioExtractor: MediaExtractor? = null
        var audioFormat: MediaFormat? = null
        if (audioM4aFile != null && audioM4aFile.exists() && audioM4aFile.length() > 0L) {
            val ex = MediaExtractor()
            ex.setDataSource(audioM4aFile.absolutePath)
            for (i in 0 until ex.trackCount) {
                val fmt = ex.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    ex.selectTrack(i)
                    audioExtractor = ex
                    audioFormat = fmt
                    break
                }
            }
            if (audioFormat == null) {
                ex.release()
            }
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var videoTrackIdx = -1
        var audioTrackIdx = -1

        try {
            val videoFormat = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC,
                outWidth,
                outHeight
            ).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
                setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VIDEO_IFRAME_INTERVAL_SEC)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
            }
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val totalFrames = max(1, ((totalDurationMs * VIDEO_FPS) / 1000L).toInt() + 1)
            val outInfo = MediaCodec.BufferInfo()
            var frameIndex = 0
            var inputDone = false
            var outputDone = false
            var hasCachedYuv = false
            var lastVideoPtsUs = -1L

            while (!outputDone) {
                checkNotCancelled()

                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        if (frameIndex >= totalFrames) {
                            val eosPts = (frameIndex.toLong() * 1_000_000L) / VIDEO_FPS
                            encoder.queueInputBuffer(
                                inIdx, 0, 0, eosPts,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val currentMs = min(totalDurationMs, (frameIndex.toLong() * 1000L) / VIDEO_FPS)
                            val dirty = state.advanceTo(currentMs)
                            if (dirty || !hasCachedYuv) {
                                renderer.render(state, frameBitmap)
                                frameBitmap.getPixels(argbPixels, 0, outWidth, 0, 0, outWidth, outHeight)
                                convertArgbToYuv420(argbPixels, outWidth, outHeight, yPlane, uPlane, vPlane)
                                hasCachedYuv = true
                            }

                            val ptsUs = (frameIndex.toLong() * 1_000_000L) / VIDEO_FPS
                            val cap = encoder.getInputBuffer(inIdx)?.capacity() ?: (ySize + uvSize * 2)
                            val inputImage = runCatching { encoder.getInputImage(inIdx) }.getOrNull()
                            val queuedSize: Int
                            if (inputImage != null) {
                                queuedSize = writeYuvToImage(
                                    image = inputImage,
                                    width = outWidth,
                                    height = outHeight,
                                    yPlane = yPlane,
                                    uPlane = uPlane,
                                    vPlane = vPlane,
                                    bufferCapacity = cap
                                )
                                inputImage.close()
                            } else {
                                val inBuf = encoder.getInputBuffer(inIdx)!!
                                inBuf.clear()
                                writeNv12ToBuffer(inBuf, yPlane, uPlane, vPlane)
                                queuedSize = ySize + uvSize * 2
                            }

                            encoder.queueInputBuffer(inIdx, 0, queuedSize, ptsUs, 0)
                            frameIndex++
                            if (frameIndex == 1 || frameIndex % 5 == 0 || frameIndex >= totalFrames) {
                                onProgress(frameIndex.toFloat() / totalFrames.toFloat(), currentMs)
                            }
                        }
                    }
                }

                // 排空视频编码输出
                drainVideo@ while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(outInfo, CODEC_TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break@drainVideo
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                videoTrackIdx = muxer.addTrack(encoder.outputFormat)
                                if (audioFormat != null) {
                                    audioTrackIdx = muxer.addTrack(audioFormat)
                                }
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            val isConfig = (outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (!isConfig && outInfo.size > 0 && outBuf != null && muxerStarted) {
                                outBuf.position(outInfo.offset)
                                outBuf.limit(outInfo.offset + outInfo.size)
                                val safePts = if (outInfo.presentationTimeUs <= lastVideoPtsUs) {
                                    lastVideoPtsUs + 1L
                                } else {
                                    outInfo.presentationTimeUs
                                }
                                outInfo.presentationTimeUs = safePts
                                muxer.writeSampleData(videoTrackIdx, outBuf, outInfo)
                                lastVideoPtsUs = safePts
                            }
                            val isEos = (outInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            encoder.releaseOutputBuffer(outIdx, false)
                            if (isEos) {
                                outputDone = true
                                break@drainVideo
                            }
                        }
                    }
                }
            }

            // 将准备好的 AAC 音轨样本写入最终 MP4
            if (muxerStarted && audioTrackIdx >= 0 && audioExtractor != null) {
                val buf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                var lastAudioPtsUs = -1L
                while (true) {
                    checkNotCancelled()
                    val sampleSize = audioExtractor.readSampleData(buf, 0)
                    if (sampleSize < 0) break
                    val rawPts = audioExtractor.sampleTime.coerceAtLeast(0L)
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = if (rawPts <= lastAudioPtsUs) lastAudioPtsUs + 1L else rawPts
                    audioInfo.flags = if ((audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(audioTrackIdx, buf, audioInfo)
                    lastAudioPtsUs = audioInfo.presentationTimeUs
                    audioExtractor.advance()
                }
            }
        } finally {
            runCatching { frameBitmap.recycle() }
            runCatching { audioExtractor?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun convertArgbToYuv420(
        argb: IntArray,
        width: Int,
        height: Int,
        yOut: ByteArray,
        uOut: ByteArray,
        vOut: ByteArray
    ) {
        var yIdx = 0
        var uvIdx = 0
        for (j in 0 until height) {
            val rowOffset = j * width
            val sampleUvRow = (j and 1) == 0
            for (i in 0 until width) {
                val pixel = argb[rowOffset + i]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yOut[yIdx++] = y.coerceIn(0, 255).toByte()

                if (sampleUvRow && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    uOut[uvIdx] = u.coerceIn(0, 255).toByte()
                    vOut[uvIdx] = v.coerceIn(0, 255).toByte()
                    uvIdx++
                }
            }
        }
    }

    private fun writeYuvToImage(
        image: Image,
        width: Int,
        height: Int,
        yPlane: ByteArray,
        uPlane: ByteArray,
        vPlane: ByteArray,
        bufferCapacity: Int
    ): Int {
        val planes = image.planes
        // Y 平面
        val yBuf = planes[0].buffer
        val yRowStride = planes[0].rowStride
        val yPixelStride = planes[0].pixelStride
        if (yPixelStride == 1 && yRowStride == width) {
            yBuf.position(0)
            yBuf.put(yPlane, 0, width * height)
        } else {
            for (row in 0 until height) {
                val dstRow = row * yRowStride
                val srcRow = row * width
                if (yPixelStride == 1) {
                    yBuf.position(dstRow)
                    yBuf.put(yPlane, srcRow, width)
                } else {
                    for (col in 0 until width) {
                        yBuf.put(dstRow + col * yPixelStride, yPlane[srcRow + col])
                    }
                }
            }
        }

        // U / V 平面（兼容 I420 planar 与 NV12/NV21 semi-planar）
        val chromaW = width / 2
        val chromaH = height / 2
        writeChromaPlane(planes[1], uPlane, chromaW, chromaH)
        writeChromaPlane(planes[2], vPlane, chromaW, chromaH)

        val estimated = max(
            width * height * 3 / 2,
            yRowStride * height + planes[1].rowStride * chromaH * max(1, planes[1].pixelStride)
        )
        return min(bufferCapacity, estimated)
    }

    private fun writeChromaPlane(
        plane: Image.Plane,
        src: ByteArray,
        chromaW: Int,
        chromaH: Int
    ) {
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride == 1 && rowStride == chromaW) {
            buf.position(0)
            buf.put(src, 0, chromaW * chromaH)
        } else {
            for (row in 0 until chromaH) {
                val dstRow = row * rowStride
                val srcRow = row * chromaW
                if (pixelStride == 1) {
                    buf.position(dstRow)
                    buf.put(src, srcRow, chromaW)
                } else {
                    for (col in 0 until chromaW) {
                        buf.put(dstRow + col * pixelStride, src[srcRow + col])
                    }
                }
            }
        }
    }

    private fun writeNv12ToBuffer(
        dst: ByteBuffer,
        yPlane: ByteArray,
        uPlane: ByteArray,
        vPlane: ByteArray
    ) {
        dst.put(yPlane)
        for (i in uPlane.indices) {
            dst.put(uPlane[i])
            dst.put(vPlane[i])
        }
    }

    private fun formatClock(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
    }

    private fun checkNotCancelled() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedIOException("已取消导出")
        }
    }
}
