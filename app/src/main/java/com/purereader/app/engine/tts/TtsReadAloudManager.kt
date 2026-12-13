package com.purereader.app.engine.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class TtsState(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val currentChapterIndex: Int = -1,
    val highlightStartChar: Int = -1,
    val highlightEndChar: Int = -1,
    val sleepRemainingMinutes: Int = 0,
    val stopAfterCurrentChapter: Boolean = false,
    val errorMsg: String? = null
)

class TtsReadAloudManager(context: Context) {

    data class SentenceSlice(
        val text: String,
        val startChar: Int,
        val endChar: Int
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var sentences: List<SentenceSlice> = emptyList()
    private var currentSentenceIdx: Int = 0
    private var speechRate: Float = 1.0f
    private var pitch: Float = 1.0f

    private var onChapterCompleted: (() -> Unit)? = null
    private var onSentenceStart: ((startChar: Int, endChar: Int) -> Unit)? = null

    private var sleepRunnable: Runnable? = null

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    fun initIfNeeded(onReady: (() -> Unit)? = null) {
        if (tts != null && _state.value.isReady) {
            onReady?.invoke()
            return
        }
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                val langRes = engine?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine?.setLanguage(Locale.getDefault())
                }
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val idx = utteranceId?.removePrefix("utt_")?.toIntOrNull() ?: return
                        val slice = sentences.getOrNull(idx) ?: return
                        mainHandler.post {
                            _state.value = _state.value.copy(
                                highlightStartChar = slice.startChar,
                                highlightEndChar = slice.endChar
                            )
                            onSentenceStart?.invoke(slice.startChar, slice.endChar)
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            if (!_state.value.isPlaying) return@post
                            val nextIdx = currentSentenceIdx + 1
                            if (nextIdx < sentences.size) {
                                currentSentenceIdx = nextIdx
                                speakCurrentSentence()
                            } else {
                                if (_state.value.stopAfterCurrentChapter) {
                                    stop()
                                } else {
                                    onChapterCompleted?.invoke()
                                }
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            _state.value = _state.value.copy(isPlaying = false, errorMsg = "语音合成出错")
                        }
                    }
                })
                _state.value = _state.value.copy(isReady = true, errorMsg = null)
                onReady?.invoke()
            } else {
                _state.value = _state.value.copy(
                    isReady = false,
                    errorMsg = "系统未安装中文 TTS 语音引擎，请在手机无障碍/文字转语音设置中启用"
                )
            }
        }
    }

    fun startChapter(
        chapterIndex: Int,
        rawText: String,
        startCharOffset: Int,
        rate: Float,
        pitchValue: Float,
        onSentenceChanged: (startChar: Int, endChar: Int) -> Unit,
        onFinishedChapter: () -> Unit
    ) {
        this.speechRate = rate.coerceIn(0.5f, 2.5f)
        this.pitch = pitchValue.coerceIn(0.6f, 1.8f)
        this.onSentenceStart = onSentenceChanged
        this.onChapterCompleted = onFinishedChapter

        initIfNeeded {
            sentences = splitSentences(rawText)
            if (sentences.isEmpty()) {
                _state.value = _state.value.copy(isPlaying = false)
                onChapterCompleted?.invoke()
                return@initIfNeeded
            }
            val foundIdx = sentences.indexOfFirst { it.endChar > startCharOffset }.coerceAtLeast(0)
            currentSentenceIdx = foundIdx
            _state.value = _state.value.copy(
                isPlaying = true,
                currentChapterIndex = chapterIndex,
                errorMsg = null
            )
            speakCurrentSentence()
        }
    }

    fun updateRateAndPitch(rate: Float, pitchValue: Float) {
        speechRate = rate.coerceIn(0.5f, 2.5f)
        pitch = pitchValue.coerceIn(0.6f, 1.8f)
        if (_state.value.isPlaying) {
            tts?.stop()
            speakCurrentSentence()
        }
    }

    fun pause() {
        tts?.stop()
        _state.value = _state.value.copy(isPlaying = false)
    }

    fun resume() {
        if (sentences.isEmpty()) return
        _state.value = _state.value.copy(isPlaying = true)
        speakCurrentSentence()
    }

    fun stop() {
        cancelSleepTimer()
        tts?.stop()
        _state.value = _state.value.copy(
            isPlaying = false,
            highlightStartChar = -1,
            highlightEndChar = -1,
            stopAfterCurrentChapter = false
        )
    }

    fun setSleepTimerMinutes(minutes: Int) {
        cancelSleepTimer()
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepRemainingMinutes = 0, stopAfterCurrentChapter = false)
            return
        }
        _state.value = _state.value.copy(sleepRemainingMinutes = minutes, stopAfterCurrentChapter = false)
        val tick = object : Runnable {
            override fun run() {
                val rem = _state.value.sleepRemainingMinutes - 1
                if (rem <= 0) {
                    stop()
                } else {
                    _state.value = _state.value.copy(sleepRemainingMinutes = rem)
                    mainHandler.postDelayed(this, 60_000L)
                }
            }
        }
        sleepRunnable = tick
        mainHandler.postDelayed(tick, 60_000L)
    }

    fun setStopAfterChapter(enabled: Boolean) {
        cancelSleepTimer()
        _state.value = _state.value.copy(
            stopAfterCurrentChapter = enabled,
            sleepRemainingMinutes = 0
        )
    }

    private fun cancelSleepTimer() {
        sleepRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepRunnable = null
    }

    private fun speakCurrentSentence() {
        val slice = sentences.getOrNull(currentSentenceIdx) ?: return
        val engine = tts ?: return
        engine.setSpeechRate(speechRate)
        engine.setPitch(pitch)
        engine.speak(slice.text, TextToSpeech.QUEUE_FLUSH, null, "utt_$currentSentenceIdx")
    }

    private fun splitSentences(rawText: String): List<SentenceSlice> {
        val list = mutableListOf<SentenceSlice>()
        var segStart = 0
        val len = rawText.length
        val delims = charArrayOf('。', '！', '？', '!', '?', '\n', '；', ';')
        var i = 0
        while (i < len) {
            val ch = rawText[i]
            val isEnd = ch in delims || (i - segStart >= 140 && (ch == '，' || ch == ','))
            if (isEnd) {
                val endPos = i + 1
                val sub = rawText.substring(segStart, endPos).trim()
                if (sub.isNotEmpty() && !sub.startsWith("[[IMG:")) {
                    list.add(SentenceSlice(sub, segStart, endPos))
                }
                segStart = endPos
            }
            i++
        }
        if (segStart < len) {
            val sub = rawText.substring(segStart, len).trim()
            if (sub.isNotEmpty() && !sub.startsWith("[[IMG:")) {
                list.add(SentenceSlice(sub, segStart, len))
            }
        }
        return list
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
