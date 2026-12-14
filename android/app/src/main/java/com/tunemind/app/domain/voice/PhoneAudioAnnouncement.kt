package com.tunemind.app.domain.voice

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal suspend fun speakPhoneAudioAnnouncement(context: Context, text: String): Boolean =
    withContext(Dispatchers.Main.immediate) {
        val initialized = CompletableDeferred<Int>()
        val speaker = TextToSpeech(context.applicationContext) { initialized.complete(it) }
        try {
            if (withTimeoutOrNull(3500) { initialized.await() } != TextToSpeech.SUCCESS) return@withContext false
            val defaultLocale = Locale.getDefault()
            val voices = speaker.voices.orEmpty().filter {
                !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            val voice = speaker.defaultVoice?.takeIf { it in voices && it.locale.language == defaultLocale.language }
                ?: voices.firstOrNull { it.locale == defaultLocale }
                ?: voices.firstOrNull { it.locale.language == defaultLocale.language }
                ?: voices.firstOrNull { it.locale.language == Locale.ENGLISH.language }
                ?: return@withContext false
            if (speaker.setVoice(voice) != TextToSpeech.SUCCESS) return@withContext false
            speaker.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            val done = CompletableDeferred<Boolean>()
            speaker.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) { done.complete(true) }
                @Deprecated("Called on some installed speech engines")
                override fun onError(utteranceId: String?) { done.complete(false) }
                override fun onError(utteranceId: String?, errorCode: Int) { done.complete(false) }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { done.complete(false) }
            })
            if (speaker.speak(text, TextToSpeech.QUEUE_FLUSH, null, "phone_audio_started") != TextToSpeech.SUCCESS) {
                return@withContext false
            }
            withTimeoutOrNull(10_000) { done.await() } == true
        } finally {
            speaker.stop()
            speaker.shutdown()
        }
    }
