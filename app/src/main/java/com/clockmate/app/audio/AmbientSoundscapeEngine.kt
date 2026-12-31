package com.clockmate.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class AcousticScene {
    OFFICE_CALM,
    HOME_COZY,
    ADV160_COMMUTE,
    NIGHT_SLEEP
}

/**
 * Lightweight, zero-asset procedural ambient soundscape synthesizer built directly on Android
 * [AudioTrack] (API 21–35 safe, 22,050 Hz mono PCM16).
 *
 * Runs on a low-priority daemon thread only while enabled (or during its brief click-free fade-out)
 * and releases all native audio resources immediately when stopped or [release]d.
 */
class AmbientSoundscapeEngine {

    private val stateLock = Any()

    @Volatile
    private var targetEnabled: Boolean = false

    @Volatile
    private var targetVolume: Float = DEFAULT_VOLUME

    @Volatile
    private var targetScene: AcousticScene = AcousticScene.OFFICE_CALM

    @Volatile
    private var targetRaining: Boolean = false

    @Volatile
    private var immediateStopRequested: Boolean = false

    private val pendingLampClick = AtomicBoolean(false)

    private var workerThread: Thread? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    fun updateState(
        enabled: Boolean,
        volume: Float,
        scene: AcousticScene,
        isRaining: Boolean
    ) {
        val clampedVolume = if (volume.isNaN()) DEFAULT_VOLUME else volume.coerceIn(0f, 1f)
        synchronized(stateLock) {
            targetEnabled = enabled
            targetVolume = clampedVolume
            targetScene = scene
            targetRaining = isRaining

            if (enabled) {
                immediateStopRequested = false
                val current = workerThread
                if (current == null || !current.isAlive) {
                    startWorkerLocked()
                }
            }
        }
    }

    /**
     * Injects a crisp, soft 25ms tactile desk-lamp switch click pulse into the active audio stream.
     */
    fun triggerLampClick() {
        if (targetEnabled) {
            pendingLampClick.set(true)
        }
    }

