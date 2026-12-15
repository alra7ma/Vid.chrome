package com.example.core.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager

object PlayerWindowHelper {

    fun applyPreferredOrientation(activity: Activity?, landscapePreferred: Boolean) {
        if (activity == null) return
        activity.requestedOrientation = if (landscapePreferred) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun resetOrientation(activity: Activity?) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun adjustWindowBrightness(activity: Activity?, deltaFraction: Float): Int {
        val window = activity?.window ?: return 50
        val params = window.attributes
        val current = if (params.screenBrightness < 0f) 0.5f else params.screenBrightness
        val next = (current + deltaFraction).coerceIn(0.05f, 1.0f)
        params.screenBrightness = next
        window.attributes = params
        return (next * 100f).toInt()
    }

    fun keepScreenOn(activity: Activity?, keepOn: Boolean) {
        val window = activity?.window ?: return
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun adjustMediaVolume(context: Context, deltaFraction: Float): Int {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val step = (deltaFraction * maxVol).toInt().let {
            if (it == 0 && kotlin.math.abs(deltaFraction) > 0.03f) {
                if (deltaFraction > 0) 1 else -1
            } else {
                it
            }
        }
        val next = (curVol + step).coerceIn(0, maxVol)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
        return (next * 100f / maxVol).toInt()
    }
}
