#ifndef PHIGROS_NEXT_AUTOPLAY_ENGINE_H
#define PHIGROS_NEXT_AUTOPLAY_ENGINE_H

/* Clean Phigros 4.1.0 (161) Autoplay engine (100% fresh, decoupled from Guard & Forced Result).
 *
 * Modes (only active when auto_enabled == true):
 *  - 0: All AP (every note judged at exact due time -> 1,000,000 / 100.00% Phi)
 *  - 1: Target Score (dynamically paces Perfect / Good / Miss to land near auto_target_score)
 *  - 2: Target Accuracy (dynamically paces Perfect / Good / Miss to land near auto_target_acc / 100.00%)
 */

typedef bool (*fn_note_judge)(void *ctrl, const void *method);

static fn_note_judge click_judge_original;
static fn_note_judge drag_judge_original;
static fn_note_judge flick_judge_original;
static fn_note_judge hold_judge_original;
static JudgeFn       perfect_original;

static atomic_bool auto_enabled;
static atomic_int  auto_mode;          /* 0=AP, 1=TargetScore, 2=TargetAcc */
static atomic_int  auto_target_score;  /* 0..1000000 */
static atomic_int  auto_target_acc;    /* 0..10000 (basis points) */
static atomic_bool auto_block_touch;

#define AUTO_MAX_RULES 16
#define AUTO_MAX_RULE_INDICES 256
#define AUTO_NOTE_MAP_MASK 2047

typedef struct {
    int judgment;  /* 0=P, 1=M, 2=G, 3=B, 4=EarlyG, 5=LateG */
    int position;  /* 1=single, 2=range, 3=list, 4=random, 5=consec, 6=all */
    int start;
    int end;
    int count;
    int note_type; /* 0=all, 1=Tap, 2=Drag, 3=Hold, 4=Flick */
    int idx_len;
    int indices[AUTO_MAX_RULE_INDICES];
} AutoJudgeRule;

typedef struct {
    void *note;
    uint32_t gen;
    int seq;
    int8_t rule_judge;
} AutoNoteSeqEntry;

static pthread_mutex_t auto_rule_lock = PTHREAD_MUTEX_INITIALIZER;
static AutoJudgeRule auto_rules[AUTO_MAX_RULES];
static atomic_int    auto_rule_count;

static AutoNoteSeqEntry auto_note_map[AUTO_NOTE_MAP_MASK + 1];
static void     *auto_last_score = NULL;
static int       auto_last_done = 0;
static uint32_t  auto_session_gen = 1;
static int       auto_seq_counter = 0;
static int       auto_rand_picked[AUTO_MAX_RULES];
static uint32_t  auto_rng_state = 0x12345678u;
static int       auto_force_judge_override = -1;

/* Forced judgment sentinels shared between auto_run_judge() and perfect_hook().
 *   3 Bad, 4 EarlyGood, 5 LateGood, 6 Good with a randomised direction. */
#define AUTO_JUDGE_BAD        3
#define AUTO_JUDGE_EARLY_GOOD 4
#define AUTO_JUDGE_LATE_GOOD  5
#define AUTO_JUDGE_PLAIN_GOOD 6

/* Separate RNG stream for the early/late Good coin flip.
 * auto_rng_state is consumed by auto_eval_rules() for the "random position"
 * rule type (position == 4); drawing from it here would change which notes
 * that rule picks, so the coin flip owns its own state and the two streams
 * stay independent. */
static uint32_t auto_dir_rng = 0x2545f491u;

static uint32_t auto_dir_xorshift32(void) {
    uint32_t x = auto_dir_rng ? auto_dir_rng : 0x9e3779b9u;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    auto_dir_rng = x;
    return x;
}

/* Fair coin flip for the Good direction: -1 = early Good, +1 = late Good. */
static int auto_pick_good_dir(void) {
    return (auto_dir_xorshift32() & 1u) ? -1 : 1;
}

/* auto_run_judge() is polled every frame while the note is still in the
 * future, so the coin flip for a Tap/Hold Good is cached per note: the
 * direction is drawn once and stays stable until the note is hit. */
static void *auto_good_dir_note = NULL;
static int   auto_good_dir_value = 1;

