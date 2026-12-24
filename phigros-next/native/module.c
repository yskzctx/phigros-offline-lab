/* Phigros 4.1.0 (161) backend native hook engine.
 *
 * Unified phone (arm64) + emulator (x86_64/houdini translating arm64) path:
 * - Loaded only after libil2cpp.so is mapped (never at process start).
 * - Verifies all 9 audited 4.1.0 prologues before writing a single byte.
 * - Uses a single shared executable trampoline page and rolls back cleanly on any error.
 * - Zero allocations, zero locks, relaxed atomic fast-path check on every judgment.
 * - Autoplay schedules real finger-down events: it only decides WHEN the touch
 *   lands, and the game's own Judge then computes Perfect/Good/Bad from the real
 *   level clock. No clock rewrite, no forced judgement, no synthesised score.
 * - Does not patch the game APK.
 */
#define _GNU_SOURCE
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <link.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>
#include "version_spec.h"
#include "policy.h"

#define LOG(...)  __android_log_print(ANDROID_LOG_INFO, "PhigrosNext", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "PhigrosNext", __VA_ARGS__)

/* The build being hooked selects the offset table in version_spec.h; every
 * heap read below resolves through g_ver so a new game build is one table. */
static const VersionSpec *g_ver;

#define SC_COMBO         (g_ver->sc_combo)
#define SC_IS_AP         (g_ver->sc_is_ap)
#define SC_IS_FC         (g_ver->sc_is_fc)
#define SC_MAX_COMBO     (g_ver->sc_max_combo)
#define SC_PERFECT       (g_ver->sc_perfect)
#define SC_GOOD          (g_ver->sc_good)
#define SC_BAD           (g_ver->sc_bad)
#define SC_MISS          (g_ver->sc_miss)
#define SC_EARLY         (g_ver->sc_early)
#define SC_LATE          (g_ver->sc_late)

#define RES_INT_SCORE    (g_ver->res_score)
#define RES_PERCENT      (g_ver->res_percent)
#define RES_PERFECT      (g_ver->res_perfect)
#define RES_GOOD         (g_ver->res_good)
#define RES_BAD          (g_ver->res_bad)
#define RES_MISS         (g_ver->res_miss)
#define RES_EARLY        (g_ver->res_early)
#define RES_LATE         (g_ver->res_late)
#define RES_MAX_COMBO    (g_ver->res_max_combo)

typedef int (*HookFn)(void *, void *, void **);
typedef int (*UnhookFn)(void *);
typedef void (*LibLoaded)(const char *, void *);
typedef struct { uint32_t version; HookFn hook; UnhookFn unhook; } NativeAPI;
typedef struct { float x, y, z; } Vec3;
typedef void (*JudgeFn)(void *, float, float, Vec3, bool, const void *);
typedef void (*MissFn)(void *, float, const void *);
typedef void (*BadFn)(void *, float, float, const void *);
typedef void *(*ResultFn)(void *, const void *);

static HookFn hook_fn;
static UnhookFn unhook_fn;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

static atomic_int ready;
static atomic_int guard_kind;
static atomic_int guard_floor;
static atomic_uint guard_rng = 0x51a7c3d9u;
static atomic_int rewritten;

static inline uint32_t next_guard_roll(void) {
    uint32_t x = atomic_fetch_add_explicit(&guard_rng, 0x9e3779b9u, memory_order_relaxed);
    x ^= x >> 16;
    x *= 0x7feb352du;
    x ^= x >> 15;
    x *= 0x846ca68bu;
    x ^= x >> 16;
    return x % 10000u;
}

static atomic_bool force_on;
static atomic_int force_score, force_accuracy, force_perfect, force_good, force_bad, force_miss, force_combo;
static atomic_bool force_early_on;
static atomic_int force_early, force_late, symbol_kind;

static JudgeFn good_original;
static MissFn miss_original;
static BadFn bad_original;
static ResultFn result_original;

/* Track installed patches so rollback or explicit disarm can restore them cleanly. */
#define OWN_HOOK_COUNT 27
static bool own_installed;
static uintptr_t il2cpp_base;
static uint8_t *tramp_pool;
static size_t tramp_pool_size;
static unsigned char own_saved[OWN_HOOK_COUNT][16];
static unsigned long own_rvas[OWN_HOOK_COUNT];
static int own_done_count;

static void *lsp_installed[OWN_HOOK_COUNT];
static int lsp_installed_count;

static inline int *i32_at(void *obj, size_t off) { return (int *) ((char *) obj + off); }
static inline float *f32_at(void *obj, size_t off) { return (float *) ((char *) obj + off); }
static inline uint8_t *u8_at(void *obj, size_t off) { return (uint8_t *) obj + off; }

#include "skin_engine.h"
#include "chapter_engine.h"
#include "autoplay_engine.h"

typedef struct {
    int combo;
    int max_combo;
    uint8_t is_ap;
    uint8_t is_fc;
    int early;
    int late;
} ScoreSnap;

static inline ScoreSnap snapshot_score(void *score) {
    ScoreSnap s;
    s.combo = *i32_at(score, SC_COMBO);
    s.max_combo = *i32_at(score, SC_MAX_COMBO);
    s.is_ap = *u8_at(score, SC_IS_AP);
    s.is_fc = *u8_at(score, SC_IS_FC);
    s.early = *i32_at(score, SC_EARLY);
    s.late  = *i32_at(score, SC_LATE);
    return s;
}

static inline void maybe_promote(void *score, int incoming, int kind, const ScoreSnap *prev) {
    int floor = atomic_load_explicit(&guard_floor, memory_order_relaxed);
    /* Note count of the level: the score floor is an absolute final score and
     * can only be evaluated against the real Phigros formula when N is known. */
    void *level = *(void **) ((char *) score + 0x30);
    int total_notes = level ? *i32_at(level, 0x2c) : 0;
    if (total_notes < 0) total_notes = 0;
    if (apply_score_promotion_ex(
            kind, floor, total_notes, incoming,
            i32_at(score, SC_PERFECT), i32_at(score, SC_GOOD),
            i32_at(score, SC_BAD), i32_at(score, SC_MISS),
            i32_at(score, SC_COMBO), i32_at(score, SC_MAX_COMBO),
            u8_at(score, SC_IS_AP), u8_at(score, SC_IS_FC),
            i32_at(score, SC_EARLY), i32_at(score, SC_LATE),
            prev->combo, prev->max_combo, prev->is_ap, prev->is_fc,
            prev->early, prev->late,
            next_guard_roll())) {
        atomic_fetch_add_explicit(&rewritten, 1, memory_order_relaxed);
    }
}

static void good_hook(void *score, float code, float time, Vec3 position, bool hold, const void *method) {
    if (score && il2cpp_base && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
        skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) score + 0x28), false);
    }
    int kind = atomic_load_explicit(&guard_kind, memory_order_relaxed);
    if (__builtin_expect(kind == 0 || !score, 1)) {
        /* Protection off: the Good stays exactly as the player hit it. */
        good_original(score, code, time, position, hold, method);
        return;
    }
    ScoreSnap prev = snapshot_score(score);
    good_original(score, code, time, position, hold, method);
    /* AP promotes every Good to Perfect; the score floor promotes a Good to
     * Perfect only while the run still needs more Perfect notes to reach the
     * floor; FC leaves the Good alone (the real hand-feel is preserved). */
    maybe_promote(score, 1, kind, &prev);
}

static void bad_hook(void *score, float code, float delay, const void *method) {
    int kind = atomic_load_explicit(&guard_kind, memory_order_relaxed);
    if (__builtin_expect(kind == 0 || !score, 1)) {
        bad_original(score, code, delay, method);
        return;
    }
    ScoreSnap prev = snapshot_score(score);
    bad_original(score, code, delay, method);
    maybe_promote(score, 2, kind, &prev);
}

