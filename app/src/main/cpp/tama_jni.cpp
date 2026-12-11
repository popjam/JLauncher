// JNI for app.olauncher.tama.TamaNative: each call takes one lock and calls Tama's host adapter
// (~/tama/embed/bridge.cpp). Arrays are copied in and out; nothing here keeps a Java reference.
#include "tama_core.h"
#include <jni.h>
#include <mutex>
#include <stdint.h>
#include <string.h>

extern "C" {
void tama_host_new_pet(uint32_t seed, int keep_player, int year, int month, int day, int hour, int minute);
int tama_host_buttons(uint32_t down);
int tama_host_step(double seconds, int advance);
void tama_host_input_clear();
int tama_host_advance(double seconds, int force);
int tama_host_away(double seconds);
const uint8_t* tama_host_render(int detailed, double ui_seconds);
int tama_host_width();
int tama_host_height();
int tama_host_frame_bytes();
uint32_t tama_host_sound_serial();
int tama_host_sound_started();
int tama_host_sound_playing();
int tama_host_sound_on();
int tama_host_sound_note_count(int sound);
int tama_host_sound_note_hz(int sound, int i);
int tama_host_sound_note_ms(int sound, int i);
int tama_host_sound_note_effect(int sound, int i);
int tama_host_sound_note_frequency(int sound, int i, double ms);
uint8_t* tama_host_save_buffer();
int tama_host_save_capacity();
int tama_host_save_encode(double timestamp_ms, double sequence);
int tama_host_save_check(int size, double* sequence, double* timestamp_ms);
int tama_host_load(int size, double now_ms);
double tama_host_loaded_sequence();
int tama_host_info_count();
int tama_host_record_count();
void tama_host_info(double* info, uint16_t* records);
int tama_host_inspect(int size, double now_ms, double* info, uint16_t* records);
int tama_host_stat_count();
const char* tama_host_stat_label(int i);
double tama_host_stat_value(int i);
const char* tama_host_stage();
double tama_host_age_seconds();
int tama_host_open_settings();
}

namespace {
std::mutex lock;
constexpr int MAX_FRAME_BYTES = 4096;
constexpr int MAX_INFO = 64;
constexpr int MAX_RECORDS = 64;
static_assert(tama::GAME_RECORDS <= MAX_RECORDS, "MAX_RECORDS is too small for the core's game records");
uint8_t shown[MAX_FRAME_BYTES]; // the frame last handed out, to tell whether a new one differs
bool shown_valid = false;

// Copies a Java save into the adapter's buffer; its size, or -1 when it doesn't fit.
int put_save(JNIEnv* env, jbyteArray data) {
    const jsize size = env->GetArrayLength(data);
    if (size <= 0 || size > tama_host_save_capacity())
        return -1;
    env->GetByteArrayRegion(data, 0, size, reinterpret_cast<jbyte*>(tama_host_save_buffer()));
    return size;
}

// The adapter's Info enum (INFO_COUNT) is private to bridge.cpp, so its size is checked here before any
// call writes that many values into a MAX_INFO buffer.
bool info_fits() { return tama_host_info_count() <= MAX_INFO; }

void put_info(JNIEnv* env, const double* info, const uint16_t* records, jdoubleArray info_out, jintArray records_out) {
    const int n = tama_host_info_count();
    if (env->GetArrayLength(info_out) >= n)
        env->SetDoubleArrayRegion(info_out, 0, n, info);
    const int r = tama_host_record_count();
    if (env->GetArrayLength(records_out) >= r) {
        jint values[MAX_RECORDS];
        for (int i = 0; i < r; i++)
            values[i] = records[i];
        env->SetIntArrayRegion(records_out, 0, r, values);
    }
}
} // namespace

#define TAMA_JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_app_olauncher_tama_TamaNative_##name
#define GUARD std::lock_guard<std::mutex> guard(lock)