static int auto_good_dir_for(void *note) {
    if (note && note == auto_good_dir_note) return auto_good_dir_value;
    int v = auto_pick_good_dir();
    auto_good_dir_note = note;
    auto_good_dir_value = v;
    return v;
}

static uint32_t auto_xorshift32(void) {
    uint32_t x = auto_rng_state ? auto_rng_state : 0x6d2b79f5u;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    auto_rng_state = x;
    return x;
}

static void auto_set_rules(const int *packed, int len) {
    pthread_mutex_lock(&auto_rule_lock);
    int n = (packed && len > 0) ? packed[0] : 0;
    if (n < 0) n = 0;
    if (n > AUTO_MAX_RULES) n = AUTO_MAX_RULES;
    int pos = 1;
    int valid = 0;
    for (int i = 0; i < n && pos + 7 <= len; i++) {
        AutoJudgeRule r;
        memset(&r, 0, sizeof(r));
        r.judgment  = packed[pos++];
        r.position  = packed[pos++];
        r.start     = packed[pos++];
        r.end       = packed[pos++];
        r.count     = packed[pos++];
        r.note_type = packed[pos++];
        int ilen    = packed[pos++];
        if (ilen < 0) ilen = 0;
        if (pos + ilen > len) ilen = len - pos;
        r.idx_len = ilen < AUTO_MAX_RULE_INDICES ? ilen : AUTO_MAX_RULE_INDICES;
        for (int k = 0; k < r.idx_len; k++) r.indices[k] = packed[pos + k];
        pos += ilen;
        if (r.judgment >= 0 && r.judgment <= 5 && r.position >= 1 && r.position <= 6) {
            auto_rules[valid++] = r;
        }
    }
    atomic_store_explicit(&auto_rule_count, valid, memory_order_release);
    auto_session_gen++;
    pthread_mutex_unlock(&auto_rule_lock);
}

static int auto_eval_rules(void *note, void *score, int note_kind) {
    int rc = atomic_load_explicit(&auto_rule_count, memory_order_acquire);
    if (rc <= 0 || !note || !score) return -1;

    int p = *i32_at(score, SC_PERFECT);
    int g = *i32_at(score, SC_GOOD);
    int b = *i32_at(score, SC_BAD);
    int m = *i32_at(score, SC_MISS);
    int done = p + g + b + m;
    if (score != auto_last_score || done < auto_last_done) {
        auto_session_gen++;
        auto_last_score = score;
        auto_last_done = done;
        auto_seq_counter = 0;
        memset(auto_rand_picked, 0, sizeof(auto_rand_picked));
        auto_rng_state = ((uint32_t) (uintptr_t) score) ^ (auto_session_gen * 0x9e3779b9u) ^ 0x2468ace1u;
        /* New run: drop the cached Good direction so the next note draws
         * fresh even if the game reuses the note pointer. */
        auto_good_dir_note = NULL;
    } else {
        auto_last_done = done;
    }

    uint32_t baseIdx = (uint32_t) (((uintptr_t) note >> 4) & AUTO_NOTE_MAP_MASK);
    for (uint32_t probe = 0; probe < 16; probe++) {
        AutoNoteSeqEntry *e = &auto_note_map[(baseIdx + probe) & AUTO_NOTE_MAP_MASK];
        if (e->gen == auto_session_gen && e->note == note) {
            return e->rule_judge;
        }
    }

    void *level = *(void **) ((char *) score + 0x30);
    int total_notes = level ? *i32_at(level, 0x2c) : 0;
    if (total_notes <= 0) total_notes = 500;

    int seq = ++auto_seq_counter;
    int noteType = (note_kind == 0) ? 1 : (note_kind == 1) ? 2 : (note_kind == 2) ? 4 : 3;
    int decided = -1;

    pthread_mutex_lock(&auto_rule_lock);
    rc = atomic_load_explicit(&auto_rule_count, memory_order_relaxed);
    for (int ri = 0; ri < rc && ri < AUTO_MAX_RULES; ri++) {
        const AutoJudgeRule *r = &auto_rules[ri];
        if (r->note_type != 0 && r->note_type != noteType) continue;
        bool matched = false;
        switch (r->position) {
            case 1: matched = (seq == r->start); break;
            case 2: matched = (seq >= r->start && seq <= r->end); break;
            case 3:
                for (int k = 0; k < r->idx_len; k++) {
                    if (r->indices[k] == seq) { matched = true; break; }
                }
                break;
            case 4:
                if (auto_rand_picked[ri] < r->count) {
                    int rem = total_notes - seq + 1;
                    if (r->note_type != 0) rem = rem / 2;
                    if (rem < 1) rem = 1;
                    int needed = r->count - auto_rand_picked[ri];
                    if ((int) (auto_xorshift32() % (uint32_t) rem) < needed) {
                        matched = true;
                        auto_rand_picked[ri]++;
                    }
                }
                break;
            case 5: matched = (seq >= r->start && seq < r->start + r->count); break;
            case 6: matched = true; break;
        }
        if (matched) {
            decided = r->judgment;
            break;
        }
    }
    pthread_mutex_unlock(&auto_rule_lock);

    for (uint32_t probe = 0; probe < 16; probe++) {
        AutoNoteSeqEntry *e = &auto_note_map[(baseIdx + probe) & AUTO_NOTE_MAP_MASK];
        if (e->gen != auto_session_gen || e->note == NULL || probe == 15) {
            e->note = note;
            e->gen = auto_session_gen;
            e->seq = seq;
            e->rule_judge = (int8_t) decided;
            break;
        }
    }
    return decided;
}