static void miss_hook(void *score, float code, const void *method) {
    int kind = atomic_load_explicit(&guard_kind, memory_order_relaxed);
    if (__builtin_expect(kind == 0 || !score, 1)) {
        miss_original(score, code, method);
        return;
    }
    ScoreSnap prev = snapshot_score(score);
    miss_original(score, code, method);
    maybe_promote(score, 3, kind, &prev);
}

static void apply_forced(void *out) {
    if (!g_ver) return;
    if (__builtin_expect(!out || !atomic_load_explicit(&force_on, memory_order_relaxed), 1)) return;
    *i32_at(out, RES_INT_SCORE) = atomic_load_explicit(&force_score, memory_order_relaxed);
    *f32_at(out, RES_PERCENT) = (float) atomic_load_explicit(&force_accuracy, memory_order_relaxed) / 100.f;
    int perfect = atomic_load_explicit(&force_perfect, memory_order_relaxed);
    int good    = atomic_load_explicit(&force_good, memory_order_relaxed);
    int bad     = atomic_load_explicit(&force_bad, memory_order_relaxed);
    int miss    = atomic_load_explicit(&force_miss, memory_order_relaxed);
    force_symbol(atomic_load_explicit(&symbol_kind, memory_order_relaxed), &perfect, &good, &bad, &miss);
    *i32_at(out, RES_PERFECT)   = perfect;
    *i32_at(out, RES_GOOD)      = good;
    *i32_at(out, RES_BAD)       = bad;
    *i32_at(out, RES_MISS)      = miss;
    *i32_at(out, RES_MAX_COMBO) = atomic_load_explicit(&force_combo, memory_order_relaxed);
    if (atomic_load_explicit(&force_early_on, memory_order_relaxed)) {
        *i32_at(out, RES_EARLY) = atomic_load_explicit(&force_early, memory_order_relaxed);
        *i32_at(out, RES_LATE)  = atomic_load_explicit(&force_late, memory_order_relaxed);
    }
}

static void *result_hook(void *score, const void *method) {
    void *out = result_original(score, method);
    apply_forced(out);
    return out;
}

static bool prologues_match(uintptr_t base) {
    if (!g_ver) {
        LOGE("no version spec selected; refusing to verify prologues");
        return false;
    }
    for (int i = 0; i < g_ver->hook_count; i++) {
        const unsigned char *at = (const unsigned char *) (base + g_ver->hooks[i].rva);
        if (memcmp(at, g_ver->hooks[i].prefix, 16) != 0) {
            LOGE("prologue mismatch %s", g_ver->hooks[i].name);
            return false;
        }
    }
    if (memcmp((const unsigned char *) (base + g_ver->bad_rva), g_ver->bad_prefix, 16) != 0) {
        LOGE("prologue mismatch bad");
        return false;
    }
    return true;
}

/* Locate libil2cpp.so base on both extracted (.so on disk) and unextracted (base.apk!/lib/...)
 * Android installs, as well as x86_64/houdini emulators. */
static uintptr_t find_il2cpp_base(void) {
    void *handle = dlopen("libil2cpp.so", RTLD_NOW | RTLD_NOLOAD);
    if (handle) {
        void *sym = dlsym(handle, "il2cpp_domain_get");
        Dl_info info;
        uintptr_t base = 0;
        if (sym && dladdr(sym, &info) && info.dli_fbase) {
            base = (uintptr_t) info.dli_fbase;
        }
        dlclose(handle);
        if (base) return base;
    }
    FILE *file = fopen("/proc/self/maps", "r");
    if (!file) return 0;
    char line[768];
    uintptr_t base = 0;
    while (fgets(line, sizeof line, file)) {
        unsigned long start = 0, offset = 1;
        if (!strstr(line, "libil2cpp.so")) continue;
        if (sscanf(line, "%lx-%*lx %*s %lx", &start, &offset) == 2 && offset == 0) {
            base = (uintptr_t) start;
            break;
        }
    }
    fclose(file);
    return base;
}

static void emit_absolute(uint32_t **cursor, unsigned reg, uintptr_t address, bool branch) {
    *(*cursor)++ = 0x58000040u | reg;                                /* LDR X<reg>, #8 */
    *(*cursor)++ = branch ? (0xd61f0000u | (reg << 5)) : 0x14000003u;/* BR X<reg> | B #12 */
    memcpy(*cursor, &address, 8);
    *cursor += 2;
}

/* Build trampoline into `slot` (max 128 bytes) and patch 16-byte entry at base+rva. */
static int patch_one_into(uintptr_t base, unsigned long rva, const unsigned char *prefix,
                          unsigned mask, uint32_t *slot, void **original) {
    unsigned char *target = (unsigned char *) (base + rva);
    if (memcmp(target, prefix, 16) != 0) return -1;
    uint32_t *out = slot;
    for (int i = 0; i < 4; i++) {
        uint32_t instruction;
        memcpy(&instruction, target + i * 4, 4);
        if ((instruction & 0x9f000000u) == 0x90000000u) {
            /* Relocate ADRP Xd, #imm */
            int64_t immediate = ((instruction >> 29) & 3) | (((instruction >> 5) & 0x7ffff) << 2);
            if (immediate & (1 << 20)) immediate -= 1 << 21;
            uintptr_t value = ((uintptr_t) (target + i * 4) & ~(uintptr_t) 4095) + (uintptr_t) immediate * 4096;
            emit_absolute(&out, instruction & 31u, value, false);
        } else if (mask & (1u << i)) {
            return -3;
        } else {
            *out++ = instruction;
        }
    }
    emit_absolute(&out, 17, (uintptr_t) (target + 16), true);
    __builtin___clear_cache((char *) slot, (char *) out);
    *original = (void *) slot;
    return 0;
}

static int write_jump(unsigned char *target, void *replacement) {
    long page = sysconf(_SC_PAGESIZE);
    uintptr_t first = (uintptr_t) target & ~((uintptr_t) page - 1);
    size_t length = (((uintptr_t) target + 16 - first + (uintptr_t) page - 1) & ~((uintptr_t) page - 1));
    if (mprotect((void *) first, length, PROT_READ | PROT_WRITE | PROT_EXEC) != 0) return -5;
    uint32_t jump[4];
    uint32_t *cursor = jump;
    emit_absolute(&cursor, 17, (uintptr_t) replacement, true);
    memcpy(target, jump, 16);
    __builtin___clear_cache((char *) target, (char *) target + 16);
    mprotect((void *) first, length, PROT_READ | PROT_EXEC);
    return 0;
}

static void restore_bytes(unsigned char *target, const unsigned char *saved) {
    long page = sysconf(_SC_PAGESIZE);
    uintptr_t first = (uintptr_t) target & ~((uintptr_t) page - 1);
    size_t length = (((uintptr_t) target + 16 - first + (uintptr_t) page - 1) & ~((uintptr_t) page - 1));
    if (mprotect((void *) first, length, PROT_READ | PROT_WRITE | PROT_EXEC) == 0) {
        memcpy(target, saved, 16);
        __builtin___clear_cache((char *) target, (char *) target + 16);
        mprotect((void *) first, length, PROT_READ | PROT_EXEC);
    }
}

static void rollback_own(void) {
    if (il2cpp_base) {
        for (int i = own_done_count - 1; i >= 0; i--) {
            restore_bytes((unsigned char *) (il2cpp_base + own_rvas[i]), own_saved[i]);
        }
    }
    own_done_count = 0;
    own_installed = false;
    atomic_store_explicit(&ready, 0, memory_order_release);
}