TAMA_JNI(void, newPet)(JNIEnv*, jobject, jint seed, jboolean keep, jint year, jint month, jint day, jint hour, jint minute) {
    GUARD;
    tama_host_new_pet(uint32_t(seed), keep ? 1 : 0, year, month, day, hour, minute);
    shown_valid = false;
}
TAMA_JNI(jint, buttons)(JNIEnv*, jobject, jint down) {
    GUARD;
    return tama_host_buttons(uint32_t(down));
}
TAMA_JNI(jint, step)(JNIEnv*, jobject, jdouble seconds, jboolean advance) {
    GUARD;
    return tama_host_step(seconds, advance ? 1 : 0);
}
TAMA_JNI(void, inputClear)(JNIEnv*, jobject) {
    GUARD;
    tama_host_input_clear();
}
TAMA_JNI(jboolean, advance)(JNIEnv*, jobject, jdouble seconds, jboolean force) {
    GUARD;
    return tama_host_advance(seconds, force ? 1 : 0) != 0;
}
TAMA_JNI(jboolean, away)(JNIEnv*, jobject, jdouble seconds) {
    GUARD;
    return tama_host_away(seconds) != 0;
}
// Draws the screen into out (packed bits); true when it differs from the frame drawn before.
TAMA_JNI(jboolean, render)(JNIEnv* env, jobject, jboolean detailed, jdouble ui_seconds, jbyteArray out) {
    GUARD;
    const int bytes = tama_host_frame_bytes();
    if (bytes > MAX_FRAME_BYTES || env->GetArrayLength(out) < bytes)
        return false;
    const uint8_t* frame = tama_host_render(detailed ? 1 : 0, ui_seconds);
    if (shown_valid && memcmp(frame, shown, size_t(bytes)) == 0)
        return false;
    memcpy(shown, frame, size_t(bytes));
    shown_valid = true;
    env->SetByteArrayRegion(out, 0, bytes, reinterpret_cast<const jbyte*>(frame));
    return true;
}
TAMA_JNI(void, invalidateFrame)(JNIEnv*, jobject) {
    GUARD;
    shown_valid = false;
}
TAMA_JNI(jint, width)(JNIEnv*, jobject) { return tama_host_width(); }
TAMA_JNI(jint, height)(JNIEnv*, jobject) { return tama_host_height(); }
TAMA_JNI(jint, frameBytes)(JNIEnv*, jobject) { return tama_host_frame_bytes(); }

TAMA_JNI(jint, soundSerial)(JNIEnv*, jobject) {
    GUARD;
    return jint(tama_host_sound_serial());
}
TAMA_JNI(jint, soundStarted)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_sound_started();
}
TAMA_JNI(jint, soundPlaying)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_sound_playing();
}
TAMA_JNI(jint, soundCount)(JNIEnv*, jobject) { return tama::SOUND_COUNT; }
TAMA_JNI(jboolean, soundOn)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_sound_on() != 0;
}
TAMA_JNI(jint, noteCount)(JNIEnv*, jobject, jint sound) {
    GUARD;
    return tama_host_sound_note_count(sound);
}
TAMA_JNI(jint, noteHz)(JNIEnv*, jobject, jint sound, jint i) {
    GUARD;
    return tama_host_sound_note_hz(sound, i);
}
TAMA_JNI(jint, noteMs)(JNIEnv*, jobject, jint sound, jint i) {
    GUARD;
    return tama_host_sound_note_ms(sound, i);
}
TAMA_JNI(jint, noteEffect)(JNIEnv*, jobject, jint sound, jint i) {
    GUARD;
    return tama_host_sound_note_effect(sound, i);
}
// A note's frequency at each of the times in ms (milliseconds into it) into out.
TAMA_JNI(void, noteFrequencies)(JNIEnv* env, jobject, jint sound, jint i, jdoubleArray ms, jintArray out) {
    const jsize n = env->GetArrayLength(ms);
    if (env->GetArrayLength(out) < n)
        return;
    jdouble* times = env->GetDoubleArrayElements(ms, nullptr);
    jint* hz = env->GetIntArrayElements(out, nullptr);
    {
        GUARD;
        for (jsize k = 0; k < n; k++)
            hz[k] = tama_host_sound_note_frequency(sound, i, times[k]);
    }
    env->ReleaseIntArrayElements(out, hz, 0);
    env->ReleaseDoubleArrayElements(ms, times, JNI_ABORT);
}

