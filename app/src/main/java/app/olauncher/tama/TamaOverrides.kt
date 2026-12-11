package app.olauncher.tama

/**
 * The Editor's edits swapped into the running core (`~/tama/core/overrides.h`, through
 * `tama_overrides_jni.cpp`): the live pet draws and plays them at once. Nothing here is saved by the core;
 * [TamaEdits.apply] pushes every edit again when the process starts.
 */
object TamaOverrides {
    init {
        // The library is TamaNative's
        TamaNative.width()
    }

    const val KIND_SPRITE = 0
    const val KIND_CLIP = 1

    /** A sprite's art: packed ink and mask (null: the ink), anchors feet x, y, head x, y, hand x, y */
    external fun sprite(id: String, width: Int, height: Int, ink: ByteArray, mask: ByteArray?, anchors: IntArray): Boolean

    /** A clip: mode 0 loop, 1 once, 2 hold; each frame's sprite and ms */
    external fun clip(id: String, mode: Int, sprites: Array<String>, durations: IntArray): Boolean

    /** A sound's notes, six values each (hz, ms, to, effect, a, b); [sound] is its id (1 + its place in sounds.json) */
    external fun sound(sound: Int, notes: IntArray): Boolean

    external fun remove(kind: Int, id: String)
    external fun removeSound(sound: Int)
    external fun clear()

    /** A note's frequency (its six values, as [sound] takes them) at each of [ms] milliseconds into it */
    external fun frequencies(note: IntArray, ms: DoubleArray, out: IntArray)
}
