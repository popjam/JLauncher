package app.olauncher.tama

/**
 * Tama's core, compiled from the sibling `~/tama` checkout with its host adapter (`embed/bridge.cpp`) into
 * `libtama.so`. One live pet per process; every call takes one lock in native code, so it's safe from any
 * thread, but only the Play page drives the live pet. Background readers use [inspect] on a save's bytes,
 * which never touches the live pet.
 */
object TamaNative {
    init {
        System.loadLibrary("tama")
    }

    // tama_host_buttons / step results (bits)
    const val STEP_SAVE = 1
    const val STEP_PAUSED = 2
    const val STEP_ACTIVITY = 4
    const val STEP_KEEP_AWAKE = 8

    // load results
    const val LOAD_FAILED = 0
    const val LOAD_OK = 1
    const val LOAD_TIME_OUT_OF_RANGE = 2

    // info fields (embed/bridge.cpp's Info)
    const val INFO_ATTENTION = 0
    const val INFO_NEGLECT = 1 // four values: hungry, unhappy, tired, dirty
    const val INFO_STAGE = 5
    const val INFO_ENDED = 6
    const val INFO_SETUP = 7
    const val INFO_PAUSED = 8
    const val INFO_ACTIVITY = 9
    const val INFO_KEEP_AWAKE = 10
    const val INFO_UNLOCKED = 11
    const val INFO_SOUND = 12

    external fun newPet(seed: Int, keepPlayer: Boolean, year: Int, month: Int, day: Int, hour: Int, minute: Int)
    external fun buttons(down: Int): Int
    external fun step(seconds: Double, advance: Boolean): Int
    external fun inputClear()
    external fun advance(seconds: Double, force: Boolean): Boolean
    external fun away(seconds: Double): Boolean
    external fun render(detailed: Boolean, uiSeconds: Double, out: ByteArray): Boolean
    external fun invalidateFrame()
    external fun width(): Int
    external fun height(): Int
    external fun frameBytes(): Int

    external fun soundSerial(): Int
    external fun soundStarted(): Int
    external fun soundPlaying(): Int
    external fun soundOn(): Boolean
    /** Sound ids run 1 until this (0: none) */
    external fun soundCount(): Int
    external fun noteCount(sound: Int): Int
    external fun noteHz(sound: Int, i: Int): Int
    external fun noteMs(sound: Int, i: Int): Int
    external fun noteEffect(sound: Int, i: Int): Int
    external fun noteFrequencies(sound: Int, i: Int, ms: DoubleArray, out: IntArray)

    external fun encode(timestampMs: Double, sequence: Double): ByteArray?
    external fun check(data: ByteArray, out: DoubleArray): Boolean
    external fun load(data: ByteArray, nowMs: Double): Int
    external fun loadedSequence(): Double
    external fun infoCount(): Int
    external fun recordCount(): Int
    external fun info(info: DoubleArray, records: IntArray)
    external fun inspect(data: ByteArray, nowMs: Double, info: DoubleArray, records: IntArray): Boolean

    external fun statCount(): Int
    external fun statLabel(i: Int): String
    external fun statValue(i: Int): Double
    external fun stage(): String
    /** The core's name for life stage [stage] ("BABY"); any pet, not only the live one */
    external fun stageName(stage: Int): String
    external fun ageSeconds(): Double
    external fun openSettings(): Boolean
}