// The live pet as a save (null when it doesn't encode).
TAMA_JNI(jbyteArray, encode)(JNIEnv* env, jobject, jdouble timestamp_ms, jdouble sequence) {
    GUARD;
    const int size = tama_host_save_encode(timestamp_ms, sequence);
    if (size <= 0)
        return nullptr;
    jbyteArray out = env->NewByteArray(size);
    if (out)
        env->SetByteArrayRegion(out, 0, size, reinterpret_cast<const jbyte*>(tama_host_save_buffer()));
    return out;
}
// A save's sequence and timestamp into out[0], out[1]; false when it doesn't decode.
TAMA_JNI(jboolean, check)(JNIEnv* env, jobject, jbyteArray data, jdoubleArray out) {
    GUARD;
    const int size = put_save(env, data);
    double values[2] = {0, 0};
    if (env->GetArrayLength(out) < 2 || size < 0 || !tama_host_save_check(size, &values[0], &values[1]))
        return false;
    env->SetDoubleArrayRegion(out, 0, 2, values);
    return true;
}
// Loads a save as the live pet, caught up to now (see the adapter's LOAD_ results).
TAMA_JNI(jint, load)(JNIEnv* env, jobject, jbyteArray data, jdouble now_ms) {
    GUARD;
    const int size = put_save(env, data);
    if (size < 0)
        return 0;
    shown_valid = false;
    return tama_host_load(size, now_ms);
}
TAMA_JNI(jdouble, loadedSequence)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_loaded_sequence();
}
TAMA_JNI(jint, infoCount)(JNIEnv*, jobject) { return tama_host_info_count(); }
TAMA_JNI(jint, recordCount)(JNIEnv*, jobject) { return tama_host_record_count(); }
TAMA_JNI(void, info)(JNIEnv* env, jobject, jdoubleArray info_out, jintArray records_out) {
    double info[MAX_INFO];
    uint16_t records[MAX_RECORDS];
    if (!info_fits())
        return;
    {
        GUARD;
        tama_host_info(info, records);
    }
    put_info(env, info, records, info_out, records_out);
}
// A save's info and records, caught up to now, without touching the live pet; false when it doesn't decode.
TAMA_JNI(jboolean, inspect)(JNIEnv* env, jobject, jbyteArray data, jdouble now_ms, jdoubleArray info_out,
                            jintArray records_out) {
    double info[MAX_INFO];
    uint16_t records[MAX_RECORDS];
    if (!info_fits())
        return false;
    {
        GUARD;
        const int size = put_save(env, data);
        if (size < 0 || !tama_host_inspect(size, now_ms, info, records))
            return false;
    }
    put_info(env, info, records, info_out, records_out);
    return true;
}
TAMA_JNI(jint, statCount)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_stat_count();
}
TAMA_JNI(jstring, statLabel)(JNIEnv* env, jobject, jint i) {
    GUARD;
    return env->NewStringUTF(tama_host_stat_label(i));
}
TAMA_JNI(jdouble, statValue)(JNIEnv*, jobject, jint i) {
    GUARD;
    return tama_host_stat_value(i);
}
TAMA_JNI(jstring, stage)(JNIEnv* env, jobject) {
    GUARD;
    return env->NewStringUTF(tama_host_stage());
}
// A life stage's name for any pet (the Projects list's hint reads it from a save); the core's table
TAMA_JNI(jstring, stageName)(JNIEnv* env, jobject, jint stage) {
    return env->NewStringUTF(tama::stage_name(uint32_t(stage)));
}
TAMA_JNI(jdouble, ageSeconds)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_age_seconds();
}
TAMA_JNI(jboolean, openSettings)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_open_settings() != 0;
}
