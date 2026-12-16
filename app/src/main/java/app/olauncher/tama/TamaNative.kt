package app.olauncher.tama

/**
 * Tama's core, compiled from the sibling `~/tama` checkout with its host adapter (`embed/bridge.cpp`) into
 * `libtama.so`. One live pet per process; every call takes one lock in native code, so it's safe from any
 * thread, but only the Play page drives the live pet. Background readers use [inspect] on a save's bytes,
 * which never touches the live pet.
 */
object TamaNative {
    init {
        System.loadLibrary(TamaCore.current.library)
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
    external fun load(data: ByteArray, nowMs: Double, keepExperiments: Boolean): Int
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

    // --- Tools (tama_jni.cpp): speed, pause, the simulator's pet controls, stat edits, the state viewer, the event log ---

    /** The pet's clock runs this many times real time while a page steps it (not during games, setup or a pause) */
    external fun setSpeed(speed: Double)
    external fun paused(): Boolean
    external fun setPaused(on: Boolean)

    // Actions (Tools > Actions), in the order of the page
    const val ACT_MEAL = 0
    const val ACT_SNACK = 1
    const val ACT_CLEAN = 2
    const val ACT_MEDICINE = 3
    const val ACT_LAMP = 4
    const val ACT_PAT = 5
    const val ACT_HUNGRY = 6
    const val ACT_UNHAPPY = 7
    const val ACT_TIRED = 8
    const val ACT_SICK = 9
    const val ACT_POO = 10
    const val ACT_EVOLVE = 11
    const val ACT_RANDOM = 12
    const val ACT_RESTORE = 13
    const val ACT_NEW_EGG = 14
    const val ACT_UNLOCK = 15

    // Why an action can't be done (0: it can)
    const val REASON_OK = 0
    const val REASON_SETUP = 1
    const val REASON_BUSY = 2
    const val REASON_ENDED = 3
    const val REASON_NOT_HATCHED = 4
    const val REASON_ASLEEP = 5
    const val REASON_CLEANING = 6
    const val REASON_ALREADY_CLEAN = 7
    const val REASON_NOT_SICK = 8
    const val REASON_CARE_FIRST = 9
    const val REASON_TOO_TIRED = 10
    const val REASON_SICK = 11
    const val REASON_NEEDS_CARE = 12
    const val REASON_COOLDOWN = 13
    const val REASON_ALREADY_HUNGRY = 14
    const val REASON_ALREADY_UNHAPPY = 15
    const val REASON_ALREADY_TIRED = 16
    const val REASON_ALREADY_SICK = 17
    const val REASON_MAX_POO = 18
    const val REASON_FINAL_STAGE = 19
    const val REASON_NONE_LEFT = 20
    const val REASON_ALL_UNLOCKED = 21
    const val REASON_NOT_NOW = 22

    external fun actionCount(): Int
    /** Each action's reason (0: it would work now), tried on a copy of the pet */
    external fun actionReasons(out: IntArray)
    /** Does an action on the live pet: 0 when done, else why not */
    external fun action(action: Int): Int

    // Pet fields (petFields / setPetField)
    const val PET_STAGE = 0
    const val PET_ID = 1
    const val PET_GENERATION = 2
    const val PET_STAGE_AGE = 3
    const val PET_CARE_MISSES = 4
    const val PET_MEALS = 5
    const val PET_SNACKS = 6
    const val PET_NEXT_STAGE = 7
    const val PET_GAMES_UNLOCKED = 8
    const val PET_GAMES_TOTAL = 9
    const val PET_STATUS = 10
    const val PET_LAMP_ON = 11
    const val PET_PAUSED = 12
    const val PET_ENDED = 13
    const val PET_ELAPSED = 14
    const val PET_POINTS = 15

    const val STATUS_HEALTHY = 0
    const val STATUS_SLEEPING = 1
    const val STATUS_SICK = 2
    const val STATUS_ENDED = 3

    external fun petFieldCount(): Int
    external fun petFields(out: DoubleArray)
    /** Stage, generation, stage age or status; false when the value isn't allowed */
    external fun setPetField(field: Int, value: Double): Boolean

    /** The stat table (resources/stats): an index's id, an id's range, value and setting it */
    external fun statId(i: Int): Int
    external fun statRange(id: Int, out: DoubleArray)
    external fun statById(id: Int): Double
    external fun setStat(id: Int, value: Double): Boolean

    external fun petName(): String
    external fun formName(): String
    external fun nameLength(): Int
    /** 1..[nameLength] of A-Z, 0-9, space, _ or -; false otherwise */
    external fun setName(name: String): Boolean

    /** Every State field, one a line: layer, path, value, saved (1/0), separated by tabs */
    external fun internals(): String
    external fun stateBytes(): Int
    external fun saveBytes(): Int

    /** The live pet's core events since the last call, one a line: wall ms, pet seconds, category, name, value (tabs) */
    external fun drainEvents(): String

    // --- Experiments (embed/bridge.cpp): runtime switches kept with the pet; the main core reports none ---

    /** How many experiments the core has */
    external fun experimentCount(): Int
    /** The permanent id (0..63) of the [i]th experiment */
    external fun experimentId(i: Int): Int
    external fun experimentOn(id: Int): Boolean
    /** Flips experiment [id] on the live pet at once */
    external fun experimentSet(id: Int, on: Boolean)
}