    /**
     * Cleanly stops playback, releases the underlying [AudioTrack], and terminates the worker thread.
     * Safe to call multiple times or from lifecycle callbacks (`onPause` / `onCleared`).
     */
    fun release() {
        val threadToStop: Thread?
        synchronized(stateLock) {
            targetEnabled = false
            immediateStopRequested = true
            pendingLampClick.set(false)
            threadToStop = workerThread
            workerThread = null
        }

        val track = activeTrack
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Exception) {
                // Ignore AudioTrack state transitions during shutdown.
            }
        }

        if (threadToStop != null && threadToStop !== Thread.currentThread()) {
            threadToStop.interrupt()
            try {
                threadToStop.join(250L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun startWorkerLocked() {
        val thread = Thread(
            { runAudioLoop() },
            "ClockMate-AmbientSynth"
        ).apply {
            isDaemon = true
            priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY)
        }
        workerThread = thread
        thread.start()
    }

    private fun runAudioLoop() {
        val minBufBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes <= 0) {
            clearWorkerRef()
            return
        }

        val chunkBytes = CHUNK_SAMPLES * 2
        val bufferBytes = maxOf(minBufBytes, chunkBytes * 2)
        var track: AudioTrack? = null
        var exitedAfterFadeOut = false

        try {
            track = createAudioTrack(bufferBytes)
            if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
                try {
                    track?.release()
                } catch (_: Exception) {
                    // Ignore release failures on uninitialized tracks.
                }
                return
            }

            activeTrack = track
            track.play()

            val pcm = ShortArray(CHUNK_SAMPLES)
            val synth = ProceduralSynthState(initialScene = targetScene, initialRain = targetRaining)

            while (!immediateStopRequested && !Thread.currentThread().isInterrupted) {
                val wantEnabled = targetEnabled
                val wantVolume = if (wantEnabled) targetVolume else 0f
                val wantScene = targetScene
                val wantRain = targetRaining

                if (pendingLampClick.getAndSet(false)) {
                    synth.triggerClick()
                }

                synth.renderChunk(
                    out = pcm,
                    targetGain = wantVolume,
                    scene = wantScene,
                    isRaining = wantRain
                )

                val written = track.write(pcm, 0, pcm.size)
                if (written < 0) {
                    break
                }

                // Exit cleanly once disabled and faded all the way to silence with no active click.
                if (!targetEnabled && synth.isSilent()) {
                    exitedAfterFadeOut = true
                    break
                }
            }
        } catch (_: Exception) {
            // Gracefully shut down if the audio output route becomes unavailable.
        } finally {
            activeTrack = null
            try {
                track?.pause()
                track?.flush()
                track?.stop()
            } catch (_: Exception) {
                // Ignore stop state exceptions.
            }
            try {
                track?.release()
            } catch (_: Exception) {
                // Ignore release exceptions.
            }

            synchronized(stateLock) {
                if (workerThread === Thread.currentThread()) {
                    workerThread = null
                }
                if (exitedAfterFadeOut && targetEnabled && !immediateStopRequested && workerThread == null) {
                    startWorkerLocked()
                }
            }
        }
    }

    private fun clearWorkerRef() {
        synchronized(stateLock) {
            if (workerThread === Thread.currentThread()) {
                workerThread = null
            }
        }
    }

    private fun createAudioTrack(bufferBytes: Int): AudioTrack? {
        return try {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    attributes,
                    format,
                    bufferBytes,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Pure zero-allocation DSP synthesizer state owned exclusively by the audio worker thread.
     */
    private class ProceduralSynthState(
        initialScene: AcousticScene,
        initialRain: Boolean
    ) {
        // Fast xorshift32 PRNG seed
        private var rngState: Int = 0x5EED1234

        // Smooth master volume envelope (starts at 0f for click-free fade-in)
        private var currentGain: Float = 0f

        // Per-scene smooth crossfade weights
        private var wNight: Float = if (initialScene == AcousticScene.NIGHT_SLEEP) 1f else 0f
        private var wOffice: Float = if (initialScene == AcousticScene.OFFICE_CALM) 1f else 0f
        private var wHome: Float = if (initialScene == AcousticScene.HOME_COZY) 1f else 0f
        private var wCommute: Float = if (initialScene == AcousticScene.ADV160_COMMUTE) 1f else 0f
        private var wRain: Float = if (initialRain) 1f else 0f

        // Brown noise + 2-pole low-pass filter state (NIGHT_SLEEP)
        private var brownAcc: Float = 0f
        private var nightLp1: Float = 0f
        private var nightLp2: Float = 0f
        private var nightBreathPhase: Double = 0.0

        // Paul Kellet 3-band pink noise + warm room filters (OFFICE_CALM / HOME_COZY)
        private var pinkB0: Float = 0f
        private var pinkB1: Float = 0f
        private var pinkB2: Float = 0f
        private var officeLp1: Float = 0f
        private var officeLp2: Float = 0f
        private var homeLp1: Float = 0f
        private var homeLp2: Float = 0f
        private var roomHumPhase: Double = 0.0

        // ADV160 scooter thrum + helmet wind rush state (ADV160_COMMUTE)
        private var enginePhase: Double = 0.0
        private var engineLfoPhase1: Double = 0.0
        private var engineLfoPhase2: Double = 0.0
        private var engineLp1: Float = 0f
        private var engineLp2: Float = 0f
        private var windBpLow: Float = 0f
        private var windBpBand: Float = 0f
        private var windLfoPhase: Double = 0.0

        // Rain on glass bandpass + soft droplet state
        private var rainBpLow: Float = 0f
        private var rainBpBand: Float = 0f
        private var rainBodyLp: Float = 0f
        private var dropEnv: Float = 0f
        private var dropPhase: Double = 0.0
        private var dropFreqHz: Double = 2100.0
        private var dropDecay: Float = 0.992f

        // Crisp 25ms tactile lamp-switch click pulse
        private var clickSampleIndex: Int = -1

        // Master DC-blocker state
        private var dcPrevIn: Float = 0f
        private var dcPrevOut: Float = 0f

        fun triggerClick() {
            clickSampleIndex = 0
        }

        fun isSilent(): Boolean = currentGain < SILENCE_THRESHOLD && clickSampleIndex < 0

        fun renderChunk(
            out: ShortArray,
            targetGain: Float,
            scene: AcousticScene,
            isRaining: Boolean
        ) {
            val tNight = if (scene == AcousticScene.NIGHT_SLEEP) 1f else 0f
            val tOffice = if (scene == AcousticScene.OFFICE_CALM) 1f else 0f
            val tHome = if (scene == AcousticScene.HOME_COZY) 1f else 0f
            val tCommute = if (scene == AcousticScene.ADV160_COMMUTE) 1f else 0f
            val tRain = if (isRaining) 1f else 0f

            for (i in out.indices) {
                // Smooth gain envelope (slightly faster fade-out than fade-in, zero pops)
                val gainAlpha = if (targetGain >= currentGain) GAIN_ATTACK_ALPHA else GAIN_RELEASE_ALPHA
                currentGain += (targetGain - currentGain) * gainAlpha

                // Smooth scene & rain crossfade weights
                wNight += (tNight - wNight) * SCENE_CROSSFADE_ALPHA
                wOffice += (tOffice - wOffice) * SCENE_CROSSFADE_ALPHA
                wHome += (tHome - wHome) * SCENE_CROSSFADE_ALPHA
                wCommute += (tCommute - wCommute) * SCENE_CROSSFADE_ALPHA
                wRain += (tRain - wRain) * RAIN_CROSSFADE_ALPHA

                val white = nextWhiteNoise()

                // Shared gentle pink & brown beds
                brownAcc = ((brownAcc + white * 0.032f) * 0.9955f).coerceIn(-1f, 1f)
                pinkB0 = 0.99765f * pinkB0 + white * 0.0990460f
                pinkB1 = 0.96300f * pinkB1 + white * 0.2965164f
                pinkB2 = 0.57000f * pinkB2 + white * 1.0526913f
                val pink = (pinkB0 + pinkB1 + pinkB2 + white * 0.1848f) * 0.11f

                var mix = 0f

                // 1. NIGHT_SLEEP: silky deep 2-pole low-pass filtered brown noise
                if (wNight > WEIGHT_EPSILON) {
                    nightBreathPhase += TWO_PI * 0.08 / SAMPLE_RATE
                    if (nightBreathPhase >= TWO_PI) nightBreathPhase -= TWO_PI
                    val breathMod = 0.5f + 0.5f * sin(nightBreathPhase).toFloat()
                    // Cutoff glides softly between ~145 Hz and ~205 Hz
                    val nightAlpha = 0.041f + breathMod * 0.017f
                    nightLp1 += (brownAcc - nightLp1) * nightAlpha
                    nightLp2 += (nightLp1 - nightLp2) * nightAlpha
                    mix += (nightLp2 * 1.55f) * wNight
                }

                // 2. OFFICE_CALM: ultra-soft warm studio air / quiet desk room tone
                if (wOffice > WEIGHT_EPSILON) {
                    val roomSource = pink * 0.55f + brownAcc * 0.35f
                    officeLp1 += (roomSource - officeLp1) * 0.135f // ~510 Hz
                    officeLp2 += (officeLp1 - officeLp2) * 0.165f
                    mix += (officeLp2 * 0.62f) * wOffice
                }

                // 3. HOME_COZY: deeper warm pink-brown domestic ambience
                if (wHome > WEIGHT_EPSILON) {
                    roomHumPhase += TWO_PI * 0.14 / SAMPLE_RATE
                    if (roomHumPhase >= TWO_PI) roomHumPhase -= TWO_PI
                    val warmDrift = 0.92f + 0.08f * sin(roomHumPhase).toFloat()
                    val cozySource = pink * 0.42f + brownAcc * 0.68f
                    homeLp1 += (cozySource - homeLp1) * 0.088f // ~320 Hz
                    homeLp2 += (homeLp1 - homeLp2) * 0.110f
                    mix += (homeLp2 * 0.78f * warmDrift) * wHome
                }

                // 4. ADV160_COMMUTE: muted low-RPM 160cc scooter thrum (~52Hz + 104Hz) + gentle wind rush
                if (wCommute > WEIGHT_EPSILON) {
                    engineLfoPhase1 += TWO_PI * 0.17 / SAMPLE_RATE
                    engineLfoPhase2 += TWO_PI * 0.073 / SAMPLE_RATE
                    if (engineLfoPhase1 >= TWO_PI) engineLfoPhase1 -= TWO_PI
                    if (engineLfoPhase2 >= TWO_PI) engineLfoPhase2 -= TWO_PI

                    val rpmDriftHz = 52.0 +
                        1.6 * sin(engineLfoPhase1) +
                        0.8 * sin(engineLfoPhase2)
                    enginePhase += TWO_PI * rpmDriftHz / SAMPLE_RATE
                    if (enginePhase >= TWO_PI) enginePhase -= TWO_PI

                    val fundamental = sin(enginePhase).toFloat()
                    val secondHarmonic = sin(enginePhase * 2.0).toFloat()
                    val thirdHarmonic = sin(enginePhase * 3.0).toFloat()
                    val rawEngine = fundamental * 0.56f + secondHarmonic * 0.28f + thirdHarmonic * 0.09f

                    // 2-pole warm low-pass (~185 Hz) keeps engine thrum silky and non-fatiguing
                    engineLp1 += (rawEngine - engineLp1) * 0.052f
                    engineLp2 += (engineLp1 - engineLp2) * 0.052f

                    // Gentle helmet wind rush via Chamberlin state-variable bandpass (~420 Hz)
                    windLfoPhase += TWO_PI * 0.23 / SAMPLE_RATE
                    if (windLfoPhase >= TWO_PI) windLfoPhase -= TWO_PI
                    val windSwirl = 0.78f + 0.22f * sin(windLfoPhase).toFloat()
                    val windF = 0.115f + 0.025f * sin(windLfoPhase).toFloat()
                    val windHigh = pink - windBpLow - 0.85f * windBpBand
                    windBpBand += windF * windHigh
                    windBpLow += windF * windBpBand

                    val commuteSample = engineLp2 * 0.36f +
                        windBpBand * 0.42f * windSwirl +
                        brownAcc * 0.22f
                    mix += commuteSample * wCommute
                }

                // 5. Layered rainfall pattering on glass (soft bandpass rain + delicate droplets)
                if (wRain > WEIGHT_EPSILON) {
                    val rainWhite = nextWhiteNoise()
                    // Chamberlin SVF bandpass centered ~1350 Hz (f ≈ 2*sin(pi*1350/22050) ≈ 0.382)
                    val rainHigh = rainWhite - rainBpLow - 0.92f * rainBpBand
                    rainBpBand += 0.375f * rainHigh
                    rainBpLow += 0.375f * rainBpBand

                    // Soft low rain bed (~380 Hz)
                    rainBodyLp += (pink - rainBodyLp) * 0.105f

                    // Occasional soft droplet tap on glass (~18–26 drops/sec statistically)
                    if (dropEnv < 0.002f && nextUnsignedFloat() < 0.00105f) {
                        dropEnv = 0.18f + nextUnsignedFloat() * 0.24f
                        dropFreqHz = 1550.0 + nextUnsignedFloat() * 1750.0
                        dropDecay = 0.986f + nextUnsignedFloat() * 0.008f
                        dropPhase = 0.0
                    }

                    var droplet = 0f
                    if (dropEnv > 0.0005f) {
                        dropPhase += TWO_PI * dropFreqHz / SAMPLE_RATE
                        if (dropPhase >= TWO_PI) dropPhase -= TWO_PI
                        droplet = sin(dropPhase).toFloat() * dropEnv
                        dropEnv *= dropDecay
                    }

                    val rainSample = rainBpBand * 0.17f + rainBodyLp * 0.32f + droplet * 0.14f
                    mix += rainSample * wRain
                }

                // Apply smooth master volume
                var sample = mix * currentGain

                // 6. Crisp soft 25ms tactile lamp-switch click pulse
                if (clickSampleIndex >= 0) {
                    val clickSample = synthesizeLampClickSample(clickSampleIndex, white)
                    clickSampleIndex++
                    if (clickSampleIndex >= LAMP_CLICK_SAMPLES) {
                        clickSampleIndex = -1
                    }
                    // Scale tactile click gently with master gain so muted remains silent
                    val clickGain = (currentGain * 1.15f).coerceAtMost(0.80f)
                    sample += clickSample * clickGain
                }

                // 1-pole DC blocker (removes any residual DC offset from brown noise)
                val dcClean = sample - dcPrevIn + 0.9975f * dcPrevOut
                dcPrevIn = sample
                dcPrevOut = dcClean

                // Gentle soft limiter to guarantee zero harsh digital clipping
                val limited = dcClean / (1f + abs(dcClean) * 0.35f)
                val pcmInt = (limited * OUTPUT_HEADROOM * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[i] = pcmInt.toShort()
            }
        }

        /**
         * Generates a 25ms tactile mechanical toggle switch pulse:
         * - Brief crisp mechanical contact snap (first ~4ms)
         * - Soft resonant lamp-housing body thud (4ms..25ms)
         * - Smooth fade-in/fade-out window with zero discontinuity at sample 0 or end.
         */
        private fun synthesizeLampClickSample(index: Int, white: Float): Float {
            val t = index.toDouble() / SAMPLE_RATE.toDouble()
            val norm = index.toFloat() / LAMP_CLICK_SAMPLES.toFloat()

            // Smooth 1.2ms attack & cosine tail at 25ms
            val attack = (index / 26f).coerceIn(0f, 1f)
            val tailWindow = 0.5f * (1f + cos(PI * norm).toFloat())

            // Crisp contact snap (fast 3.5ms decay)
            val snapEnv = exp(-t / 0.0032).toFloat()
            val snapTone = sin(TWO_PI * 2450.0 * t).toFloat() * 0.55f + white * 0.25f

            // Tactile switch body resonance (medium 9ms decay)
            val bodyEnv = exp(-t / 0.0085).toFloat()
            val bodyTone = sin(TWO_PI * 460.0 * t).toFloat() * 0.65f +
                sin(TWO_PI * 1180.0 * t).toFloat() * 0.30f

            return (snapTone * snapEnv * 0.45f + bodyTone * bodyEnv * 0.55f) * attack * tailWindow * 0.72f
        }

        private fun nextWhiteNoise(): Float {
            var x = rngState
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            rngState = x
            return (x.toFloat() / Int.MAX_VALUE.toFloat())
        }

        private fun nextUnsignedFloat(): Float {
            var x = rngState
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            rngState = x
            return ((x ushr 8).toFloat() / 16_777_216f)
        }
    }

    companion object {
        private const val SAMPLE_RATE = 22_050
        private const val CHUNK_SAMPLES = 1024 // ~46.4ms per write
        private const val LAMP_CLICK_SAMPLES = (SAMPLE_RATE * 25) / 1000 // exact 25ms pulse
        private const val DEFAULT_VOLUME = 0.35f
        private const val OUTPUT_HEADROOM = 0.72f
        private const val SILENCE_THRESHOLD = 0.0004f
        private const val WEIGHT_EPSILON = 0.0005f
        private const val TWO_PI = 2.0 * PI

        // Smooth exponential coefficients per sample at 22,050 Hz
        private val GAIN_ATTACK_ALPHA = (1.0 - exp(-1.0 / (SAMPLE_RATE * 0.22))).toFloat()
        private val GAIN_RELEASE_ALPHA = (1.0 - exp(-1.0 / (SAMPLE_RATE * 0.14))).toFloat()
        private val SCENE_CROSSFADE_ALPHA = (1.0 - exp(-1.0 / (SAMPLE_RATE * 0.38))).toFloat()
        private val RAIN_CROSSFADE_ALPHA = (1.0 - exp(-1.0 / (SAMPLE_RATE * 0.45))).toFloat()
    }
}