/* Decide whether the current note should be intentionally downgraded to Good (1) or Miss (2)
 * to converge cleanly on the user's configured Target Score or Target Accuracy. */
static int auto_decide_downgrade(void *score) {
    if (!score) return 0;
    int mode = atomic_load_explicit(&auto_mode, memory_order_relaxed);
    if (mode == 0) return 0; /* All AP */

    void *level = *(void **) ((char *) score + 0x30);
    int total_notes = level ? *i32_at(level, 0x2c) : 0;
    if (total_notes <= 0) total_notes = 1;

    int p = *i32_at(score, SC_PERFECT);
    int g = *i32_at(score, SC_GOOD);
    int b = *i32_at(score, SC_BAD);
    int m = *i32_at(score, SC_MISS);
    int done = p + g + b + m;
    if (done < 0) done = 0;

    if (mode == 2) {
        /* Target Accuracy (0..10000 basis points): Perfect=10000, Good=6500, Miss=0 */
        int target_bp = atomic_load_explicit(&auto_target_acc, memory_order_relaxed);
        if (target_bp >= 10000) return 0;
        if (target_bp <= 0) return 2; /* Miss */
        long long next_done = (long long) done + 1;
        long long cur_pts = (long long) p * 10000LL + (long long) g * 6500LL;
        long long if_perfect = (cur_pts + 10000LL) / next_done;
        long long if_good = (cur_pts + 6500LL) / next_done;
        long long if_miss = cur_pts / next_done;
        long long err_p = if_perfect > target_bp ? if_perfect - target_bp : target_bp - if_perfect;
        long long err_g = if_good > target_bp ? if_good - target_bp : target_bp - if_good;
        long long err_m = if_miss > target_bp ? if_miss - target_bp : target_bp - if_miss;
        if (err_m < err_g && err_m < err_p) return 2;
        if (err_g < err_p) return 1;
        return 0;
    }

    /* Mode 1: Target Score (0..1000000). Phigros score = 900000 * acc + 100000 * (maxCombo / N). */
    int target_sc = atomic_load_explicit(&auto_target_score, memory_order_relaxed);
    if (target_sc >= 1000000) return 0;
    if (target_sc <= 0) return 2;
    /* Desired accuracy ratio assuming full combo for >= 685000, or breaking combo for lower targets */
    double desired_acc;
    if (target_sc >= 685000) {
        desired_acc = (double) (target_sc - 100000) / 900000.0;
    } else {
        desired_acc = (double) target_sc / 900000.0;
    }
    if (desired_acc < 0.0) desired_acc = 0.0;
    if (desired_acc > 1.0) desired_acc = 1.0;

    int target_bp = (int) (desired_acc * 10000.0 + 0.5);
    long long next_done = (long long) done + 1;
    long long cur_pts = (long long) p * 10000LL + (long long) g * 6500LL;
    long long if_perfect = (cur_pts + 10000LL) / next_done;
    long long if_good = (cur_pts + 6500LL) / next_done;
    long long if_miss = cur_pts / next_done;
    long long err_p = if_perfect > target_bp ? if_perfect - target_bp : target_bp - if_perfect;
    long long err_g = if_good > target_bp ? if_good - target_bp : target_bp - if_good;
    long long err_m = if_miss > target_bp ? if_miss - target_bp : target_bp - if_miss;
    if (target_sc < 685000 && err_m < err_g && err_m < err_p) return 2;
    if (err_g < err_p) return 1;
    return 0;
}

