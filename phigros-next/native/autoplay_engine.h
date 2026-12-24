#ifndef PHIGROS_NEXT_AUTOPLAY_ENGINE_H
#define PHIGROS_NEXT_AUTOPLAY_ENGINE_H

/* Phigros Next autoplay engine - real-touch press scheduling.
 *
 * The engine no longer fabricates judgements. It only decides WHEN a finger
 * goes down on each note. ClickControl.Judge / DragControl.Judge /
 * FlickControl.Judge / HoldControl.Judge then compute the judgement from the
 * real level clock, exactly the way they do for a human touch:
 *
 *   |note.time - nowTime| < PerfectTimeRange -> Perfect
 *   |note.time - nowTime| < GoodTimeRange    -> Good   (Early/Late from the sign)
 *   |note.time - nowTime| < BadTimeRange     -> Bad    (pressed too early/late)
 *   never pressed                            -> Miss   (note expires by itself)
 *
 * Hit particles, hold trails, hit sounds, Early/Late tallies and the score are
 * therefore all produced by the game itself and can never disagree with each
 * other. The previous engine rewrote progress+0x90 (the level clock) and then
 * called bad_original()/good_original() directly, which is why a "Bad" could
 * appear without the finger ever landing early, and why the visuals drifted.
 *
 * Modes (only active when auto_enabled == true):
 *  - 0: All AP        (every note pressed at its due time -> 1,000,000 / Phi)
 *  - 1: Target Score  (pace Perfect / Good / Miss to land near auto_target_score)
 *  - 2: Target Accuracy (pace Perfect / Good / Miss to land near auto_target_acc)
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

/* Judgement a note is scheduled to earn. The numbering matches the rule
 * encoding the UI sends, so a custom rule can be used directly as a decision. */
#define AUTO_DECISION_PERFECT     0
#define AUTO_DECISION_MISS        1
#define AUTO_DECISION_GOOD        2
#define AUTO_DECISION_BAD         3
#define AUTO_DECISION_EARLY_GOOD  4
#define AUTO_DECISION_LATE_GOOD   5
#define AUTO_DECISION_UNSET      (-1)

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
    int8_t pressed;   /* the finger for this note has already gone down */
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
 * direction is drawn once and stays stable until the note is hit. A direction
 * that changed between frames would move the press time and could skip the
 * Good window entirely. */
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

static AutoNoteSeqEntry *auto_find_entry(void *note) {
    uint32_t baseIdx = (uint32_t) (((uintptr_t) note >> 4) & AUTO_NOTE_MAP_MASK);
    for (uint32_t probe = 0; probe < 16; probe++) {
        AutoNoteSeqEntry *e = &auto_note_map[(baseIdx + probe) & AUTO_NOTE_MAP_MASK];
        if (e->gen == auto_session_gen && e->note == note) return e;
    }
    return NULL;
}

/* Returns the judgement the custom rules assign to this note, or
 * AUTO_DECISION_UNSET when no rule matched. */
static int auto_eval_rules(void *note, void *score, int note_kind) {
    int rc = atomic_load_explicit(&auto_rule_count, memory_order_acquire);
    if (rc <= 0 || !note || !score) return AUTO_DECISION_UNSET;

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

    AutoNoteSeqEntry *cached = auto_find_entry(note);
    if (cached) return cached->rule_judge;

    void *level = *(void **) ((char *) score + 0x30);
    int total_notes = level ? *i32_at(level, 0x2c) : 0;
    if (total_notes <= 0) total_notes = 500;

    int seq = ++auto_seq_counter;
    int noteType = (note_kind == 0) ? 1 : (note_kind == 1) ? 2 : (note_kind == 2) ? 4 : 3;
    int decided = AUTO_DECISION_UNSET;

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

    uint32_t baseIdx = (uint32_t) (((uintptr_t) note >> 4) & AUTO_NOTE_MAP_MASK);
    for (uint32_t probe = 0; probe < 16; probe++) {
        AutoNoteSeqEntry *e = &auto_note_map[(baseIdx + probe) & AUTO_NOTE_MAP_MASK];
        if (e->gen != auto_session_gen || e->note == NULL || probe == 15) {
            e->note = note;
            e->gen = auto_session_gen;
            e->seq = seq;
            e->rule_judge = (int8_t) decided;
            e->pressed = 0;
            break;
        }
    }
    return decided;
}

/* Decide whether the current note should be paced down to Good (1) or Miss (2)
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

/* JudgeControl carries the three judgement windows as static fields reachable
 * through the judge class at +0xb8: +4 PerfectTimeRange, +8 GoodTimeRange,
 * +0xc BadTimeRange. ClickControl.Judge compares |note.time - nowTime| against
 * exactly these values, so scheduling the press with them guarantees the
 * intended judgement lands inside the intended band. */
