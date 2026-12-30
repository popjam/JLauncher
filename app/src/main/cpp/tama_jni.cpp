// JNI for app.olauncher.tama.TamaNative: each call takes one lock and calls Tama's host adapter
// (~/tama/embed/bridge.cpp). Arrays are copied in and out; nothing here keeps a Java reference.
#include "events.h"
#include "runtime.h"
#include "tama_core.h"
#include <jni.h>
#include <math.h>
#include <mutex>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <string>
#include <time.h>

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
int tama_host_load(int size, double now_ms, int keep_experiments);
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
int tama_host_experiment_count();
int tama_host_experiment_id(int i);
int tama_host_experiment_on(int id);
void tama_host_experiment_set(int id, int on);
tama::State* tama_host_state();
tama::Config* tama_host_config();
}

namespace {
std::mutex lock;
constexpr int MAX_FRAME_BYTES = 4096;
constexpr int MAX_INFO = 64;
constexpr int MAX_RECORDS = 64;
static_assert(tama::GAME_RECORDS <= MAX_RECORDS, "MAX_RECORDS is too small for the core's game records");
uint8_t shown[MAX_FRAME_BYTES]; // the frame last handed out, to tell whether a new one differs
bool shown_valid = false;

// Tools > Time > Speed: the pet's clock runs this many times real time while a Tama page runs it (not during
// an activity, the identity setup or a pause, which keep real time).
double speed = 1;
void fast_forward(double seconds) {
    if (speed <= 1 || !(seconds > 0))
        return;
    const tama::State& s = *tama_host_state();
    if (s.paused || s.run.node || s.care.setup.step)
        return;
    tama_host_advance(seconds * (speed - 1), 0);
}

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

// The Editor's overrides (tama_overrides_jni.cpp) change what the core draws and plays: under the same lock,
// and the next render hands out a frame even when it matches the last one.
std::mutex& tama_jni_lock() { return lock; }
void tama_jni_frame_changed() { shown_valid = false; }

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
    const int out = tama_host_step(seconds, advance ? 1 : 0);
    if (advance)
        fast_forward(seconds);
    return out;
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
// keep_experiments: the live experiment switches stay (a copy of another pet); else the save's own come back.
TAMA_JNI(jint, load)(JNIEnv* env, jobject, jbyteArray data, jdouble now_ms, jboolean keep_experiments) {
    GUARD;
    const int size = put_save(env, data);
    if (size < 0)
        return 0;
    shown_valid = false;
    return tama_host_load(size, now_ms, keep_experiments ? 1 : 0);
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

TAMA_JNI(void, setSpeed)(JNIEnv*, jobject, jdouble value) {
    GUARD;
    speed = value >= 1 ? value : 1;
}
TAMA_JNI(jboolean, paused)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_state()->paused != 0;
}
TAMA_JNI(void, setPaused)(JNIEnv*, jobject, jboolean on) {
    GUARD;
    tama_host_state()->paused = on ? 1 : 0;
}

// ---- Tools > Log: the live pet's core events (core/events.h), kept in a ring until the app drains them ----
namespace {
struct Event {
    double wall_ms, pet_seconds;
    const char* category;
    const char* name;
    int value;
};
constexpr int EVENT_RING = 1024;
Event ring[EVENT_RING];
int ring_start = 0, ring_count = 0;

double wall_ms() {
    timespec t;
    clock_gettime(CLOCK_REALTIME, &t);
    return double(t.tv_sec) * 1000.0 + double(t.tv_nsec) / 1e6;
}

// Called by the core, already under the lock. Scratch pets (inspected saves, dry runs) are not logged.
void on_event(const tama::State* s, double seconds, const char* category, const char* event, int value) {
    if (s != tama_host_state() || !category || !event)
        return;
    const int at = (ring_start + ring_count) % EVENT_RING;
    ring[at] = Event{wall_ms(), seconds, category, event, value};
    if (ring_count < EVENT_RING)
        ring_count++;
    else
        ring_start = (ring_start + 1) % EVENT_RING;
}
} // namespace

JNIEXPORT jint JNI_OnLoad(JavaVM*, void*) {
    tama::event_sink() = on_event;
    return JNI_VERSION_1_6;
}

// The events since the last drain, oldest first, one a line: wall ms, pet seconds, category, name, value (tabs).
TAMA_JNI(jstring, drainEvents)(JNIEnv* env, jobject) {
    std::string out;
    {
        GUARD;
        char line[64];
        for (int i = 0; i < ring_count; i++) {
            const Event& e = ring[(ring_start + i) % EVENT_RING];
            snprintf(line, sizeof line, "%.0f\t%.1f\t", e.wall_ms, e.pet_seconds);
            out += line;
            out += e.category;
            out += '\t';
            out += e.name;
            snprintf(line, sizeof line, "\t%d\n", e.value);
            out += line;
        }
        ring_start = ring_count = 0;
    }
    return env->NewStringUTF(out.c_str());
}

// ---- Tools > Actions: the simulator's pet controls (prototype/pet_controls.py) ----
namespace {
enum Action {
    ACT_MEAL, ACT_SNACK, ACT_CLEAN, ACT_MEDICINE, ACT_LAMP, ACT_PAT, ACT_HUNGRY, ACT_UNHAPPY, ACT_TIRED, ACT_SICK,
    ACT_POO, ACT_EVOLVE, ACT_RANDOM, ACT_RESTORE, ACT_NEW_EGG, ACT_UNLOCK, ACTION_COUNT
};
// Why an action can't be done now (TamaNative.REASON_*); 0: it can.
enum Reason {
    R_OK, R_SETUP, R_BUSY, R_ENDED, R_NOT_HATCHED, R_ASLEEP, R_CLEANING, R_ALREADY_CLEAN, R_NOT_SICK, R_CARE_FIRST,
    R_TOO_TIRED, R_SICK, R_NEEDS_CARE, R_COOLDOWN, R_ALREADY_HUNGRY, R_ALREADY_UNHAPPY, R_ALREADY_TIRED,
    R_ALREADY_SICK, R_MAX_POO, R_FINAL_STAGE, R_NONE_LEFT, R_ALL_UNLOCKED, R_NOT_NOW
};
constexpr uint32_t MEAL_ITEM = 1;  // the simulator's Meal (an ordinary meal)
constexpr uint32_t SNACK_ITEM = 3; // and Snack (Pudding)
constexpr double LOW_NEED = 5;     // Make hungry / unhappy / tired set the stat to this

tama::State trial; // a copy of the live pet an action is tried on, to see whether it would work

// Restore: fed, happy, energised, awake, clean and healthy (pet_controls.restore).
void restore(tama::State& s, const tama::Config& c) {
    s.pet.hunger = 100;
    s.pet.happiness = 100;
    s.pet.energy = tama::max_energy(s, c);
    s.pet.poop_count = s.pet.sleeping = 0;
    s.care.sleep_kind = 0;
    s.care.lamp_off = 0;
    s.care.slept = s.care.deep = 0;
    s.care.stay_awake = c.stay_awake_seconds;
    s.care.sick = 0;
    s.care.recovery_remaining = s.care.risk_elapsed = s.care.poo_elapsed = 0;
    s.care.missed_mask = 0;
    for (int i = 0; i < tama::NEED_COUNT; i++)
        s.care.neglect[i] = 0;
    s.wipe_elapsed = s.eat_elapsed = tama::NOT_RUNNING;
    s.message = tama::MessageHealthy;
}

// The reasons every action shares, in WORDING's order (Save error is the app's: no live pet).
int common_reason(const tama::State& s, int action) {
    if (action == ACT_NEW_EGG)
        return R_OK;
    if (s.care.setup.step)
        return R_SETUP;
    if (s.run.node)
        return R_BUSY;
    if (action == ACT_RANDOM)
        return R_OK;
    if (s.life.ended)
        return R_ENDED;
    if (s.care.stage == tama::Egg && action != ACT_EVOLVE && action != ACT_UNLOCK)
        return R_NOT_HATCHED;
    return R_OK;
}

// Does action on s; R_OK when it did, else why not (s may be partly changed: use on a copy to ask).
int perform(tama::State& s, tama::Config& c, int action) {
    const int common = common_reason(s, action);
    if (common)
        return common;
    const bool wiping = s.wipe_elapsed >= 0;
    switch (action) {
    case ACT_MEAL:
    case ACT_SNACK:
        if (s.pet.sleeping)
            return R_ASLEEP;
        return tama::feed_food(s, c, action == ACT_MEAL ? MEAL_ITEM : SNACK_ITEM) ? R_OK : R_NOT_NOW;
    case ACT_CLEAN:
        if (wiping)
            return R_CLEANING;
        if (s.pet.sleeping)
            return R_ASLEEP;
        if (!s.pet.poop_count)
            return R_ALREADY_CLEAN;
        return tama::clean(s, c) ? R_OK : R_NOT_NOW;
    case ACT_MEDICINE:
        if (s.pet.sleeping)
            return R_ASLEEP;
        if (!s.care.sick)
            return R_NOT_SICK;
        if (tama::treat(s, c))
            return R_OK;
        return s.message == tama::MessageCareFirst ? R_CARE_FIRST : R_NOT_NOW;
    case ACT_LAMP:
        return tama::lamp_toggle(s, c) ? R_OK : R_NOT_NOW;
    case ACT_PAT:
        if (tama::train(s, c, true))
            return R_OK;
        if (s.message == tama::MessageNeedARest)
            return R_TOO_TIRED;
        if (s.message == tama::MessageCareFirst)
            return s.care.sick ? R_SICK : R_NEEDS_CARE;
        if (s.message == tama::MessageTryLater)
            return R_COOLDOWN;
        return R_NOT_NOW;
    case ACT_HUNGRY:
        if (s.pet.hunger <= LOW_NEED)
            return R_ALREADY_HUNGRY;
        s.pet.hunger = LOW_NEED;
        break;
    case ACT_UNHAPPY:
        if (s.pet.happiness <= LOW_NEED)
            return R_ALREADY_UNHAPPY;
        s.pet.happiness = LOW_NEED;
        break;
    case ACT_TIRED:
        if (s.pet.energy <= LOW_NEED)
            return R_ALREADY_TIRED;
        s.pet.energy = LOW_NEED;
        break;
    case ACT_SICK:
        if (s.care.sick)
            return R_ALREADY_SICK;
        s.care.sick = 1;
        s.care.recovery_remaining = 0;
        s.message = tama::MessageSick;
        break;
    case ACT_POO:
        if (wiping)
            return R_CLEANING;
        if (s.pet.poop_count >= c.max_poop)
            return R_MAX_POO;
        return tama::add_poop(s, c) ? R_OK : R_NOT_NOW;
    case ACT_EVOLVE:
        return tama::verify_evolve(s, c) ? R_OK : R_FINAL_STAGE;
    case ACT_RANDOM:
        return tama::verify_random_character(s, c) ? R_OK : R_NONE_LEFT;
    case ACT_RESTORE:
        restore(s, c);
        break;
    case ACT_NEW_EGG:
        if (s.run.node)
            tama::activity_cancel(s);
        tama::verify_restart(s, c);
        return R_OK;
    case ACT_UNLOCK: {
        const auto every = tama::game_bits();
        if ((s.life.unlocked_games & every) == every)
            return R_ALL_UNLOCKED;
        s.life.unlocked_games |= every;
        break;
    }
    default:
        return R_NOT_NOW;
    }
    tama::care_refresh(s, c);
    return R_OK;
}
} // namespace

TAMA_JNI(jint, actionCount)(JNIEnv*, jobject) { return ACTION_COUNT; }

// Whether each action would work now (0) or why not, into out (tried on a copy; the live pet is untouched).
TAMA_JNI(void, actionReasons)(JNIEnv* env, jobject, jintArray out) {
    jint reasons[ACTION_COUNT];
    {
        GUARD;
        const tama::State& live = *tama_host_state();
        tama::Config config = *tama_host_config();
        for (int a = 0; a < ACTION_COUNT; a++) {
            trial = live;
            reasons[a] = perform(trial, config, a);
        }
    }
    if (env->GetArrayLength(out) >= ACTION_COUNT)
        env->SetIntArrayRegion(out, 0, ACTION_COUNT, reasons);
}

// Does an action on the live pet: 0 when done, else why not.
TAMA_JNI(jint, action)(JNIEnv*, jobject, jint action) {
    GUARD;
    if (action < 0 || action >= ACTION_COUNT)
        return R_NOT_NOW;
    tama::State& live = *tama_host_state();
    trial = live;
    const int reason = perform(trial, *tama_host_config(), action);
    if (reason == R_OK) {
        // Done for real (so its events are the live pet's)
        perform(live, *tama_host_config(), action);
        shown_valid = false;
    }
    return reason;
}

// ---- Tools > Stats: the simulator's character stats (prototype/character_stats.py) ----
namespace {
// TamaNative.PET_*: the fields petFields reads and setPetField writes.
enum PetField {
    PF_STAGE, PF_PET_ID, PF_GENERATION, PF_STAGE_AGE, PF_CARE_MISSES, PF_MEALS, PF_SNACKS, PF_NEXT_STAGE,
    PF_GAMES_UNLOCKED, PF_GAMES_TOTAL, PF_STATUS, PF_LAMP_ON, PF_PAUSED, PF_ENDED, PF_ELAPSED, PF_POINTS,
    PET_FIELD_COUNT
};
enum Status { STATUS_HEALTHY, STATUS_SLEEPING, STATUS_SICK, STATUS_ENDED };
constexpr double MAX_STAGE_AGE = 315576000000.0; // the simulator's limit (ten thousand years)
constexpr double MAX_GENERATION = 4294967295.0;

int bits(uint64_t v) {
    int n = 0;
    for (; v; v &= v - 1)
        n++;
    return n;
}

// A staged change is kept only if the pet still encodes as a save (as the simulator checks).
bool encodes(const tama::State& s) {
    static uint8_t buffer[tama::SAVE_BYTES];
    return tama::encode_save(buffer, sizeof buffer, s, 0, 1) > 0;
}
bool commit(tama::State& staged) {
    if (!encodes(staged))
        return false;
    tama::care_refresh(staged, *tama_host_config());
    *tama_host_state() = staged;
    shown_valid = false;
    return true;
}
} // namespace

TAMA_JNI(void, petFields)(JNIEnv* env, jobject, jdoubleArray out) {
    double v[PET_FIELD_COUNT];
    {
        GUARD;
        const tama::State& s = *tama_host_state();
        const tama::Config& c = *tama_host_config();
        v[PF_STAGE] = s.care.stage;
        v[PF_PET_ID] = s.care.pet_id;
        v[PF_GENERATION] = s.care.generation;
        v[PF_STAGE_AGE] = s.care.stage_age;
        v[PF_CARE_MISSES] = s.care.care_misses;
        v[PF_MEALS] = s.care.meals;
        v[PF_SNACKS] = s.care.snacks;
        v[PF_NEXT_STAGE] = s.life.ended ? -1 : tama::lifecycle_remaining(s, c);
        v[PF_GAMES_UNLOCKED] = s.life.ended ? 0 : bits(s.life.unlocked_games & tama::game_bits());
        v[PF_GAMES_TOTAL] = bits(tama::game_bits());
        v[PF_STATUS] = s.life.ended      ? STATUS_ENDED
                       : s.pet.sleeping ? STATUS_SLEEPING
                       : s.care.sick    ? STATUS_SICK
                                        : STATUS_HEALTHY;
        v[PF_LAMP_ON] = s.care.lamp_off ? 0 : 1;
        v[PF_PAUSED] = s.paused ? 1 : 0;
        v[PF_ENDED] = s.life.ended ? 1 : 0;
        v[PF_ELAPSED] = s.elapsed_seconds;
        v[PF_POINTS] = s.progress.points;
    }
    if (env->GetArrayLength(out) >= PET_FIELD_COUNT)
        env->SetDoubleArrayRegion(out, 0, PET_FIELD_COUNT, v);
}

TAMA_JNI(jint, petFieldCount)(JNIEnv*, jobject) { return PET_FIELD_COUNT; }

// Sets one of the editable pet fields (stage, generation, stage age, status); false when it isn't allowed.
TAMA_JNI(jboolean, setPetField)(JNIEnv*, jobject, jint field, jdouble value) {
    GUARD;
    tama::State staged = *tama_host_state();
    const tama::Config& c = *tama_host_config();
    if (!isfinite(value))
        return false;
    switch (field) {
    case PF_STAGE:
        if (value < 0 || value >= tama::StageCount || !tama::verify_life_stage(staged, c, uint32_t(value)))
            return false;
        break;
    case PF_GENERATION:
        if (value < 1 || value > MAX_GENERATION || value != floor(value))
            return false;
        staged.care.generation = uint32_t(value);
        break;
    case PF_STAGE_AGE:
        if (value < 0 || value > MAX_STAGE_AGE)
            return false;
        staged.care.stage_age = value;
        break;
    case PF_STATUS: {
        const int choice = int(value);
        if (staged.life.ended || choice < STATUS_HEALTHY || choice > STATUS_SICK)
            return false;
        // Asleep: a nap (it becomes the night's sleep at night); awake: kept awake for a while, even at night.
        const bool sleeping = choice == STATUS_SLEEPING;
        const bool was = staged.care.sleep_kind != 0;
        staged.pet.sleeping = sleeping ? 1 : 0;
        if (sleeping != was) {
            staged.care.sleep_kind = sleeping ? tama::SleepNap : tama::SleepAwake;
            staged.care.slept = staged.care.deep = 0;
            staged.care.stay_awake = sleeping ? 0 : c.stay_awake_seconds;
        }
        staged.message = sleeping ? tama::MessageZzz : choice == STATUS_SICK ? tama::MessageSick : tama::MessageHealthy;
        if (!sleeping) {
            staged.care.sick = choice == STATUS_SICK ? 1 : 0;
            staged.care.recovery_remaining = 0;
            staged.care.risk_elapsed = 0;
        }
        break;
    }
    default:
        return false;
    }
    return commit(staged);
}

// The stat table's (resources/stats) id at an index, its range, and setting one by id.
TAMA_JNI(jint, statId)(JNIEnv*, jobject, jint i) {
    const auto* stat = tama::stat_at(i);
    return stat ? jint(stat->id) : 0;
}
TAMA_JNI(void, statRange)(JNIEnv* env, jobject, jint id, jdoubleArray out) {
    double range[2] = {0, 0};
    if (const auto* stat = tama::stat_definition(uint32_t(id))) {
        range[0] = stat->min;
        range[1] = stat->max;
    }
    if (env->GetArrayLength(out) >= 2)
        env->SetDoubleArrayRegion(out, 0, 2, range);
}
TAMA_JNI(jdouble, statById)(JNIEnv*, jobject, jint id) {
    GUARD;
    const auto* stat = tama::stat_definition(uint32_t(id));
    return stat ? tama::stat_value(*tama_host_state(), *stat) : 0;
}
TAMA_JNI(jboolean, setStat)(JNIEnv*, jobject, jint id, jdouble value) {
    GUARD;
    const auto* stat = tama::stat_definition(uint32_t(id));
    if (!stat || !isfinite(value))
        return false;
    tama::State staged = *tama_host_state();
    const tama::Config& c = *tama_host_config();
    double low = stat->min, high = stat->max > stat->min ? stat->max : HUGE_VAL;
    if (stat->storage == tama::StatWeight) {
        low = c.min_weight > low ? c.min_weight : low;
        high = c.max_weight < high ? c.max_weight : high;
    }
    if (value < low || value > high)
        return false;
    switch (stat->storage) {
    case tama::StatHunger:
        staged.pet.hunger = value;
        break;
    case tama::StatHappiness:
        staged.pet.happiness = value;
        break;
    case tama::StatEnergy:
        staged.pet.energy = value;
        break;
    case tama::StatWeight:
        staged.care.weight = value;
        break;
    case tama::StatTraining:
        staged.care.training = value;
        break;
    case tama::StatPoints:
        if (value != floor(value))
            return false;
        staged.progress.points = uint32_t(value);
        break;
    case tama::StatExtra:
        if (stat->slot >= uint32_t(tama::MAX_EXTRA_STATS))
            return false;
        staged.progress.extra[stat->slot] = value;
        break;
    case tama::StatSkill:
        if (stat->slot >= uint32_t(tama::SkillCount))
            return false;
        staged.care.skills[stat->slot] = value;
        break;
    default:
        return false;
    }
    return commit(staged);
}

// The pet's name and its character's name
TAMA_JNI(jstring, petName)(JNIEnv* env, jobject) {
    GUARD;
    char name[tama::NAME_LENGTH + 1];
    memcpy(name, tama_host_state()->care.name, sizeof name);
    name[tama::NAME_LENGTH] = 0;
    return env->NewStringUTF(name);
}
TAMA_JNI(jstring, formName)(JNIEnv* env, jobject) {
    GUARD;
    const auto* form = tama::character_definition(tama_host_state()->care.form_id);
    return env->NewStringUTF(form ? form->name : "");
}
TAMA_JNI(jint, nameLength)(JNIEnv*, jobject) { return tama::NAME_LENGTH; }
// Sets the name: 1..NAME_LENGTH of A-Z, 0-9, space, _ or - (the app upper-cases it first).
TAMA_JNI(jboolean, setName)(JNIEnv* env, jobject, jstring text) {
    const char* chars = env->GetStringUTFChars(text, nullptr);
    if (!chars)
        return false;
    const size_t n = strlen(chars);
    bool ok = n >= 1 && n <= size_t(tama::NAME_LENGTH);
    for (size_t i = 0; ok && i < n; i++) {
        const char ch = chars[i];
        ok = (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || ch == ' ' || ch == '_' || ch == '-';
    }
    if (ok) {
        GUARD;
        tama::State staged = *tama_host_state();
        memset(staged.care.name, 0, sizeof staged.care.name);
        memcpy(staged.care.name, chars, n);
        ok = commit(staged);
    }
    env->ReleaseStringUTFChars(text, chars);
    return ok;
}

// ---- Tools > Stats > Internals: every plain field of the live pet's State, by layer (the simulator's state viewer) ----
namespace {
enum FieldType { T_DOUBLE, T_U32, T_I32, T_U16, T_TEXT, T_U64 };
enum Layer { L_PLAYER, L_LIFE, L_CLOCK, L_NOW };
struct Field {
    const char* path;
    int layer, type;
    size_t offset;
    int count; // array elements (1: a plain field)
    size_t stride;
};
#define FIELD(layer, type, path) {#path, layer, type, offsetof(tama::State, path), 1, 0}
#define ARRAY(layer, type, path, n) {#path, layer, type, offsetof(tama::State, path), n, sizeof(((tama::State*)nullptr)->path[0])}
constexpr int GAMES_TYPE = sizeof(tama::State{}.life.unlocked_games) == sizeof(uint64_t) ? T_U64 : T_U32;
const Field fields[] = {
    FIELD(L_PLAYER, T_U32, player.sound),
    ARRAY(L_PLAYER, T_U16, player.records, tama::GAME_RECORDS),
    FIELD(L_LIFE, T_DOUBLE, pet.hunger),
    FIELD(L_LIFE, T_DOUBLE, pet.happiness),
    FIELD(L_LIFE, T_DOUBLE, pet.energy),
    FIELD(L_LIFE, T_DOUBLE, pet.age_seconds),
    FIELD(L_LIFE, T_I32, pet.sleeping),
    FIELD(L_LIFE, T_I32, pet.poop_count),
    FIELD(L_LIFE, T_DOUBLE, care.stage_age),
    FIELD(L_LIFE, T_DOUBLE, care.weight),
    FIELD(L_LIFE, T_DOUBLE, care.day_seconds),
    FIELD(L_LIFE, T_DOUBLE, care.poo_elapsed),
    FIELD(L_LIFE, T_DOUBLE, care.risk_elapsed),
    FIELD(L_LIFE, T_DOUBLE, care.recovery_remaining),
    FIELD(L_LIFE, T_DOUBLE, care.training),
    ARRAY(L_LIFE, T_DOUBLE, care.skills, tama::SkillCount),
    ARRAY(L_LIFE, T_DOUBLE, care.neglect, tama::NEED_COUNT),
    FIELD(L_LIFE, T_DOUBLE, care.training_remaining),
    FIELD(L_LIFE, T_U32, care.form_id),
    FIELD(L_LIFE, T_U32, care.pet_id),
    FIELD(L_LIFE, T_U32, care.generation),
    FIELD(L_LIFE, T_U32, care.stage),
    FIELD(L_LIFE, T_U32, care.gender),
    FIELD(L_LIFE, T_U32, care.attention),
    FIELD(L_LIFE, T_U32, care.missed_mask),
    FIELD(L_LIFE, T_U32, care.care_misses),
    FIELD(L_LIFE, T_U32, care.meals),
    FIELD(L_LIFE, T_U32, care.snacks),
    FIELD(L_LIFE, T_U32, care.treatments),
    FIELD(L_LIFE, T_I32, care.sick),
    FIELD(L_LIFE, T_I32, care.sleep_kind),
    FIELD(L_LIFE, T_TEXT, care.name),
    FIELD(L_LIFE, T_U32, care.birth_year),
    FIELD(L_LIFE, T_U32, care.birth_month),
    FIELD(L_LIFE, T_U32, care.birth_day),
    FIELD(L_LIFE, T_U32, care.setup.step),
    FIELD(L_LIFE, T_U32, care.setup.field),
    FIELD(L_LIFE, T_U32, care.setup.hour),
    FIELD(L_LIFE, T_U32, care.setup.minute),
    FIELD(L_LIFE, T_U32, care.setup.letter),
    FIELD(L_LIFE, T_U32, care.lamp_off),
    FIELD(L_LIFE, T_DOUBLE, care.stay_awake),
    FIELD(L_LIFE, T_DOUBLE, care.slept),
    FIELD(L_LIFE, T_DOUBLE, care.deep),
    FIELD(L_LIFE, T_DOUBLE, life.transition_remaining),
    FIELD(L_LIFE, T_U32, life.previous_form),
    FIELD(L_LIFE, T_U32, life.adult_form),
    FIELD(L_LIFE, T_U32, life.ended),
    FIELD(L_LIFE, GAMES_TYPE, life.unlocked_games),
    FIELD(L_LIFE, T_U32, life.history_count),
    ARRAY(L_LIFE, T_U16, inventory.count, tama::MAX_ITEMS),
    FIELD(L_LIFE, T_U32, progress.points),
    FIELD(L_LIFE, T_U32, progress.shop_period),
    ARRAY(L_LIFE, T_U32, progress.shop_stock, tama::SHOP_SLOTS),
    ARRAY(L_LIFE, T_DOUBLE, progress.extra, tama::MAX_EXTRA_STATS),
    FIELD(L_CLOCK, T_DOUBLE, elapsed_seconds),
    FIELD(L_CLOCK, T_U32, random),
    FIELD(L_CLOCK, T_I32, paused),
    FIELD(L_NOW, T_I32, menu.selected),
    FIELD(L_NOW, T_I32, menu.node),
    FIELD(L_NOW, T_I32, menu.cursor),
    FIELD(L_NOW, T_I32, menu.health_page),
    FIELD(L_NOW, T_I32, message),
    FIELD(L_NOW, T_DOUBLE, wipe_elapsed),
    FIELD(L_NOW, T_DOUBLE, eat_elapsed),
    FIELD(L_NOW, T_DOUBLE, meditate_elapsed),
    FIELD(L_NOW, T_DOUBLE, activity_held),
    FIELD(L_NOW, T_I32, reward),
    FIELD(L_NOW, T_I32, run.node),
    FIELD(L_NOW, T_I32, run.step),
    FIELD(L_NOW, T_DOUBLE, run.elapsed),
    FIELD(L_NOW, T_I32, run.score),
    FIELD(L_NOW, T_U32, run.points),
    FIELD(L_NOW, T_U32, run.rating),
    FIELD(L_NOW, T_I32, run.stakes),
    FIELD(L_NOW, T_I32, run.change),
    FIELD(L_NOW, T_I32, run.record),
    FIELD(L_NOW, T_I32, run.new_record),
};
#undef FIELD
#undef ARRAY
constexpr int FIELD_COUNT = int(sizeof fields / sizeof fields[0]);

uint8_t* at(tama::State& s, const Field& f, int i) { return reinterpret_cast<uint8_t*>(&s) + f.offset + size_t(i) * f.stride; }

void print(const tama::State& s, const Field& f, int i, std::string& out) {
    const uint8_t* p = at(const_cast<tama::State&>(s), f, i);
    char text[64];
    switch (f.type) {
    case T_DOUBLE: {
        double v;
        memcpy(&v, p, sizeof v);
        if (v == floor(v) && fabs(v) < 1e15)
            snprintf(text, sizeof text, "%.0f", v);
        else
            snprintf(text, sizeof text, "%.3f", v);
        break;
    }
    case T_U32: {
        uint32_t v;
        memcpy(&v, p, sizeof v);
        snprintf(text, sizeof text, "%u", v);
        break;
    }
    case T_U64: {
        uint64_t v;
        memcpy(&v, p, sizeof v);
        snprintf(text, sizeof text, "%llu", static_cast<unsigned long long>(v));
        break;
    }
    case T_I32: {
        int32_t v;
        memcpy(&v, p, sizeof v);
        snprintf(text, sizeof text, "%d", v);
        break;
    }
    case T_U16: {
        uint16_t v;
        memcpy(&v, p, sizeof v);
        snprintf(text, sizeof text, "%u", unsigned(v));
        break;
    }
    default: {
        char name[tama::NAME_LENGTH + 1];
        memcpy(name, p, tama::NAME_LENGTH);
        name[tama::NAME_LENGTH] = 0;
        snprintf(text, sizeof text, "\"%s\"", name);
    }
    }
    out += text;
}

// Whether a field is in a save: nudged on a copy, the save's bytes change (measured, as the simulator does).
uint8_t saved_flags[256];
bool saved_known = false;
tama::State nudged;
uint8_t base_save[tama::SAVE_BYTES], nudged_save[tama::SAVE_BYTES];

bool differs(const tama::State& base, size_t base_size, const Field& f, int i) {
    nudged = base;
    uint8_t* p = at(nudged, f, i);
    switch (f.type) {
    case T_DOUBLE: {
        double v;
        memcpy(&v, p, sizeof v);
        v += 1.5;
        memcpy(p, &v, sizeof v);
        break;
    }
    case T_TEXT:
        p[0] = p[0] == 'Q' ? 'R' : 'Q';
        break;
    default:
        p[0] ^= 1;
    }
    const size_t size = tama::encode_save(nudged_save, sizeof nudged_save, nudged, 0, 1);
    return size == 0 || size != base_size || memcmp(base_save, nudged_save, size) != 0;
}

void measure_saved(const tama::State& s) {
    const size_t base = tama::encode_save(base_save, sizeof base_save, s, 0, 1);
    int k = 0;
    for (int n = 0; n < FIELD_COUNT; n++)
        for (int i = 0; i < fields[n].count && k < int(sizeof saved_flags); i++, k++)
            saved_flags[k] = differs(s, base, fields[n], i) ? 1 : 0;
    saved_known = true;
}
} // namespace

// Every field, one a line: layer (0 Player, 1 Life, 2 Clock, 3 Now), path, value, saved (1/0), by tabs.
TAMA_JNI(jstring, internals)(JNIEnv* env, jobject) {
    std::string out;
    {
        GUARD;
        const tama::State& s = *tama_host_state();
        if (!saved_known)
            measure_saved(s);
        int k = 0;
        char line[32];
        for (int n = 0; n < FIELD_COUNT; n++) {
            const Field& f = fields[n];
            for (int i = 0; i < f.count; i++, k++) {
                snprintf(line, sizeof line, "%d\t", f.layer);
                out += line;
                out += f.path;
                if (f.count > 1) {
                    snprintf(line, sizeof line, "[%d]", i);
                    out += line;
                }
                out += '\t';
                print(s, f, i, out);
                out += k < int(sizeof saved_flags) && saved_flags[k] ? "\t1\n" : "\t0\n";
            }
        }
    }
    return env->NewStringUTF(out.c_str());
}

// The sizes Internals sums up: the State in RAM and the largest save.
TAMA_JNI(jint, stateBytes)(JNIEnv*, jobject) { return jint(sizeof(tama::State)); }
TAMA_JNI(jint, saveBytes)(JNIEnv*, jobject) { return jint(tama::SAVE_BYTES); }

// Experiments (the core's runtime switches, kept with the pet; the main core has none)
TAMA_JNI(jint, experimentCount)(JNIEnv*, jobject) {
    GUARD;
    return tama_host_experiment_count();
}

TAMA_JNI(jint, experimentId)(JNIEnv*, jobject, jint i) {
    GUARD;
    return tama_host_experiment_id(i);
}

TAMA_JNI(jboolean, experimentOn)(JNIEnv*, jobject, jint id) {
    GUARD;
    return tama_host_experiment_on(id) != 0;
}

TAMA_JNI(void, experimentSet)(JNIEnv*, jobject, jint id, jboolean on) {
    GUARD;
    tama_host_experiment_set(id, on ? 1 : 0);
}