static bool auto_run_judge(void *self, const void *method, fn_note_judge original, int note_kind) {
    if (!atomic_load_explicit(&auto_enabled, memory_order_relaxed) || !self) {
        return original(self, method);
    }

    void *note = *(void **) ((char *) self + (note_kind == 0 ? 0x40 : 0x38));
    void *progress = *(void **) ((char *) self + 0x28);
    if (!note || !progress) return original(self, method);

    void *judge = *(void **) ((char *) progress + 0x30);
    /* Respect paused / blocked state cleanly */
    if ((judge && *u8_at(judge, 0x88)) || !*u8_at(progress, 0x8a)) {
        return false;
    }

    /* If touch blocking is OFF and player already touched this note, let real touch handle it first */
    if (!atomic_load_explicit(&auto_block_touch, memory_order_relaxed)
        && (*u8_at(note, 0x28) || *u8_at(note, 0x29) || *u8_at(self, 0x60))) {
        if (original(self, method)) return true;
    }

    float now_t = *f32_at(progress, 0x90);
    float due_t = *f32_at(note, 0x2c);
    bool starting = (note_kind != 3) || !(*u8_at(self, 0x8e));

    if (starting) {
        void *score = *(void **) ((char *) self + 0x20);
        int rule_j = auto_eval_rules(note, score, note_kind);
        int dg = 0;
        int forced_j = -1;   /* -1 = plain Good (random early/late) */
        int rule_good = 0;   /* the custom rule asked for a Good on this note */
        if (rule_j >= 0) {
            if (rule_j == 1) {
                /* Rule = Miss: never inject touch; let note expire into Miss cleanly */
                return now_t < due_t ? false : original(self, method);
            }
            if (rule_j == 2 || rule_j == 4 || rule_j == 5) {
                dg = 1;
                rule_good = 1;
                /* rule 2 is a plain Good and must not be pinned to one side:
                 * its direction is decided by the coin flip below. */
                forced_j = (rule_j == 4) ? AUTO_JUDGE_EARLY_GOOD
                        : (rule_j == 5) ? AUTO_JUDGE_LATE_GOOD
                        : -1;
            } else if (rule_j == 3) {
                forced_j = AUTO_JUDGE_BAD; /* Bad (dispatched cleanly at due_t via perfect_hook) */
            }
        } else {
            dg = auto_decide_downgrade(score);
            if (dg == 2) {
                /* Intentional Miss: do not inject touch; let game naturally miss after window expires */
                return now_t < due_t ? false : original(self, method);
            }
        }

        float hit_t = due_t;
        if (dg == 1 && (note_kind == 0 || note_kind == 3)) {
            /* Intentional Good / EarlyGood / LateGood on Tap/Hold: compute exact Good window offset */
            float delay = 0.12f;
            void *klass = judge ? *(void **) judge : NULL;
            void *fields = klass ? *(void **) ((char *) klass + 0xb8) : NULL;
            if (fields) {
                float p_win = *f32_at(fields, 4);
                float g_win = *f32_at(fields, 8);
                if (p_win > 0.f && g_win > p_win && g_win < 1.f) {
                    delay = (p_win + g_win) * 0.5f;
                }
            }
            /* Direction of the Good: EarlyGood is pinned early, LateGood is pinned
             * late, a plain Good (custom "Good" rule or the target score /
             * target accuracy downgrade) is a fair 50/50 coin flip. */
            int dir;
            if (forced_j == AUTO_JUDGE_EARLY_GOOD) {
                dir = -1;
            } else if (forced_j == AUTO_JUDGE_LATE_GOOD) {
                dir = 1;
            } else {
                dir = auto_good_dir_for(note);
            }
            if (dir < 0) {
                hit_t = due_t - delay;
                if (hit_t < 0.0f) hit_t = 0.0f;
            } else {
                hit_t = due_t + delay;
            }
        }
        if (now_t < hit_t) return false;

        if (note_kind == 0 || note_kind == 3) *u8_at(note, 0x28) = 1;
        if (note_kind == 1) *u8_at(self, 0x60) = 1;
        if (note_kind == 2) { *u8_at(note, 0x29) = 1; *u8_at(self, 0x60) = 1; }
        if (note_kind == 3) {
            *i32_at(self, 0xb4) = 2; /* Hold grace frames */
            *u8_at(self, 0x8d) = 0;  /* missed = false */
        }

        if (forced_j == AUTO_JUDGE_BAD
            || ((forced_j == AUTO_JUDGE_EARLY_GOOD || forced_j == AUTO_JUDGE_LATE_GOOD || rule_good)
                && (note_kind == 1 || note_kind == 2))) {
            /* Note: this must assign the shared override, not a local copy. */
            auto_force_judge_override = (forced_j == -1) ? AUTO_JUDGE_PLAIN_GOOD : forced_j;
        } else {
            auto_force_judge_override = -1;
        }
        *f32_at(progress, 0x90) = hit_t;
        bool res = original(self, method);
        *f32_at(progress, 0x90) = now_t;
        auto_force_judge_override = -1;
        /* The note is judged: drop the cached direction so the next note gets
         * a fresh draw even when the game reuses the note pointer. */
        auto_good_dir_note = NULL;
        return res;
    }

    /* Continuing active Hold: keep finger held cleanly until tail completes */
    *u8_at(note, 0x28) = 1;
    *i32_at(self, 0xb4) = 2;
    *u8_at(self, 0x8d) = 0;
    return original(self, method);
}