static void auto_windows(void *judge, float *perfect, float *good, float *bad) {
    *perfect = 0.08f;
    *good = 0.16f;
    *bad = 0.24f;
    if (!judge) return;
    void *klass = *(void **) judge;
    void *fields = klass ? *(void **) ((char *) klass + 0xb8) : NULL;
    if (!fields) return;
    float p = *f32_at(fields, 4);
    float g = *f32_at(fields, 8);
    float b = *f32_at(fields, 0xc);
    if (p > 0.f && p < 1.f) *perfect = p;
    if (g > *perfect && g < 1.f) *good = g;
    if (b > *good && b < 1.f) *bad = b;
}

/* The level clock only advances in whole frames, so the press has to fire a
 * little before the intended instant or the frame lands past the band. A third
 * of the Perfect window keeps the note inside its band even at 30 fps. */
static float auto_press_guard(float perfect) {
    float guard = perfect * 0.30f;
    if (guard < 0.004f) guard = 0.004f;
    if (guard > 0.030f) guard = 0.030f;
    return guard;
}

/* How early (positive) the finger must land so the game computes the scheduled
 * judgement. Each band is targeted at its own centre so frame jitter cannot
 * push the press into a neighbouring band. */
static float auto_press_offset(int decision, void *note, float perfect, float good, float bad) {
    switch (decision) {
        case AUTO_DECISION_PERFECT:    return 0.f;
        case AUTO_DECISION_EARLY_GOOD: return (perfect + good) * 0.5f;
        case AUTO_DECISION_LATE_GOOD:  return -(perfect + good) * 0.5f;
        case AUTO_DECISION_GOOD:
            /* Plain Good: direction is a fair coin flip, cached per note. */
            return (auto_good_dir_for(note) < 0 ? 1.f : -1.f) * ((perfect + good) * 0.5f);
        case AUTO_DECISION_BAD:
            /* A real Bad in Phigros means the finger landed outside the Good
             * window. Target the middle of the Bad band, on the early side,
             * which is the way a human actually triggers it. */
            return (good + bad) * 0.5f;
        default:                       return 0.f;
    }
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

    float now_t = *f32_at(progress, 0x90);
    float due_t = *f32_at(note, 0x2c);
    bool starting = (note_kind != 3) || !(*u8_at(self, 0x8e));

    if (starting) {
        void *score = *(void **) ((char *) self + 0x20);

        /* A real finger keeps priority unless the user asked to block it. The
         * game already judged this note itself, so do not add a second press. */
        if (!atomic_load_explicit(&auto_block_touch, memory_order_relaxed)
            && (*u8_at(note, 0x28) || *u8_at(note, 0x29) || *u8_at(self, 0x60))) {
            if (original(self, method)) return true;
        }

        AutoNoteSeqEntry *entry = auto_find_entry(note);
        if (entry && entry->pressed) return original(self, method);

        int decision = auto_eval_rules(note, score, note_kind);
        if (decision == AUTO_DECISION_UNSET) {
            int dg = auto_decide_downgrade(score);
            decision = (dg == 2) ? AUTO_DECISION_MISS
                     : (dg == 1) ? AUTO_DECISION_GOOD
                     : AUTO_DECISION_PERFECT;
        }
        if (decision == AUTO_DECISION_MISS) {
            /* Never press: let the note run its own Miss lifecycle. */
            return now_t < due_t ? false : original(self, method);
        }

        float perfect, good, bad;
        auto_windows(judge, &perfect, &good, &bad);
        float offset = auto_press_offset(decision, note, perfect, good, bad);
        float press_at = due_t - offset;
        if (now_t < press_at - auto_press_guard(perfect)) return false;

        /* Finger down: the same flags the game's own touch handler writes when
         * a real finger lands on the note (JudgeControl.CheckNote sets 0x28,
         * CheckFlick sets 0x29). Nothing else is touched: the level clock keeps
         * running and the judgement is left entirely to the game. */
        if (note_kind == 0 || note_kind == 3) *u8_at(note, 0x28) = 1;
        if (note_kind == 1 || note_kind == 2) { *u8_at(note, 0x29) = 1; *u8_at(self, 0x60) = 1; }
        if (note_kind == 3) { *i32_at(self, 0xb4) = 2; *u8_at(self, 0x8d) = 0; }

        entry = auto_find_entry(note);
        if (entry) entry->pressed = 1;

        return original(self, method);
    }

    /* Continuing active Hold: keep the finger held cleanly until the tail
     * completes, exactly as a held touch would. */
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

/* The engine no longer rewrites the judgement here. This hook exists only to
 * make sure the skin's Perfect particle is prepared before the game spawns it;
 * the game itself decides Perfect/Good/Bad and calls this with the right code. */
static void perfect_hook(void *score, float code, float time, Vec3 pos, bool hold, const void *method) {
    if (score && il2cpp_base && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
        skin_prepare_hitfx_prefab(il2cpp_base, *(void **) ((char *) score + 0x20), true);
    }
    perfect_original(score, code, time, pos, hold, method);
}

#endif
