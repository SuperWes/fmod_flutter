package com.midnightlaunchgames.fmod_flutter

import android.content.Context
import android.util.Log
import androidx.annotation.NonNull
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** FmodFlutterPlugin */
class FmodFlutterPlugin: FlutterPlugin, MethodCallHandler {
  private lateinit var channel: MethodChannel
  private lateinit var context: Context
  // The JNI library owns one process-wide system and event map. Serialize the
  // entire lifecycle, including updates and teardown, even across engine restarts.
  private companion object {
    val audio = ScheduledThreadPoolExecutor(1) { task ->
      Thread(task, "FMOD Flutter")
    }.apply {
      removeOnCancelPolicy = true
      setKeepAliveTime(30, TimeUnit.SECONDS)
      allowCoreThreadTimeOut(true)
    }
    var system: FmodManager? = null
    var clients = 0
  }

  // Accessed only by the audio worker.
  private var initialized = false

  override fun onAttachedToEngine(@NonNull flutterPluginBinding: FlutterPlugin.FlutterPluginBinding) {
    context = flutterPluginBinding.applicationContext
    channel = MethodChannel(flutterPluginBinding.binaryMessenger, "fmod_flutter")
    channel.setMethodCallHandler(this)
  }

  override fun onMethodCall(@NonNull call: MethodCall, @NonNull result: Result) {
    // Opening an Android audio stream may block on a system service. Flutter
    // allows a MethodChannel.Result to be completed on the worker thread.
    audio.execute {
      try {
        handleCall(call, result)
      } catch (e: LinkageError) {
        Log.e("FmodFlutterPlugin", "Unable to load FMOD", e)
        result.error("FMOD_UNAVAILABLE", e.message, null)
      } catch (e: Exception) {
        Log.e("FmodFlutterPlugin", "FMOD call failed: ${call.method}", e)
        result.error("FMOD_ERROR", e.message, null)
      }
    }
  }

  private fun initialize(): Boolean {
    if (initialized) return true
    if (system == null) {
      val manager = FmodManager(context, audio)
      if (!manager.initialize()) {
        manager.release()
        return false
      }
      system = manager
    }
    clients++
    initialized = true
    return true
  }

  private fun release() {
    if (!initialized) return
    initialized = false
    if (--clients == 0) {
      system?.release()
      system = null
    }
  }

  private fun handleCall(call: MethodCall, result: Result) {
    when (call.method) {
      "initialize" -> return result.success(initialize())
      "release" -> {
        release()
        return result.success(null)
      }
    }
    val fmodManager = system
    if (!initialized || fmodManager == null) {
      return result.error("FMOD_NOT_INITIALIZED", "Call initialize first", null)
    }
    when (call.method) {
      "loadBanks" -> {
        val banks = call.argument<List<String>>("banks")
        if (banks != null) {
          result.success(fmodManager.loadBanks(banks))
        } else {
          result.error("INVALID_ARGS", "Banks list required", null)
        }
      }
      "playEvent" -> {
        val path = call.argument<String>("path")
        if (path != null) {
          fmodManager.playEvent(path)
          result.success(null)
        } else {
          result.error("INVALID_ARGS", "Event path required", null)
        }
      }
      "stopEvent" -> {
        val path = call.argument<String>("path")
        if (path != null) {
          fmodManager.stopEvent(path)
          result.success(null)
        } else {
          result.error("INVALID_ARGS", "Event path required", null)
        }
      }
      "setParameter" -> {
        val path = call.argument<String>("path")
        val param = call.argument<String>("parameter")
        val value = call.argument<Double>("value")
        if (path != null && param != null && value != null) {
          fmodManager.setParameter(path, param, value.toFloat())
          result.success(null)
        } else {
          result.error("INVALID_ARGS", "Path, parameter, and value required", null)
        }
      }
      "setPaused" -> {
        val path = call.argument<String>("path")
        val paused = call.argument<Boolean>("paused")
        if (path != null && paused != null) {
          fmodManager.setPaused(path, paused)
          result.success(null)
        } else {
          result.error("INVALID_ARGS", "Path and paused state required", null)
        }
      }
      "setMasterPaused" -> {
        val paused = call.argument<Boolean>("paused")
        if (paused != null) {
          result.success(fmodManager.setMasterPaused(paused))
        } else {
          result.error("INVALID_ARGS", "Paused state required", null)
        }
      }
      "setVolume" -> {
        val path = call.argument<String>("path")
        val volume = call.argument<Double>("volume")
        if (path != null && volume != null) {
          fmodManager.setVolume(path, volume.toFloat())
          result.success(null)
        } else {
          result.error("INVALID_ARGS", "Path and volume required", null)
        }
      }
      "update" -> {
        fmodManager.update()
        result.success(null)
      }
      else -> result.notImplemented()
    }
  }

  override fun onDetachedFromEngine(@NonNull binding: FlutterPlugin.FlutterPluginBinding) {
    channel.setMethodCallHandler(null)
    audio.execute { release() }
  }
}

