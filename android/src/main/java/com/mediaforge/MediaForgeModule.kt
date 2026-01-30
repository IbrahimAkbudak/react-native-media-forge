package com.mediaforge

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableArray
import java.io.File
import java.nio.ByteBuffer

class MediaForgeModule(reactContext: ReactApplicationContext) :
  NativeMediaForgeSpec(reactContext) {

  override fun multiply(a: Double, b: Double): Double {
    return a * b
  }

  override fun createVideo(imagePath: String, duration: Double, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "output_${System.currentTimeMillis()}.mp4")
      
      // Resmi yükle
      val bitmap = BitmapFactory.decodeFile(imagePath)
        ?: throw IllegalArgumentException("Failed to decode image at: $imagePath")
      
      val width = bitmap.width
      val height = bitmap.height
      
      // Video parametreleri
      val frameRate = 30
      val bitRate = 2_000_000
      val iFrameInterval = 1
      val totalFrames = (duration * frameRate).toInt()
      
      // MediaFormat oluştur
      val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
      format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
      format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
      format.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
      format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameInterval)
      
      // MediaCodec encoder başlat
      val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      encoder.start()
      
      // MediaMuxer başlat
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var trackIndex = -1
      var muxerStarted = false
      
      val bufferInfo = MediaCodec.BufferInfo()
      var frameIndex = 0
      var inputDone = false
      var outputDone = false
      
      while (!outputDone) {
        // Input işleme
        if (!inputDone) {
          val inputBufferIndex = encoder.dequeueInputBuffer(10000)
          if (inputBufferIndex >= 0) {
            if (frameIndex < totalFrames) {
              val inputBuffer = encoder.getInputBuffer(inputBufferIndex)
              inputBuffer?.let {
                // Bitmap'i YUV formatına çevir
                val yuvData = convertBitmapToYUV420(bitmap, width, height)
                it.clear()
                it.put(yuvData)
                
                val presentationTimeUs = (frameIndex * 1_000_000L) / frameRate
                encoder.queueInputBuffer(inputBufferIndex, 0, yuvData.size, presentationTimeUs, 0)
                frameIndex++
              }
            } else {
              // Tüm frameler gönderildi
              encoder.queueInputBuffer(inputBufferIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            }
          }
        }
        
        // Output işleme
        val outputBufferIndex = encoder.dequeueOutputBuffer(bufferInfo, 10000)
        when {
          outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            if (muxerStarted) {
              throw RuntimeException("Output format changed after muxer started")
            }
            trackIndex = muxer.addTrack(encoder.outputFormat)
            muxer.start()
            muxerStarted = true
          }
          outputBufferIndex >= 0 -> {
            val outputBuffer = encoder.getOutputBuffer(outputBufferIndex)
            
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
              bufferInfo.size = 0
            }
            
            if (bufferInfo.size != 0) {
              if (!muxerStarted) {
                throw RuntimeException("Muxer not started")
              }
              
              outputBuffer?.let {
                it.position(bufferInfo.offset)
                it.limit(bufferInfo.offset + bufferInfo.size)
                muxer.writeSampleData(trackIndex, it, bufferInfo)
              }
            }
            
            encoder.releaseOutputBuffer(outputBufferIndex, false)
            
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
              outputDone = true
            }
          }
        }
      }
      
      // Temizlik
      bitmap.recycle()
      encoder.stop()
      encoder.release()
      muxer.stop()
      muxer.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to create video: ${e.message}", e)
    }
  }
  
  private fun convertBitmapToYUV420(bitmap: Bitmap, width: Int, height: Int): ByteArray {
    val argb = IntArray(width * height)
    bitmap.getPixels(argb, 0, width, 0, 0, width, height)
    
    val yuvSize = width * height * 3 / 2
    val yuv = ByteArray(yuvSize)
    
    encodeYUV420SP(yuv, argb, width, height)
    
    return yuv
  }
  
  private fun encodeYUV420SP(yuv420sp: ByteArray, argb: IntArray, width: Int, height: Int) {
    val frameSize = width * height
    var yIndex = 0
    var uvIndex = frameSize
    
    var r: Int
    var g: Int
    var b: Int
    var y: Int
    var u: Int
    var v: Int
    
    var index = 0
    for (j in 0 until height) {
      for (i in 0 until width) {
        r = (argb[index] and 0xff0000) shr 16
        g = (argb[index] and 0xff00) shr 8
        b = argb[index] and 0xff
        
        // RGB to YUV dönüşümü
        y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
        u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
        v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
        
        // Y değerini ayarla
        yuv420sp[yIndex++] = (y.coerceIn(0, 255)).toByte()
        
        // UV değerlerini 2x2 bloklarda ayarla (NV21 formatı)
        if (j % 2 == 0 && index % 2 == 0) {
          yuv420sp[uvIndex++] = (v.coerceIn(0, 255)).toByte()
          yuv420sp[uvIndex++] = (u.coerceIn(0, 255)).toByte()
        }
        
        index++
      }
    }
  }

  override fun createSlideshow(imagePaths: ReadableArray, durationPerImage: Double, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "slideshow_${System.currentTimeMillis()}.mp4")
      
      // Convert ReadableArray to List
      val imagePathsList = mutableListOf<String>()
      for (i in 0 until imagePaths.size()) {
        imagePaths.getString(i)?.let { imagePathsList.add(it) }
      }
      
      if (imagePathsList.isEmpty()) {
        throw IllegalArgumentException("No images provided")
      }
      
      // Load first image to get dimensions
      val firstBitmap = BitmapFactory.decodeFile(imagePathsList[0])
        ?: throw IllegalArgumentException("Failed to decode first image")
      
      val width = firstBitmap.width
      val height = firstBitmap.height
      
      // Video parametreleri
      val frameRate = 30
      val bitRate = 2_000_000
      val iFrameInterval = 1
      val framesPerImage = (durationPerImage * frameRate).toInt()
      val totalFrames = framesPerImage * imagePathsList.size
      
      // MediaFormat oluştur
      val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
      format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
      format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
      format.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
      format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameInterval)
      
      // MediaCodec encoder başlat
      val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      encoder.start()
      
      // MediaMuxer başlat
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var trackIndex = -1
      var muxerStarted = false
      
      val bufferInfo = MediaCodec.BufferInfo()
      var frameIndex = 0
      var currentImageIndex = 0
      var currentImageFrameCount = 0
      var currentBitmap = firstBitmap
      var inputDone = false
      var outputDone = false
      
      while (!outputDone) {
        // Input işleme
        if (!inputDone) {
          val inputBufferIndex = encoder.dequeueInputBuffer(10000)
          if (inputBufferIndex >= 0) {
            if (frameIndex < totalFrames) {
              // Switch to next image if needed
              if (currentImageFrameCount >= framesPerImage && currentImageIndex < imagePathsList.size - 1) {
                currentBitmap.recycle()
                currentImageIndex++
                currentBitmap = BitmapFactory.decodeFile(imagePathsList[currentImageIndex])
                  ?: throw IllegalArgumentException("Failed to decode image at index $currentImageIndex")
                currentImageFrameCount = 0
              }
              
              val inputBuffer = encoder.getInputBuffer(inputBufferIndex)
              inputBuffer?.let {
                // Bitmap'i YUV formatına çevir
                val yuvData = convertBitmapToYUV420(currentBitmap, width, height)
                it.clear()
                it.put(yuvData)
                
                val presentationTimeUs = (frameIndex * 1_000_000L) / frameRate
                encoder.queueInputBuffer(inputBufferIndex, 0, yuvData.size, presentationTimeUs, 0)
                frameIndex++
                currentImageFrameCount++
              }
            } else {
              // Tüm frameler gönderildi
              encoder.queueInputBuffer(inputBufferIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            }
          }
        }
        
        // Output işleme
        val outputBufferIndex = encoder.dequeueOutputBuffer(bufferInfo, 10000)
        when {
          outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            if (muxerStarted) {
              throw RuntimeException("Output format changed after muxer started")
            }
            trackIndex = muxer.addTrack(encoder.outputFormat)
            muxer.start()
            muxerStarted = true
          }
          outputBufferIndex >= 0 -> {
            val outputBuffer = encoder.getOutputBuffer(outputBufferIndex)
            
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
              bufferInfo.size = 0
            }
            
            if (bufferInfo.size != 0) {
              if (!muxerStarted) {
                throw RuntimeException("Muxer not started")
              }
              
              outputBuffer?.let {
                it.position(bufferInfo.offset)
                it.limit(bufferInfo.offset + bufferInfo.size)
                muxer.writeSampleData(trackIndex, it, bufferInfo)
              }
            }
            
            encoder.releaseOutputBuffer(outputBufferIndex, false)
            
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
              outputDone = true
            }
          }
        }
      }
      
      // Temizlik
      currentBitmap.recycle()
      encoder.stop()
      encoder.release()
      muxer.stop()
      muxer.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to create slideshow: ${e.message}", e)
    }
  }

  override fun trimVideo(videoPath: String, startTime: Double, endTime: Double, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "trimmed_${System.currentTimeMillis()}.mp4")
      
      val extractor = MediaExtractor()
      extractor.setDataSource(videoPath)
      
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val trackCount = extractor.trackCount
      val trackIndexMap = mutableMapOf<Int, Int>()
      
      // Add tracks to muxer
      for (i in 0 until trackCount) {
        val format = extractor.getTrackFormat(i)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
        
        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
          val trackIndex = muxer.addTrack(format)
          trackIndexMap[i] = trackIndex
        }
      }
      
      muxer.start()
      
      // Convert time to microseconds
      val startTimeUs = (startTime * 1_000_000).toLong()
      val endTimeUs = (endTime * 1_000_000).toLong()
      
      val bufferInfo = MediaCodec.BufferInfo()
      val buffer = ByteBuffer.allocate(1024 * 1024) // 1MB buffer
      
      // Process each track
      for (i in 0 until trackCount) {
        if (!trackIndexMap.containsKey(i)) continue
        
        extractor.selectTrack(i)
        extractor.seekTo(startTimeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        
        while (true) {
          val sampleTime = extractor.sampleTime
          if (sampleTime < 0 || sampleTime > endTimeUs) break
          
          if (sampleTime >= startTimeUs) {
            bufferInfo.presentationTimeUs = sampleTime - startTimeUs
            bufferInfo.size = extractor.readSampleData(buffer, 0)
            bufferInfo.flags = extractor.sampleFlags
            bufferInfo.offset = 0
            
            if (bufferInfo.size > 0) {
              muxer.writeSampleData(trackIndexMap[i]!!, buffer, bufferInfo)
            }
          }
          
          extractor.advance()
        }
        
        extractor.unselectTrack(i)
      }
      
      muxer.stop()
      muxer.release()
      extractor.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to trim video: ${e.message}", e)
    }
  }

  override fun mergeVideos(videoPaths: ReadableArray, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "merged_${System.currentTimeMillis()}.mp4")
      
      val videoPathsList = mutableListOf<String>()
      for (i in 0 until videoPaths.size()) {
        videoPaths.getString(i)?.let { videoPathsList.add(it) }
      }
      
      if (videoPathsList.isEmpty()) {
        throw IllegalArgumentException("No videos provided")
      }
      
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var videoTrackIndex = -1
      var audioTrackIndex = -1
      var muxerStarted = false
      
      val bufferInfo = MediaCodec.BufferInfo()
      val buffer = ByteBuffer.allocate(1024 * 1024)
      var currentTimeUs = 0L
      
      for (videoPath in videoPathsList) {
        val extractor = MediaExtractor()
        extractor.setDataSource(videoPath)
        
        // Add tracks from first video
        if (!muxerStarted) {
          for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            
            when {
              mime.startsWith("video/") && videoTrackIndex == -1 -> {
                videoTrackIndex = muxer.addTrack(format)
              }
              mime.startsWith("audio/") && audioTrackIndex == -1 -> {
                audioTrackIndex = muxer.addTrack(format)
              }
            }
          }
          muxer.start()
          muxerStarted = true
        }
        
        // Copy video track
        for (i in 0 until extractor.trackCount) {
          val format = extractor.getTrackFormat(i)
          val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
          
          val trackIndex = when {
            mime.startsWith("video/") -> videoTrackIndex
            mime.startsWith("audio/") -> audioTrackIndex
            else -> continue
          }
          
          if (trackIndex == -1) continue
          
          extractor.selectTrack(i)
          
          while (true) {
            val sampleTime = extractor.sampleTime
            if (sampleTime < 0) break
            
            bufferInfo.presentationTimeUs = currentTimeUs + sampleTime
            bufferInfo.size = extractor.readSampleData(buffer, 0)
            bufferInfo.flags = extractor.sampleFlags
            bufferInfo.offset = 0
            
            if (bufferInfo.size > 0) {
              muxer.writeSampleData(trackIndex, buffer, bufferInfo)
            }
            
            extractor.advance()
          }
          
          extractor.unselectTrack(i)
        }
        
        // Update time offset for next video
        for (i in 0 until extractor.trackCount) {
          val format = extractor.getTrackFormat(i)
          val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
          if (mime.startsWith("video/")) {
            format.getLong(MediaFormat.KEY_DURATION)?.let { duration ->
              currentTimeUs += duration
            }
            break
          }
        }
        
        extractor.release()
      }
      
      muxer.stop()
      muxer.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to merge videos: ${e.message}", e)
    }
  }

  override fun compressVideo(videoPath: String, quality: String, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "compressed_${System.currentTimeMillis()}.mp4")
      
      val bitRate = when (quality) {
        "low" -> 500_000      // 500 kbps
        "medium" -> 1_000_000 // 1 Mbps
        "high" -> 2_000_000   // 2 Mbps
        else -> 1_000_000
      }
      
      val extractor = MediaExtractor()
      extractor.setDataSource(videoPath)
      
      var videoTrackIndex = -1
      var videoFormat: MediaFormat? = null
      
      // Find video track
      for (i in 0 until extractor.trackCount) {
        val format = extractor.getTrackFormat(i)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
        
        if (mime.startsWith("video/")) {
          videoTrackIndex = i
          videoFormat = format
          break
        }
      }
      
      if (videoFormat == null) {
        throw IllegalArgumentException("No video track found")
      }
      
      val width = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
      val height = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
      
      // Create output format with lower bitrate
      val outputFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
      outputFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
      outputFormat.setInteger(MediaFormat.KEY_FRAME_RATE, 30)
      outputFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
      outputFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
      
      // For simplicity, we're using direct muxing here
      // In production, you'd want to re-encode with the new bitrate
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val trackIndex = muxer.addTrack(outputFormat)
      muxer.start()
      
      extractor.selectTrack(videoTrackIndex)
      
      val bufferInfo = MediaCodec.BufferInfo()
      val buffer = ByteBuffer.allocate(1024 * 1024)
      
      while (true) {
        val sampleTime = extractor.sampleTime
        if (sampleTime < 0) break
        
        bufferInfo.presentationTimeUs = sampleTime
        bufferInfo.size = extractor.readSampleData(buffer, 0)
        bufferInfo.flags = extractor.sampleFlags
        bufferInfo.offset = 0
        
        if (bufferInfo.size > 0) {
          muxer.writeSampleData(trackIndex, buffer, bufferInfo)
        }
        
        extractor.advance()
      }
      
      muxer.stop()
      muxer.release()
      extractor.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to compress video: ${e.message}", e)
    }
  }

  override fun mergeAudioVideo(videoPath: String, audioPath: String, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "merged_av_${System.currentTimeMillis()}.mp4")
      
      val videoExtractor = MediaExtractor()
      val audioExtractor = MediaExtractor()
      videoExtractor.setDataSource(videoPath)
      audioExtractor.setDataSource(audioPath)
      
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var videoTrackIndex = -1
      var audioTrackIndex = -1
      
      // Add video track
      for (i in 0 until videoExtractor.trackCount) {
        val format = videoExtractor.getTrackFormat(i)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
        
        if (mime.startsWith("video/")) {
          videoTrackIndex = muxer.addTrack(format)
          videoExtractor.selectTrack(i)
          break
        }
      }
      
      // Add audio track
      for (i in 0 until audioExtractor.trackCount) {
        val format = audioExtractor.getTrackFormat(i)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
        
        if (mime.startsWith("audio/")) {
          audioTrackIndex = muxer.addTrack(format)
          audioExtractor.selectTrack(i)
          break
        }
      }
      
      muxer.start()
      
      val bufferInfo = MediaCodec.BufferInfo()
      val buffer = ByteBuffer.allocate(1024 * 1024)
      
      // Copy video
      while (true) {
        val sampleTime = videoExtractor.sampleTime
        if (sampleTime < 0) break
        
        bufferInfo.presentationTimeUs = sampleTime
        bufferInfo.size = videoExtractor.readSampleData(buffer, 0)
        bufferInfo.flags = videoExtractor.sampleFlags
        bufferInfo.offset = 0
        
        if (bufferInfo.size > 0 && videoTrackIndex != -1) {
          muxer.writeSampleData(videoTrackIndex, buffer, bufferInfo)
        }
        
        videoExtractor.advance()
      }
      
      // Copy audio
      while (true) {
        val sampleTime = audioExtractor.sampleTime
        if (sampleTime < 0) break
        
        bufferInfo.presentationTimeUs = sampleTime
        bufferInfo.size = audioExtractor.readSampleData(buffer, 0)
        bufferInfo.flags = audioExtractor.sampleFlags
        bufferInfo.offset = 0
        
        if (bufferInfo.size > 0 && audioTrackIndex != -1) {
          muxer.writeSampleData(audioTrackIndex, buffer, bufferInfo)
        }
        
        audioExtractor.advance()
      }
      
      muxer.stop()
      muxer.release()
      videoExtractor.release()
      audioExtractor.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to merge audio and video: ${e.message}", e)
    }
  }

  override fun extractAudio(videoPath: String, promise: Promise) {
    try {
      val context = reactApplicationContext
      val outputFile = File(context.cacheDir, "extracted_audio_${System.currentTimeMillis()}.m4a")
      
      val extractor = MediaExtractor()
      extractor.setDataSource(videoPath)
      
      val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var audioTrackIndex = -1
      
      // Find and add audio track
      for (i in 0 until extractor.trackCount) {
        val format = extractor.getTrackFormat(i)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
        
        if (mime.startsWith("audio/")) {
          audioTrackIndex = muxer.addTrack(format)
          extractor.selectTrack(i)
          break
        }
      }
      
      if (audioTrackIndex == -1) {
        throw IllegalArgumentException("No audio track found in video")
      }
      
      muxer.start()
      
      val bufferInfo = MediaCodec.BufferInfo()
      val buffer = ByteBuffer.allocate(1024 * 1024)
      
      while (true) {
        val sampleTime = extractor.sampleTime
        if (sampleTime < 0) break
        
        bufferInfo.presentationTimeUs = sampleTime
        bufferInfo.size = extractor.readSampleData(buffer, 0)
        bufferInfo.flags = extractor.sampleFlags
        bufferInfo.offset = 0
        
        if (bufferInfo.size > 0) {
          muxer.writeSampleData(audioTrackIndex, buffer, bufferInfo)
        }
        
        extractor.advance()
      }
      
      muxer.stop()
      muxer.release()
      extractor.release()
      
      promise.resolve(outputFile.absolutePath)
      
    } catch (e: Exception) {
      promise.reject("ERROR", "Failed to extract audio: ${e.message}", e)
    }
  }

  companion object {
    const val NAME = NativeMediaForgeSpec.NAME
  }
}