/* Returns: 0 installed, 1 image not ready yet, negative patch failed. */
static int install_own(void) {
    if (atomic_load_explicit(&ready, memory_order_acquire)) return 0;
    uintptr_t base = find_il2cpp_base();
    if (!base || !prologues_match(base)) return 1;

    long page = sysconf(_SC_PAGESIZE);
    size_t pool_bytes = (size_t) page * 2;
    if (!tramp_pool) {
        tramp_pool = mmap(NULL, pool_bytes, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (tramp_pool == MAP_FAILED) {
            tramp_pool = NULL;
            return -2;
        }
        tramp_pool_size = pool_bytes;
    } else if (mprotect(tramp_pool, tramp_pool_size, PROT_READ | PROT_WRITE) != 0) {
        return -4;
    }

    struct { unsigned long rva; const unsigned char *prefix; unsigned mask; void *hook; void **original; } specs[OWN_HOOK_COUNT] = {
        {g_ver->hooks[g_ver->idx_good].rva,    g_ver->hooks[g_ver->idx_good].prefix,    g_ver->hooks[g_ver->idx_good].relocate_mask,    (void *) good_hook,               (void **) &good_original},
        {g_ver->hooks[g_ver->idx_miss].rva,    g_ver->hooks[g_ver->idx_miss].prefix,    g_ver->hooks[g_ver->idx_miss].relocate_mask,    (void *) miss_hook,               (void **) &miss_original},
        {g_ver->hooks[g_ver->idx_result].rva,  g_ver->hooks[g_ver->idx_result].prefix,  g_ver->hooks[g_ver->idx_result].relocate_mask,  (void *) result_hook,             (void **) &result_original},
        {g_ver->bad_rva,                    g_ver->bad_prefix,                    g_ver->relocate_bad,                                    (void *) bad_hook,                (void **) &bad_original},
        {g_ver->hooks[0].rva,            g_ver->hooks[0].prefix,            g_ver->hooks[0].relocate_mask,            (void *) click_judge_hook,        (void **) &click_judge_original},
        {g_ver->hooks[1].rva,            g_ver->hooks[1].prefix,            g_ver->hooks[1].relocate_mask,            (void *) drag_judge_hook,         (void **) &drag_judge_original},
        {g_ver->hooks[2].rva,            g_ver->hooks[2].prefix,            g_ver->hooks[2].relocate_mask,            (void *) flick_judge_hook,        (void **) &flick_judge_original},
        {g_ver->hooks[3].rva,            g_ver->hooks[3].prefix,            g_ver->hooks[3].relocate_mask,            (void *) hold_judge_hook,         (void **) &hold_judge_original},
        {g_ver->hooks[g_ver->idx_perfect].rva, g_ver->hooks[g_ver->idx_perfect].prefix, g_ver->hooks[g_ver->idx_perfect].relocate_mask, (void *) perfect_hook,            (void **) &perfect_original},
        {SKIN_RVA_SE_PLAYHIT,        se_playhit_prefix,             0,                                    (void *) se_playhit_hook,         (void **) &se_playhit_original},
        {SKIN_RVA_SE_PLAYUNITYFX,    se_playunityfx_prefix,         4,                                    (void *) se_playunityfx_hook,     (void **) &se_playunityfx_original},
        {SKIN_RVA_DT_UPDATE,         dt_update_prefix,              8,                                    (void *) dt_update_hook,          (void **) &dt_update_original},
        {SKIN_RVA_JLC_START,         jlc_start_prefix,              8,                                    (void *) jlc_start_hook,          (void **) &jlc_start_original},
        {SKIN_RVA_SR_SET_SPRITE,     sr_set_sprite_prefix,          4,                                    (void *) sr_set_sprite_hook,      (void **) &sr_set_sprite_original},
        {SKIN_RVA_SR_SET_COLOR,      sr_set_color_prefix,           8,                                    (void *) sr_set_color_hook,       (void **) &sr_set_color_original},
        {SKIN_RVA_SR_SET_COLOR_INJ,  sr_set_color_inj_prefix,       4,                                    (void *) sr_set_color_inj_hook,   (void **) &sr_set_color_inj_original},
        {CH_RVA_GAMEINFO_AWAKE,      ch_gi_awake_prefix,            0,                                    (void *) ch_gi_awake_hook,        (void **) &ch_gi_awake_original},
        {CH_RVA_CHSEL_START,         ch_chsel_start_prefix,         0,                                    (void *) ch_chsel_start_hook,     (void **) &ch_chsel_start_original},
        {CH_RVA_SONGSITEM_GETLSI,    ch_getlsi_prefix,              0,                                    (void *) ch_getlsi_hook,          (void **) &ch_getlsi_original},
        {CH_RVA_IMG_SET_CODE,        ch_img_setcode_prefix,         0,                                    (void *) ch_img_setcode_hook,     (void **) &ch_img_setcode_original},
        {CH_RVA_IMGLOW_SET_CODE,     ch_imglow_setcode_prefix,      8,                                    (void *) ch_imglow_setcode_hook,  (void **) &ch_imglow_setcode_original},
        {CH_RVA_IMGLOW_SET_LOWRES,   ch_imglow_setlowres_prefix,    8,                                    (void *) ch_imglow_setlowres_hook,(void **) &ch_imglow_setlowres_original},
        {CH_RVA_IMGLOW_SET_TRANS,    ch_imglow_settrans_prefix,     0,                                    (void *) ch_imglow_settrans_hook, (void **) &ch_imglow_settrans_original},
        {CH_RVA_IMG_LOAD_MOVENEXT,   ch_img_load_movenext_prefix,   8,                                    (void *) ch_img_load_movenext_hook,(void **) &ch_img_load_movenext_original},
        {CH_RVA_AUDIO_SET_CLIP,      ch_audio_setclip_prefix,       4,                                    (void *) ch_audio_setclip_hook,   (void **) &ch_audio_setclip_original},
        {CH_RVA_AUDIO_UPDATE,        ch_audio_update_prefix,        0,                                    (void *) ch_audio_update_hook,    (void **) &ch_audio_update_original},
        {CH_RVA_TEXTASSET_GET_TEXT,  ch_textasset_gettext_prefix,   4,                                    (void *) ch_textasset_gettext_hook,(void **) &ch_textasset_gettext_original},
    };

    /* Skin / custom-chapter engines own a separate RVA table; when the selected
     * build has not recovered them yet, drop those slots instead of patching a
     * wrong address. */
    if (!g_ver->ext_engines) {
        for (int i = 9; i < OWN_HOOK_COUNT; i++) specs[i].rva = 0;
    }

    /* Step 1: Build all trampolines in the single RW pool page before touching libil2cpp. */
    void *tramps[OWN_HOOK_COUNT] = {0};
    for (int i = 0; i < OWN_HOOK_COUNT; i++) {
        if (!specs[i].rva) continue;
        uint32_t *slot = (uint32_t *) (tramp_pool + (size_t) i * 128);
        int rc = patch_one_into(base, specs[i].rva, specs[i].prefix, specs[i].mask, slot, &tramps[i]);
        if (rc != 0) {
            LOGE("trampoline build failed idx=%d rc=%d", i, rc);
            return rc;
        }
        *specs[i].original = tramps[i];
    }
    if (mprotect(tramp_pool, tramp_pool_size, PROT_READ | PROT_EXEC) != 0) {
        LOGE("trampoline mprotect RX failed errno=%d", errno);
        return -4;
    }

    /* Step 2: Patch all 4 targets; roll back completely on any failure. */
    il2cpp_base = base;
    own_done_count = 0;
    for (int i = 0; i < OWN_HOOK_COUNT; i++) {
        if (!specs[i].rva) continue;
        unsigned char *target = (unsigned char *) (base + specs[i].rva);
        memcpy(own_saved[i], target, 16);
        own_rvas[i] = specs[i].rva;
        int rc = write_jump(target, specs[i].hook);
        if (rc != 0) {
            rollback_own();
            LOGE("jump patch failed idx=%d rc=%d errno=%d", i, rc, errno);
            return rc;
        }
        own_done_count++;
    }
    own_installed = true;
    atomic_store_explicit(&ready, 1, memory_order_release);
    LOG("own hooks installed base=%lx", (unsigned long) base);
    return 0;
}

static bool place_lsp(uintptr_t base, unsigned long rva, const char *name, void *replacement, void **original) {
    void *target = (void *) (base + rva);
    if (hook_fn(target, replacement, original) != 0) {
        LOGE("lsp hook failed %s", name);
        return false;
    }
    lsp_installed[lsp_installed_count++] = target;
    return true;
}

static void rollback_lsp(void) {
    while (lsp_installed_count > 0 && unhook_fn) {
        unhook_fn(lsp_installed[--lsp_installed_count]);
    }
    atomic_store_explicit(&ready, 0, memory_order_release);
}

static bool attach_lsp(void *handle) {
    if (atomic_load_explicit(&ready, memory_order_acquire) || !hook_fn) return atomic_load_explicit(&ready, memory_order_acquire) != 0;
    if (!g_ver) return false;
    void *symbol = dlsym(handle, "il2cpp_domain_get");
    Dl_info info;
    if (!symbol || !dladdr(symbol, &info) || !info.dli_fbase) return false;
    uintptr_t base = (uintptr_t) info.dli_fbase;
    if (!prologues_match(base)) return false;
    if (!place_lsp(base, g_ver->hooks[g_ver->idx_good].rva, "good", (void *) good_hook, (void **) &good_original)) return false;
    if (!place_lsp(base, g_ver->hooks[g_ver->idx_miss].rva, "miss", (void *) miss_hook, (void **) &miss_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->hooks[g_ver->idx_result].rva, "result", (void *) result_hook, (void **) &result_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->bad_rva, "bad", (void *) bad_hook, (void **) &bad_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->hooks[0].rva, "click", (void *) click_judge_hook, (void **) &click_judge_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->hooks[1].rva, "drag", (void *) drag_judge_hook, (void **) &drag_judge_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->hooks[2].rva, "flick", (void *) flick_judge_hook, (void **) &flick_judge_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->hooks[3].rva, "hold", (void *) hold_judge_hook, (void **) &hold_judge_original)) { rollback_lsp(); return false; }
    if (!place_lsp(base, g_ver->hooks[g_ver->idx_perfect].rva, "perfect", (void *) perfect_hook, (void **) &perfect_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_SE_PLAYHIT, "se_playhit", (void *) se_playhit_hook, (void **) &se_playhit_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_SE_PLAYUNITYFX, "se_playunityfx", (void *) se_playunityfx_hook, (void **) &se_playunityfx_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_DT_UPDATE, "dt_update", (void *) dt_update_hook, (void **) &dt_update_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_JLC_START, "jlc_start", (void *) jlc_start_hook, (void **) &jlc_start_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_SR_SET_SPRITE, "sr_set_sprite", (void *) sr_set_sprite_hook, (void **) &sr_set_sprite_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_SR_SET_COLOR, "sr_set_color", (void *) sr_set_color_hook, (void **) &sr_set_color_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, SKIN_RVA_SR_SET_COLOR_INJ, "sr_set_color_inj", (void *) sr_set_color_inj_hook, (void **) &sr_set_color_inj_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_GAMEINFO_AWAKE, "gi_awake", (void *) ch_gi_awake_hook, (void **) &ch_gi_awake_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_CHSEL_START, "chsel_start", (void *) ch_chsel_start_hook, (void **) &ch_chsel_start_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_SONGSITEM_GETLSI, "get_lsi", (void *) ch_getlsi_hook, (void **) &ch_getlsi_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_IMG_SET_CODE, "img_setcode", (void *) ch_img_setcode_hook, (void **) &ch_img_setcode_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_IMGLOW_SET_CODE, "imglow_setcode", (void *) ch_imglow_setcode_hook, (void **) &ch_imglow_setcode_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_IMGLOW_SET_LOWRES, "imglow_setlowres", (void *) ch_imglow_setlowres_hook, (void **) &ch_imglow_setlowres_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_IMGLOW_SET_TRANS, "imglow_settrans", (void *) ch_imglow_settrans_hook, (void **) &ch_imglow_settrans_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_IMG_LOAD_MOVENEXT, "img_load_movenext", (void *) ch_img_load_movenext_hook, (void **) &ch_img_load_movenext_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_AUDIO_SET_CLIP, "audio_setclip", (void *) ch_audio_setclip_hook, (void **) &ch_audio_setclip_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_AUDIO_UPDATE, "audio_update", (void *) ch_audio_update_hook, (void **) &ch_audio_update_original)) { rollback_lsp(); return false; }
    if (g_ver->ext_engines && !place_lsp(base, CH_RVA_TEXTASSET_GET_TEXT, "ta_gettext", (void *) ch_textasset_gettext_hook, (void **) &ch_textasset_gettext_original)) { rollback_lsp(); return false; }
    il2cpp_base = base;
    atomic_store_explicit(&ready, 1, memory_order_release);
    LOG("4.1.0 lsp hooks installed base=%lx", (unsigned long) base);
    return true;
}

static void on_library(const char *name, void *handle) {
    if (!name || !handle) return;
    const char *leaf = strrchr(name, '/');
    leaf = leaf ? leaf + 1 : name;
    if (strcmp(leaf, "libil2cpp.so") != 0) return;
    pthread_mutex_lock(&lock);
    attach_lsp(handle);
    pthread_mutex_unlock(&lock);
}

__attribute__((visibility("default"), used)) LibLoaded native_init(const NativeAPI *api) {
    LOG("native_init");
    if (!api || api->version < 1 || api->version > 2 || !api->hook || !api->unhook) return NULL;
    hook_fn = api->hook;
    unhook_fn = api->unhook;
    void *existing = dlopen("libil2cpp.so", RTLD_NOW | RTLD_NOLOAD);
    if (existing) { on_library("libil2cpp.so", existing); dlclose(existing); }
    return on_library;
}

/* ---- JNI exports ---- */

JNIEXPORT void JNICALL Java_com_phigros_next_Native_configureNative(JNIEnv *env, jclass type, jint kind, jint floor) {
    (void) env; (void) type;
    if (kind < 0 || kind > 3 || floor < 0 || floor > 1000000) return;
    atomic_store_explicit(&guard_floor, floor, memory_order_relaxed);
    atomic_store_explicit(&guard_kind, kind, memory_order_release);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_configureAutoplayNative(
        JNIEnv *env, jclass type, jboolean on, jint mode, jint targetScore, jint targetAcc, jboolean blockTouch) {
    (void) env; (void) type;
    if (mode < 0 || mode > 2) mode = 0;
    if (targetScore < 0) targetScore = 0;
    if (targetScore > 1000000) targetScore = 1000000;
    if (targetAcc < 0) targetAcc = 0;
    if (targetAcc > 10000) targetAcc = 10000;
    atomic_store_explicit(&auto_mode, mode, memory_order_relaxed);
    atomic_store_explicit(&auto_target_score, targetScore, memory_order_relaxed);
    atomic_store_explicit(&auto_target_acc, targetAcc, memory_order_relaxed);
    atomic_store_explicit(&auto_block_touch, blockTouch == JNI_TRUE, memory_order_relaxed);
    atomic_store_explicit(&auto_enabled, on == JNI_TRUE, memory_order_release);
}

JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_configureForcedNative(JNIEnv *env, jclass type,
        jboolean on, jint score, jint accuracy, jint perfect, jint good, jint bad, jint miss, jint combo,
        jboolean early_on, jint early, jint late, jint symbol) {
    (void) env; (void) type;
    if (score < 0 || score > 99999999 || accuracy < 0 || accuracy > 10000) return JNI_FALSE;
    if (perfect < 0 || good < 0 || bad < 0 || miss < 0 || combo < 0) return JNI_FALSE;
    if (perfect > 999999 || good > 999999 || bad > 999999 || miss > 999999 || combo > 999999) return JNI_FALSE;
    if (early < 0 || late < 0 || early > 999999 || late > 999999 || symbol < 0 || symbol > 2) return JNI_FALSE;
    atomic_store_explicit(&force_score, score, memory_order_relaxed);
    atomic_store_explicit(&force_accuracy, accuracy, memory_order_relaxed);
    atomic_store_explicit(&force_perfect, perfect, memory_order_relaxed);
    atomic_store_explicit(&force_good, good, memory_order_relaxed);
    atomic_store_explicit(&force_bad, bad, memory_order_relaxed);
    atomic_store_explicit(&force_miss, miss, memory_order_relaxed);
    atomic_store_explicit(&force_combo, combo, memory_order_relaxed);
    atomic_store_explicit(&force_early, early, memory_order_relaxed);
    atomic_store_explicit(&force_late, late, memory_order_relaxed);
    atomic_store_explicit(&symbol_kind, symbol, memory_order_relaxed);
    atomic_store_explicit(&force_early_on, early_on == JNI_TRUE, memory_order_relaxed);
    atomic_store_explicit(&force_on, on == JNI_TRUE, memory_order_release);
    return JNI_TRUE;
}

/* Select the offset table for the installed game build. Called before any hook
 * install attempt; a build without a spec keeps the module inert (prologue
 * verification would fail anyway, this just makes the refusal explicit). */
JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_setVersionNative(JNIEnv *env, jclass type, jint code) {
    (void) env; (void) type;
    const VersionSpec *spec = version_spec_for((int) code);
    pthread_mutex_lock(&lock);
    g_ver = spec;
    pthread_mutex_unlock(&lock);
    if (spec) {
        LOG("version spec %d -> %s", (int) code, spec->label);
    } else {
        LOGE("no version spec for build %d; hooks stay disabled", (int) code);
    }
    return spec ? JNI_TRUE : JNI_FALSE;
}

/* Game builds this library can hook, so the Java gate can name them. */
JNIEXPORT jintArray JNICALL Java_com_phigros_next_Native_supportedVersionsNative(JNIEnv *env, jclass type) {
    (void) type;
    jint codes[VERSION_SPEC_COUNT];
    for (int i = 0; i < VERSION_SPEC_COUNT; i++) codes[i] = (jint) version_specs[i].version_code;
    jintArray out = (*env)->NewIntArray(env, VERSION_SPEC_COUNT);
    if (out) (*env)->SetIntArrayRegion(env, out, 0, VERSION_SPEC_COUNT, codes);
    return out;
}

JNIEXPORT jintArray JNICALL Java_com_phigros_next_Native_statusNative(JNIEnv *env, jclass type) {
    (void) type;
    jint values[3] = {
        atomic_load_explicit(&ready, memory_order_acquire),
        atomic_load_explicit(&guard_kind, memory_order_relaxed),
        atomic_load_explicit(&rewritten, memory_order_relaxed)
    };
    jintArray out = (*env)->NewIntArray(env, 3);
    if (out) (*env)->SetIntArrayRegion(env, out, 0, 3, values);
    return out;
}

JNIEXPORT jint JNICALL Java_com_phigros_next_Native_installOwnNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    pthread_mutex_lock(&lock);
    int result = install_own();
    pthread_mutex_unlock(&lock);
    return result;
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_unhookAllNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    pthread_mutex_lock(&lock);
    atomic_store_explicit(&guard_kind, 0, memory_order_release);
    atomic_store_explicit(&force_on, false, memory_order_release);
    if (own_installed) rollback_own();
    if (lsp_installed_count > 0) rollback_lsp();
    pthread_mutex_unlock(&lock);
    LOG("hooks disarmed");
}

JNIEXPORT jlong JNICALL Java_com_phigros_next_Native_baseAddressNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    pthread_mutex_lock(&lock);
    uintptr_t base = il2cpp_base ? il2cpp_base : find_il2cpp_base();
    pthread_mutex_unlock(&lock);
    return (jlong) base;
}

JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_probePrologueNative(
        JNIEnv *env, jclass type, jlong rva, jbyteArray expected) {
    (void) type;
    if (rva <= 0 || !expected) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, expected);
    if (len < 4 || len > 64) return JNI_FALSE;
    uintptr_t base = il2cpp_base ? il2cpp_base : find_il2cpp_base();
    if (!base) return JNI_FALSE;
    jbyte buf[64];
    (*env)->GetByteArrayRegion(env, expected, 0, len, buf);
    return memcmp((const void *) (base + (uintptr_t) rva), buf, (size_t) len) == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_uploadSkinSlotNative(
        JNIEnv *env, jclass type, jint slot, jbyteArray rgba, jint w, jint h, jint rawW, jint sampleSize) {
    (void) type;
    if (slot < 0 || slot >= SKIN_SLOT_COUNT || !rgba || w <= 0 || h <= 0) return;
    jsize len = (*env)->GetArrayLength(env, rgba);
    if (len < w * h * 4) return;
    uint8_t *copy = (uint8_t *) malloc((size_t) w * (size_t) h * 4);
    if (!copy) return;
    (*env)->GetByteArrayRegion(env, rgba, 0, w * h * 4, (jbyte *) copy);

    pthread_mutex_lock(&skin_lock);
    if (skin_slots[slot].rgba) free(skin_slots[slot].rgba);
    skin_slots[slot].rgba = copy;
    skin_slots[slot].w = w;
    skin_slots[slot].h = h;
    skin_slots[slot].raw_w = rawW > 0 ? rawW : w;
    skin_slots[slot].sample_size = sampleSize > 0 ? sampleSize : 1;
    pthread_mutex_unlock(&skin_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_commitSkinNative(
        JNIEnv *env, jclass type, jint fxCols, jint fxRows, jint holdTail, jint holdHead,
        jint holdTailMh, jint holdHeadMh, jfloat hitFxScale, jint perfColor, jint goodColor) {
    (void) env; (void) type;
    pthread_mutex_lock(&skin_lock);
    skin_fx_cols = fxCols > 0 ? fxCols : 5;
    skin_fx_rows = fxRows > 0 ? fxRows : 6;
    skin_hold_tail = holdTail >= 0 ? holdTail : 50;
    skin_hold_head = holdHead >= 0 ? holdHead : 50;
    skin_hold_tail_mh = holdTailMh >= 0 ? holdTailMh : skin_hold_tail;
    skin_hold_head_mh = holdHeadMh >= 0 ? holdHeadMh : skin_hold_head;
    skin_hitfx_scale = (hitFxScale >= 0.2f && hitFxScale <= 3.0f) ? (float) hitFxScale : 1.0f;
    skin_perf_color = perfColor;
    skin_good_color = goodColor;
    atomic_store_explicit(&skin_visual_active, true, memory_order_release);
    atomic_fetch_add_explicit(&skin_pending_gen, 1, memory_order_acq_rel);
    pthread_mutex_unlock(&skin_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_setSkinAudioActiveNative(
        JNIEnv *env, jclass type, jboolean active) {
    (void) type;
    if (active == JNI_TRUE && !g_skin_host_cls) {
        jclass local = (*env)->FindClass(env, "com/phigros/next/InGameSkinHost");
        if (local) {
            g_skin_host_cls = (jclass) (*env)->NewGlobalRef(env, local);
            g_play_hit_mid = (*env)->GetStaticMethodID(env, g_skin_host_cls, "playHitSoundFromNative", "(I)Z");
            (*env)->DeleteLocalRef(env, local);
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    atomic_store_explicit(&skin_audio_active, active == JNI_TRUE, memory_order_release);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_uploadSkinAudioNative(
        JNIEnv *env, jclass type, jint kind, jfloatArray jPcm, jint sampleRate, jint channels) {
    (void) type;
    if (!jPcm || kind < 0 || kind >= 3 || sampleRate <= 0 || channels <= 0) return;
    jsize n = (*env)->GetArrayLength(env, jPcm);
    if (n <= 0) return;
    float *copy = (float *) malloc((size_t) n * sizeof(float));
    if (!copy) return;
    (*env)->GetFloatArrayRegion(env, jPcm, 0, n, copy);

    pthread_mutex_lock(&skin_lock);
    free(skin_audio_pcm[kind].pcm);
    skin_audio_pcm[kind].pcm = copy;
    skin_audio_pcm[kind].total_samples = (int) n;
    skin_audio_pcm[kind].rate = (int) sampleRate;
    skin_audio_pcm[kind].ch = (int) channels;
    atomic_fetch_add_explicit(&skin_audio_gen, 1, memory_order_acq_rel);
    pthread_mutex_unlock(&skin_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_clearSkinAudioNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    pthread_mutex_lock(&skin_lock);
    for (int k = 0; k < 3; k++) {
        free(skin_audio_pcm[k].pcm);
        skin_audio_pcm[k].pcm = NULL;
        skin_audio_pcm[k].total_samples = 0;
        skin_audio_pcm[k].rate = 0;
        skin_audio_pcm[k].ch = 0;
    }
    atomic_store_explicit(&skin_audio_active, false, memory_order_release);
    atomic_fetch_add_explicit(&skin_audio_gen, 1, memory_order_acq_rel);
    pthread_mutex_unlock(&skin_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_clearSkinNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    pthread_mutex_lock(&skin_lock);
    for (int i = 0; i < SKIN_SLOT_COUNT; i++) {
        if (skin_slots[i].rgba) {
            free(skin_slots[i].rgba);
            skin_slots[i].rgba = NULL;
        }
        skin_slots[i].w = 0;
        skin_slots[i].h = 0;
        skin_slots[i].raw_w = 0;
        skin_slots[i].sample_size = 1;
    }
    atomic_store_explicit(&skin_visual_active, false, memory_order_release);
    atomic_fetch_add_explicit(&skin_pending_gen, 1, memory_order_acq_rel);
    pthread_mutex_unlock(&skin_lock);
}

JNIEXPORT jint JNICALL Java_com_phigros_next_Native_skinAudioModeNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    return (jint) skin_get_audio_mode();
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_configureJudgeRulesNative(
        JNIEnv *env, jclass type, jintArray jPacked) {
    (void) type;
    if (!jPacked) {
        auto_set_rules(NULL, 0);
        return;
    }
    jsize len = (*env)->GetArrayLength(env, jPacked);
    if (len <= 0) {
        auto_set_rules(NULL, 0);
        return;
    }
    jint *buf = (jint *) malloc((size_t) len * sizeof(jint));
    if (!buf) return;
    (*env)->GetIntArrayRegion(env, jPacked, 0, len, buf);
    auto_set_rules((const int *) buf, (int) len);
    free(buf);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_clearChaptersNative(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    pthread_mutex_lock(&ch_lock);
    ch_clear_data_locked();
    atomic_store_explicit(&ch_data_rev, 0, memory_order_release);
    atomic_store_explicit(&ch_repatch_pending, 0, memory_order_release);
    pthread_mutex_unlock(&ch_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_addCustomSongNative(
        JNIEnv *env, jclass type, jstring jId, jstring jSongsId, jstring jTitle,
        jstring jComposer, jstring jIllus, jobjectArray jDiffLabels, jfloatArray jDiffValues,
        jobjectArray jDiffCharters, jobjectArray jDiffPaths) {
    (void) type;
    if (!jSongsId) return;
    const char *id   = jId ? (*env)->GetStringUTFChars(env, jId, NULL) : "";
    const char *sid  = (*env)->GetStringUTFChars(env, jSongsId, NULL);
    const char *tit  = jTitle ? (*env)->GetStringUTFChars(env, jTitle, NULL) : "Custom";
    const char *comp = jComposer ? (*env)->GetStringUTFChars(env, jComposer, NULL) : "";
    const char *ill  = jIllus ? (*env)->GetStringUTFChars(env, jIllus, NULL) : "";

    int nLbl = jDiffLabels ? (int) (*env)->GetArrayLength(env, jDiffLabels) : 0;
    int nVal = jDiffValues ? (int) (*env)->GetArrayLength(env, jDiffValues) : 0;
    int nCht = jDiffCharters ? (int) (*env)->GetArrayLength(env, jDiffCharters) : 0;
    int nPth = jDiffPaths ? (int) (*env)->GetArrayLength(env, jDiffPaths) : 0;
    int cnt = nLbl;
    if (nVal < cnt) cnt = nVal;
    if (nCht < cnt) cnt = nCht;
    if (nPth < cnt) cnt = nPth;
    if (cnt < 0) cnt = 0;
    if (cnt > MAX_SONG_DIFFS) cnt = MAX_SONG_DIFFS;

    jfloat *vals = (cnt > 0 && jDiffValues) ? (*env)->GetFloatArrayElements(env, jDiffValues, NULL) : NULL;

    pthread_mutex_lock(&ch_lock);
    if (ch_song_count < MAX_CUSTOM_SONGS) {
        CustomSongRec *r = &ch_songs[ch_song_count++];
        memset(r, 0, sizeof(*r));
        r->id          = ch_strdup(id);
        r->songs_id    = ch_strdup(sid);
        r->title       = ch_strdup(tit);
        r->composer    = ch_strdup(comp);
        r->illustrator = ch_strdup(ill);
        r->diff_count  = cnt > 0 ? cnt : 1;
        if (cnt > 0) {
            for (int d = 0; d < cnt; d++) {
                jstring jl = (jstring) (*env)->GetObjectArrayElement(env, jDiffLabels, d);
                jstring jc = (jstring) (*env)->GetObjectArrayElement(env, jDiffCharters, d);
                jstring jp = (jstring) (*env)->GetObjectArrayElement(env, jDiffPaths, d);
                const char *sl = jl ? (*env)->GetStringUTFChars(env, jl, NULL) : "IN";
                const char *sc = jc ? (*env)->GetStringUTFChars(env, jc, NULL) : "Phira Charter";
                const char *sp = jp ? (*env)->GetStringUTFChars(env, jp, NULL) : "";
                r->diff_labels[d]      = ch_strdup(sl);
                r->diff_values[d]      = vals ? (float) vals[d] : 15.f;
                r->diff_charters[d]    = ch_strdup(sc);
                r->diff_chart_paths[d] = ch_strdup(sp);
                if (jl) { (*env)->ReleaseStringUTFChars(env, jl, sl); (*env)->DeleteLocalRef(env, jl); }
                if (jc) { (*env)->ReleaseStringUTFChars(env, jc, sc); (*env)->DeleteLocalRef(env, jc); }
                if (jp) { (*env)->ReleaseStringUTFChars(env, jp, sp); (*env)->DeleteLocalRef(env, jp); }
            }
        } else {
            r->diff_labels[0]      = ch_strdup("IN");
            r->diff_values[0]      = 15.f;
            r->diff_charters[0]    = ch_strdup("Phira Charter");
            r->diff_chart_paths[0] = ch_strdup("");
        }
    }
    pthread_mutex_unlock(&ch_lock);

    if (vals && jDiffValues) (*env)->ReleaseFloatArrayElements(env, jDiffValues, vals, JNI_ABORT);
    if (jId) (*env)->ReleaseStringUTFChars(env, jId, id);
    (*env)->ReleaseStringUTFChars(env, jSongsId, sid);
    if (jTitle) (*env)->ReleaseStringUTFChars(env, jTitle, tit);
    if (jComposer) (*env)->ReleaseStringUTFChars(env, jComposer, comp);
    if (jIllus) (*env)->ReleaseStringUTFChars(env, jIllus, ill);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_addChapterConfigNative(
        JNIEnv *env, jclass type, jstring jCode, jboolean builtIn, jboolean hidden,
        jstring jTitle, jstring jSub, jstring jCoverKey, jobjectArray jSongIds) {
    (void) type;
    if (!jCode) return;
    const char *code = (*env)->GetStringUTFChars(env, jCode, NULL);
    const char *tit  = jTitle ? (*env)->GetStringUTFChars(env, jTitle, NULL) : "";
    const char *sub  = jSub ? (*env)->GetStringUTFChars(env, jSub, NULL) : "";
    const char *ck   = jCoverKey ? (*env)->GetStringUTFChars(env, jCoverKey, NULL) : "";

    pthread_mutex_lock(&ch_lock);
    if (ch_cfg_count < MAX_CHAPTER_CFGS) {
        ChapterCfgRec *c = &ch_cfgs[ch_cfg_count++];
        c->code      = ch_strdup(code);
        c->built_in  = (builtIn == JNI_TRUE);
        c->hidden    = (hidden == JNI_TRUE);
        c->title     = ch_strdup(tit);
        c->subtitle  = ch_strdup(sub);
        c->cover_key = ch_strdup(ck);
        int cnt = jSongIds ? (int) (*env)->GetArrayLength(env, jSongIds) : 0;
        if (cnt > MAX_CHAPTER_SONGS) cnt = MAX_CHAPTER_SONGS;
        c->song_count = cnt;
        c->song_ids = cnt > 0 ? (char **) calloc((size_t) cnt, sizeof(char *)) : NULL;
        for (int i = 0; i < cnt && c->song_ids; i++) {
            jstring js = (jstring) (*env)->GetObjectArrayElement(env, jSongIds, i);
            if (js) {
                const char *s = (*env)->GetStringUTFChars(env, js, NULL);
                c->song_ids[i] = ch_strdup(s);
                (*env)->ReleaseStringUTFChars(env, js, s);
                (*env)->DeleteLocalRef(env, js);
            } else {
                c->song_ids[i] = ch_strdup("");
            }
        }
    }
    pthread_mutex_unlock(&ch_lock);

    (*env)->ReleaseStringUTFChars(env, jCode, code);
    if (jTitle) (*env)->ReleaseStringUTFChars(env, jTitle, tit);
    if (jSub) (*env)->ReleaseStringUTFChars(env, jSub, sub);
    if (jCoverKey) (*env)->ReleaseStringUTFChars(env, jCoverKey, ck);
}

/*
 * Publishes pre-decoded PCM for one custom song (decoded by the module at apply time and read
 * from a .pnxp file by the game-side sync thread). The set_Clip hook then uploads it directly for
 * both preview and play, so MediaCodec never runs on the Unity main thread. Ownership of the
 * samples transfers to native.
 */
JNIEXPORT void JNICALL Java_com_phigros_next_Native_publishPredecodedAudioNative(
        JNIEnv *env, jclass type, jstring jKey, jint sampleRate, jint channels, jshortArray samples) {
    (void) type;
    if (!jKey || !samples || sampleRate <= 0 || channels <= 0) return;
    jsize n = (*env)->GetArrayLength(env, samples);
    if (n <= 0) return;
    int16_t *copy = (int16_t *) malloc((size_t) n * sizeof(int16_t));
    if (!copy) return;
    (*env)->GetShortArrayRegion(env, samples, 0, n, (jshort *) copy);
    const char *key = (*env)->GetStringUTFChars(env, jKey, NULL);
    if (!key) { free(copy); return; }

    pthread_mutex_lock(&ch_lock);
    int slot = -1;
    for (int i = 0; i < ch_predecoded_count; i++) {
        if (strcmp(ch_predecoded[i].key, key) == 0) { slot = i; break; }
    }
    if (slot < 0 && ch_predecoded_count < MAX_PREDECODED_AUDIO) slot = ch_predecoded_count++;
    if (slot >= 0) {
        free(ch_predecoded[slot].pcm);
        snprintf(ch_predecoded[slot].key, sizeof(ch_predecoded[slot].key), "%s", key);
        ch_predecoded[slot].pcm = copy;
        ch_predecoded[slot].len = (size_t) n;
        ch_predecoded[slot].rate = sampleRate;
        ch_predecoded[slot].ch = channels;
        copy = NULL;
    }
    pthread_mutex_unlock(&ch_lock);

    (*env)->ReleaseStringUTFChars(env, jKey, key);
    free(copy);
}

/*
 * Same as publishPredecodedAudioNative, but reads the .pnxp file inside native.
 *
 * The Java-side variant had to materialise the whole file as byte[] and then as short[],
 * so a 22 MB .pnxp existed twice on the Java heap at the same time. That is what pushed
 * the game past the 256 MB heap ceiling. Here only the final PCM buffer is allocated, and
 * it lives in native memory.
 */
JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_publishPredecodedAudioFileNative(
        JNIEnv *env, jclass type, jstring jKey, jstring jPath) {
    (void) type;
    if (!jKey || !jPath) return JNI_FALSE;

    const char *key = (*env)->GetStringUTFChars(env, jKey, NULL);
    if (!key) return JNI_FALSE;
    const char *path = (*env)->GetStringUTFChars(env, jPath, NULL);
    if (!path) {
        (*env)->ReleaseStringUTFChars(env, jKey, key);
        return JNI_FALSE;
    }

    FILE *f = fopen(path, "rb");
    if (!f) {
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        (*env)->ReleaseStringUTFChars(env, jKey, key);
        return JNI_FALSE;
    }
    unsigned char head[16];
    if (fread(head, 1, sizeof(head), f) != sizeof(head)
        || head[0] != 'P' || head[1] != 'N' || head[2] != 'X' || head[3] != 'P') {
        fclose(f);
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        (*env)->ReleaseStringUTFChars(env, jKey, key);
        return JNI_FALSE;
    }
    int32_t rate = (int32_t) ((uint32_t) head[4] | ((uint32_t) head[5] << 8)
                             | ((uint32_t) head[6] << 16) | ((uint32_t) head[7] << 24));
    int32_t chn  = (int32_t) ((uint32_t) head[8] | ((uint32_t) head[9] << 8)
                             | ((uint32_t) head[10] << 16) | ((uint32_t) head[11] << 24));
    int32_t total = (int32_t) ((uint32_t) head[12] | ((uint32_t) head[13] << 8)
                              | ((uint32_t) head[14] << 16) | ((uint32_t) head[15] << 24));
    if (rate <= 0 || chn <= 0 || total <= 0) {
        fclose(f);
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        (*env)->ReleaseStringUTFChars(env, jKey, key);
        return JNI_FALSE;
    }

    size_t sampleBytes = (size_t) total * sizeof(int16_t);
    int16_t *pcm = (int16_t *) malloc(sampleBytes);
    if (!pcm) {
        fclose(f);
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        (*env)->ReleaseStringUTFChars(env, jKey, key);
        return JNI_FALSE;
    }
    size_t got = fread(pcm, 1, sampleBytes, f);
    fclose(f);
    if (got != sampleBytes) {
        free(pcm);
        (*env)->ReleaseStringUTFChars(env, jPath, path);
        (*env)->ReleaseStringUTFChars(env, jKey, key);
        return JNI_FALSE;
    }

    pthread_mutex_lock(&ch_lock);
    int slot = -1;
    for (int i = 0; i < ch_predecoded_count; i++) {
        if (strcmp(ch_predecoded[i].key, key) == 0) { slot = i; break; }
    }
    if (slot < 0 && ch_predecoded_count < MAX_PREDECODED_AUDIO) slot = ch_predecoded_count++;
    if (slot >= 0) {
        free(ch_predecoded[slot].pcm);
        ch_predecoded[slot].pcm = NULL; /* never leave a stale pointer behind */
        snprintf(ch_predecoded[slot].key, sizeof(ch_predecoded[slot].key), "%s", key);
        ch_predecoded[slot].pcm = pcm;
        ch_predecoded[slot].len = (size_t) total;
        ch_predecoded[slot].rate = rate;
        ch_predecoded[slot].ch = chn;
    } else {
        free(pcm);
    }
    pthread_mutex_unlock(&ch_lock);

    (*env)->ReleaseStringUTFChars(env, jPath, path);
    (*env)->ReleaseStringUTFChars(env, jKey, key);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_uploadChapterCoverNative(
        JNIEnv *env, jclass type, jstring jKey, jbyteArray rgba, jint w, jint h) {
    (void) type;
    if (!jKey || !rgba || w <= 0 || h <= 0) return;
    jsize len = (*env)->GetArrayLength(env, rgba);
    if (len < w * h * 4) return;
    uint8_t *copy = (uint8_t *) malloc((size_t) w * (size_t) h * 4);
    if (!copy) return;
    (*env)->GetByteArrayRegion(env, rgba, 0, w * h * 4, (jbyte *) copy);
    const char *key = (*env)->GetStringUTFChars(env, jKey, NULL);

    pthread_mutex_lock(&ch_lock);
    if (ch_cover_count < MAX_CHAPTER_COVERS) {
        CoverRec *cv = &ch_covers[ch_cover_count++];
        cv->key = ch_strdup(key);
        cv->rgba = copy;
        cv->w = w;
        cv->h = h;
        cv->cached_sprite = NULL;
    } else {
        free(copy);
    }
    pthread_mutex_unlock(&ch_lock);

    (*env)->ReleaseStringUTFChars(env, jKey, key);
}

JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_isAudioGenCurrentNative(
        JNIEnv *env, jclass type, jint gen) {
    (void) env;
    (void) type;
    return (atomic_load_explicit(&ch_audio_req_gen, memory_order_acquire) == gen) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_pcmStageBeginNative(
        JNIEnv *env, jclass type, jint gen, jint sampleRate, jint channels, jint expectedSamples) {
    (void) env;
    (void) type;
    pthread_mutex_lock(&ch_pcm_lock);
    if (atomic_load_explicit(&ch_audio_req_gen, memory_order_acquire) != gen) {
        pthread_mutex_unlock(&ch_pcm_lock);
        return JNI_FALSE;
    }
    ch_stage_clear_locked();
    ch_stage_rate = sampleRate > 0 ? sampleRate : 44100;
    ch_stage_ch = channels > 0 ? channels : 2;
    size_t maxCap = 120u * 1024u * 1024u;
    size_t want = expectedSamples > 0 ? (size_t) expectedSamples : 262144u;
    if (want > maxCap) want = maxCap;
    int16_t *buf = (int16_t *) malloc(want * sizeof(int16_t));
    if (buf) {
        ch_stage_pcm = buf;
        ch_stage_cap = want;
        ch_stage_len = 0;
    }
    pthread_mutex_unlock(&ch_pcm_lock);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_phigros_next_Native_pcmStageAppendNative(
        JNIEnv *env, jclass type, jint gen, jshortArray jPcm, jint count) {
    (void) type;
    if (!jPcm || count <= 0) return JNI_FALSE;
    jsize arrLen = (*env)->GetArrayLength(env, jPcm);
    if (count > arrLen) count = arrLen;
    if (count <= 0) return JNI_FALSE;
    pthread_mutex_lock(&ch_pcm_lock);
    if (atomic_load_explicit(&ch_audio_req_gen, memory_order_acquire) != gen) {
        pthread_mutex_unlock(&ch_pcm_lock);
        return JNI_FALSE;
    }
    size_t maxCap = 120u * 1024u * 1024u;
    size_t add = (size_t) count;
    if (add > maxCap || ch_stage_len > maxCap - add) {
        pthread_mutex_unlock(&ch_pcm_lock);
        return JNI_FALSE;
    }
    size_t need = ch_stage_len + add;
    if (need > ch_stage_cap) {
        size_t newCap = ch_stage_cap > 0 ? ch_stage_cap : 262144u;
        while (newCap < need) {
            if (newCap > maxCap / 2) { newCap = maxCap; break; }
            newCap *= 2;
        }
        int16_t *grown = (int16_t *) realloc(ch_stage_pcm, newCap * sizeof(int16_t));
        if (!grown) {
            pthread_mutex_unlock(&ch_pcm_lock);
            return JNI_FALSE;
        }
        ch_stage_pcm = grown;
        ch_stage_cap = newCap;
    }
    (*env)->GetShortArrayRegion(env, jPcm, 0, (jsize) add, (jshort *) (ch_stage_pcm + ch_stage_len));
    ch_stage_len += add;
    pthread_mutex_unlock(&ch_pcm_lock);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_pcmStageUpdateMetaNative(
        JNIEnv *env, jclass type, jint gen, jint sampleRate, jint channels) {
    (void) env;
    (void) type;
    pthread_mutex_lock(&ch_pcm_lock);
    if (atomic_load_explicit(&ch_audio_req_gen, memory_order_acquire) == gen) {
        if (sampleRate > 0) ch_stage_rate = sampleRate;
        if (channels > 0) ch_stage_ch = channels;
    }
    pthread_mutex_unlock(&ch_pcm_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_pcmStageFinishNative(
        JNIEnv *env, jclass type, jint gen, jboolean ok, jlong decodeMs) {
    (void) env;
    (void) type;
    pthread_mutex_lock(&ch_pcm_lock);
    if (atomic_load_explicit(&ch_audio_req_gen, memory_order_acquire) == gen) {
        ch_audio_decode_ms = (long long) decodeMs;
        atomic_store_explicit(&ch_audio_ready_gen, (ok == JNI_TRUE) ? gen : -gen, memory_order_release);
    }
    pthread_mutex_unlock(&ch_pcm_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_setChapterDiagPathNative(
        JNIEnv *env, jclass type, jstring jPath) {
    (void) type;
    pthread_mutex_lock(&ch_diag_lock);
    if (!jPath) {
        ch_diag_path[0] = '\0';
    } else {
        const char *p = (*env)->GetStringUTFChars(env, jPath, NULL);
        if (p) {
            snprintf(ch_diag_path, sizeof(ch_diag_path), "%s", p);
            (*env)->ReleaseStringUTFChars(env, jPath, p);
        }
    }
    pthread_mutex_unlock(&ch_diag_lock);
}

JNIEXPORT void JNICALL Java_com_phigros_next_Native_commitChaptersNative(JNIEnv *env, jclass type, jint rev) {
    (void) type;
    if (!g_chapter_host_cls) {
        jclass local = (*env)->FindClass(env, "com/phigros/next/InGameChapterHost");
        if (local) {
            g_chapter_host_cls = (jclass) (*env)->NewGlobalRef(env, local);
            g_decode_audio_mid = (*env)->GetStaticMethodID(env, g_chapter_host_cls, "requestDecodeAudioAsync", "(Ljava/lang/String;I)V");
            g_decode_audio_sync_mid = (*env)->GetStaticMethodID(env, g_chapter_host_cls, "decodeAudioSyncToNative", "(Ljava/lang/String;I)Z");
            (*env)->DeleteLocalRef(env, local);
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    /*
     * Publish the new revision and request a main-thread re-injection. GameInformation.Awake may
     * have already fired before this commit (slow cross-process bundle pull), in which case the
     * custom content would never be injected without the pending flag.
     */
    atomic_store_explicit(&ch_repatch_pending, 1, memory_order_release);
    atomic_store_explicit(&ch_data_rev, rev > 0 ? rev : 1, memory_order_release);
}

JNIEXPORT jstring JNICALL Java_com_phigros_next_Native_chapterDiagNative(JNIEnv *env, jclass type) {
    (void) type;
    char buf[384];
    pthread_mutex_lock(&ch_lock);
    ch_get_diag(buf, sizeof(buf));
    pthread_mutex_unlock(&ch_lock);
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    g_skin_jvm = vm;
    LOG("library loaded");
    return JNI_VERSION_1_6;
}
