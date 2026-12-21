package com.indidevs.virtumic.core.internal.platform.policy

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.audiopolicy.AudioPolicy
import android.util.Log

/**
 * Bridges the @SystemApi / hidden audio-policy entry points that are not present in the
 * public SDK stubs used for compilation. The calls are identical to the direct bytecode
 * calls; they only go through reflection so the module compiles against a stripped SDK.
 */
internal object HiddenAudioApi {
    private const val TAG = "HiddenAudioApi"

    fun setCapturePreset(builder: AudioAttributes.Builder, preset: Int): AudioAttributes.Builder {
        runCatching {
            AudioAttributes.Builder::class.java
                .getMethod("setCapturePreset", Int::class.javaPrimitiveType)
                .invoke(builder, preset)
        }.onFailure { Log.w(TAG, "setCapturePreset($preset) unavailable", it) }
        return builder
    }

    fun registerAudioPolicy(manager: AudioManager, policy: AudioPolicy): Int = runCatching {
        AudioManager::class.java
            .getMethod("registerAudioPolicy", AudioPolicy::class.java)
            .invoke(manager, policy) as Int
    }.getOrElse {
        Log.e(TAG, "registerAudioPolicy unavailable", it)
        -1
    }

    fun unregisterAudioPolicy(manager: AudioManager, policy: AudioPolicy) {
        runCatching {
            AudioManager::class.java
                .getMethod("unregisterAudioPolicy", AudioPolicy::class.java)
                .invoke(manager, policy)
        }.onFailure { Log.w(TAG, "unregisterAudioPolicy unavailable", it) }
    }
}
