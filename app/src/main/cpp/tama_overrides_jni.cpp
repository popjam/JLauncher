// JNI for app.olauncher.tama.TamaOverrides: the Editor's edits swapped into the running core
// (~/tama/core/overrides.h), so the live pet draws and plays them at once. Same lock as tama_jni.cpp.
#include "overrides.h"
#include <jni.h>
#include <mutex>
#include <stdint.h>
#include <vector>

std::mutex& tama_jni_lock();
void tama_jni_frame_changed();

namespace {
constexpr int ANCHOR_VALUES = 6;    // feet x, y, head x, y, hand x, y
constexpr int NOTE_VALUES = 6;      // hz, ms, to, effect, a, b
constexpr int KIND_SPRITE = 0, KIND_CLIP = 1;
} // namespace

#define OVERRIDES_JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_app_olauncher_tama_TamaOverrides_##name
#define GUARD std::lock_guard<std::mutex> guard(tama_jni_lock())

// A sprite's art: ink and mask packed as the core's tables (mask null: the ink), anchors as ANCHOR_VALUES.
OVERRIDES_JNI(jboolean, sprite)(JNIEnv* env, jobject, jstring id, jint width, jint height, jbyteArray ink,
                                jbyteArray mask, jintArray anchors) {
    const jsize bytes = (width * height + 7) / 8;
    if (width <= 0 || height <= 0 || env->GetArrayLength(ink) < bytes || (mask && env->GetArrayLength(mask) < bytes) ||
        env->GetArrayLength(anchors) < ANCHOR_VALUES)
        return false;
    std::vector<uint8_t> ink_bits(static_cast<size_t>(bytes)), mask_bits(mask ? static_cast<size_t>(bytes) : 0);
    env->GetByteArrayRegion(ink, 0, bytes, reinterpret_cast<jbyte*>(ink_bits.data()));
    if (mask)
        env->GetByteArrayRegion(mask, 0, bytes, reinterpret_cast<jbyte*>(mask_bits.data()));
    jint a[ANCHOR_VALUES];
    env->GetIntArrayRegion(anchors, 0, ANCHOR_VALUES, a);
    const char* name = env->GetStringUTFChars(id, nullptr);
    bool ok;
    {
        GUARD;
        ok = tama::override_sprite(name, width, height, ink_bits.data(), mask ? mask_bits.data() : nullptr,
                                   tama::Point{a[0], a[1]}, tama::Point{a[2], a[3]}, tama::Point{a[4], a[5]});
        tama_jni_frame_changed();
    }
    env->ReleaseStringUTFChars(id, name);
    return ok;
}

// An animation clip: mode (0 loop, 1 once, 2 hold), each frame's sprite id and duration in ms.
OVERRIDES_JNI(jboolean, clip)(JNIEnv* env, jobject, jstring id, jint mode, jobjectArray sprites, jintArray durations) {
    const jsize n = env->GetArrayLength(sprites);
    if (n <= 0 || env->GetArrayLength(durations) < n || mode < tama::Loop || mode > tama::Hold)
        return false;
    std::vector<jstring> refs(static_cast<size_t>(n));
    std::vector<const char*> names(static_cast<size_t>(n));
    std::vector<uint32_t> ms(static_cast<size_t>(n));
    std::vector<jint> raw(static_cast<size_t>(n));
    env->GetIntArrayRegion(durations, 0, n, raw.data());
    for (jsize i = 0; i < n; i++) {
        refs[size_t(i)] = static_cast<jstring>(env->GetObjectArrayElement(sprites, i));
        names[size_t(i)] = refs[size_t(i)] ? env->GetStringUTFChars(refs[size_t(i)], nullptr) : "";
        ms[size_t(i)] = uint32_t(raw[size_t(i)] > 0 ? raw[size_t(i)] : 1);
    }
    const char* name = env->GetStringUTFChars(id, nullptr);
    bool ok;
    {
        GUARD;
        ok = tama::override_clip(name, tama::Playback(mode), int(n), names.data(), ms.data());
        tama_jni_frame_changed();
    }
    env->ReleaseStringUTFChars(id, name);
    for (jsize i = 0; i < n; i++)
        if (refs[size_t(i)]) {
            env->ReleaseStringUTFChars(refs[size_t(i)], names[size_t(i)]);
            env->DeleteLocalRef(refs[size_t(i)]);
        }
    return ok;
}

// A sound's notes, NOTE_VALUES ints each (SoundNote's fields in order).
OVERRIDES_JNI(jboolean, sound)(JNIEnv* env, jobject, jint sound, jintArray notes) {
    const jsize values = env->GetArrayLength(notes);
    if (values <= 0 || values % NOTE_VALUES)
        return false;
    std::vector<jint> raw(static_cast<size_t>(values));
    env->GetIntArrayRegion(notes, 0, values, raw.data());
    std::vector<tama::SoundNote> out(static_cast<size_t>(values / NOTE_VALUES));
    for (size_t i = 0; i < out.size(); i++) {
        const jint* v = &raw[i * NOTE_VALUES];
        out[i] = tama::SoundNote{uint16_t(v[0]), uint16_t(v[1]), uint16_t(v[2]), uint8_t(v[3]), uint8_t(v[4]),
                                 uint8_t(v[5])};
    }
    GUARD;
    return tama::override_sound(sound, out.data(), int(out.size()));
}

// Back to the built-in sprite (kind 0) or clip (1) id.
OVERRIDES_JNI(void, remove)(JNIEnv* env, jobject, jint kind, jstring id) {
    const char* name = env->GetStringUTFChars(id, nullptr);
    {
        GUARD;
        if (kind == KIND_SPRITE)
            tama::remove_sprite_override(name);
        else if (kind == KIND_CLIP)
            tama::remove_clip_override(name);
        tama_jni_frame_changed();
    }
    env->ReleaseStringUTFChars(id, name);
}
OVERRIDES_JNI(void, removeSound)(JNIEnv*, jobject, jint sound) {
    GUARD;
    tama::remove_sound_override(sound);
}
OVERRIDES_JNI(void, clear)(JNIEnv*, jobject) {
    GUARD;
    tama::clear_overrides();
    tama_jni_frame_changed();
}

// A note's frequency (its six values as in sound()) at each of the times in ms, for the Editor's own player.
OVERRIDES_JNI(void, frequencies)(JNIEnv* env, jobject, jintArray note, jdoubleArray ms, jintArray out) {
    const jsize n = env->GetArrayLength(ms);
    if (env->GetArrayLength(note) < NOTE_VALUES || env->GetArrayLength(out) < n)
        return;
    jint v[NOTE_VALUES];
    env->GetIntArrayRegion(note, 0, NOTE_VALUES, v);
    const tama::SoundNote sn{uint16_t(v[0]), uint16_t(v[1]), uint16_t(v[2]), uint8_t(v[3]), uint8_t(v[4]), uint8_t(v[5])};
    std::vector<jdouble> times(static_cast<size_t>(n));
    std::vector<jint> hz(static_cast<size_t>(n));
    env->GetDoubleArrayRegion(ms, 0, n, times.data());
    for (jsize k = 0; k < n; k++)
        hz[size_t(k)] = jint(tama::sound_note_frequency(sn, times[size_t(k)]));
    env->SetIntArrayRegion(out, 0, n, hz.data());
}