static bool click_judge_hook(void *self, const void *method) {
    return auto_run_judge(self, method, click_judge_original, 0);
}

static bool drag_judge_hook(void *self, const void *method) {
    return auto_run_judge(self, method, drag_judge_original, 1);
}

static bool flick_judge_hook(void *self, const void *method) {
    return auto_run_judge(self, method, flick_judge_original, 2);
}

static bool hold_judge_hook(void *self, const void *method) {
    if (self && il2cpp_base && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
        skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) self + 0x78), true);
        skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) self + 0x80), false);
    }
    return auto_run_judge(self, method, hold_judge_original, 3);
}

static void perfect_hook(void *score, float code, float time, Vec3 pos, bool hold, const void *method) {
    if (score && il2cpp_base && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
        skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) score + 0x20), true);
    }
    int ov = auto_force_judge_override;
    if (ov == AUTO_JUDGE_BAD) {
        auto_force_judge_override = -1;
        bad_original(score, code, 0.f, NULL);
        return;
    }
    if (ov == AUTO_JUDGE_EARLY_GOOD || ov == AUTO_JUDGE_LATE_GOOD || ov == AUTO_JUDGE_PLAIN_GOOD) {
        auto_force_judge_override = -1;
        if (score && il2cpp_base && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
            skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) score + 0x28), false);
        }
        /* EarlyGood is pinned early, LateGood is pinned late, a plain Good is
         * a fair coin flip.  The sign of the time handed to the game decides
         * the early/late tally the game records. */
        float t;
        if (ov == AUTO_JUDGE_EARLY_GOOD) {
            t = -0.12f;
        } else if (ov == AUTO_JUDGE_LATE_GOOD) {
            t = 0.12f;
        } else {
            t = (auto_pick_good_dir() < 0) ? -0.12f : 0.12f;
        }
        good_original(score, code, t, pos, hold, NULL);
        return;
    }
    /* For Drag/Flick in Target Score/Accuracy mode, convert Perfect -> Good cleanly when pacing down */
    if (score && atomic_load_explicit(&auto_enabled, memory_order_relaxed)
        && atomic_load_explicit(&auto_mode, memory_order_relaxed) != 0
        && auto_decide_downgrade(score) == 1) {
        if (il2cpp_base && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
            skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) score + 0x28), false);
        }
        /* Same randomised direction as the Tap/Hold Good path: a plain Good
         * is early or late with a 50/50 chance. */
        float t = (auto_pick_good_dir() < 0) ? -0.12f : 0.12f;
        good_original(score, code, t, pos, hold, NULL);
        return;
    }
    perfect_original(score, code, time, pos, hold, method);
}

#endif
