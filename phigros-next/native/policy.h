#ifndef PHIGROS_NEXT_POLICY_H
#define PHIGROS_NEXT_POLICY_H
#include <stdbool.h>
#include <stdint.h>

/* Judgments use the game's own numbering: 0 Perfect, 1 Good, 2 Bad, 3 Miss.
 * Protection never downgrades a note and never injects a touch.
 *   0 off          pass-through
 *   1 AP           any non-Perfect becomes Perfect
 *   2 FC           Bad and Miss become Good; Good stays Good (the real Good
 *                  hand-feel is preserved)
 *   3 score floor  the floor is an absolute final score (0..1000000) and is
 *                  evaluated with the real Phigros formula
 *                    score = 900000 * acc + 100000 * maxCombo / N
 *                    acc   = (perfect + 0.65 * good) / N
 *                  (N = the note count of the level).
 *
 *                  Progressive protection (never silently turns a low floor
 *                  into FC protection):
 *                    - While keeping the incoming note still leaves plenty of
 *                      headroom above `floor` (`max_score_keep - floor > zone`),
 *                      do NOT intervene at all (real Good/Bad/Miss stand).
 *                    - As the remaining headroom shrinks inside `zone`, Bad/Miss
 *                      are soft-rescued with a smooth quadratic ramp
 *                        p = ((zone - slack) / zone)^2
 *                      so rescues start rare and ramp up smoothly as the run
 *                      gets closer to losing the target score. Goods stay Good
 *                      throughout the soft zone.
 *                    - Once keeping the incoming note would make `floor`
 *                      mathematically unreachable (`max_score_keep < floor`),
 *                      hard-rescue (100%): choose Good if Bad/Miss -> Good still
 *                      keeps `floor` reachable, otherwise Perfect.
 *
 * The counts are the tallies after the game has already recorded this note.
 *
 * The blue (FC) and gold (Phi) lines are derived from the judgement counts,
 * exactly like the result screen does:
 *   FC  = no Bad and no Miss
 *   Phi = every note Perfect
 */

/* Judgement weights, scaled by 1000 so the score maths stays integral:
 * Perfect = 1000, Good = 650, Bad = Miss = 0. */
#define POLICY_W_PERFECT   1000
#define POLICY_W_GOOD       650
/* Phigros score weights: score = ACC * accuracy + COMBO * maxCombo / N. */
#define POLICY_SCORE_ACC   900000
#define POLICY_SCORE_COMBO 100000
/* Score of an all-Good run without the combo bonus: 900000 * 0.65. */
#define POLICY_SCORE_GOOD_BASE 585000
/* Score one Perfect is worth over a Good: 900000 * 0.35. */
#define POLICY_SCORE_PERFECT_OVER_GOOD 315000

/* Soft-zone sizing for progressive score-floor protection:
 * 30% of the chart's headroom budget (1000000 - floor), capped at 200000 so a
 * low floor such as 200k leaves normal play untouched until max achievable
 * score drops into 200k..400k. */
#define POLICY_SOFT_ZONE_PCT 30
#define POLICY_SOFT_ZONE_CAP 200000

/* Final score of a finished run:
 *   (900000 * (1000*perfect + 650*good) + 100000 * 1000 * maxCombo) / (1000*N) */
static inline long long policy_score(int perfect, int good, int max_combo, int total_notes) {
    if (total_notes < 1) total_notes = 1;
    if (max_combo < 0) max_combo = 0;
    long long w = (long long) perfect * POLICY_W_PERFECT + (long long) good * POLICY_W_GOOD;
    long long s = (long long) POLICY_SCORE_ACC * w
                + (long long) POLICY_SCORE_COMBO * 1000LL * (long long) max_combo;
    return s / (1000LL * (long long) total_notes);
}

/* Maximum final score still achievable if the player hits Perfect on all
 * remaining notes, given the current (already updated) counts and combo. */
static inline long long policy_max_achievable_score(
        int perfect, int good, int cur_combo, int cur_max_combo, int remaining, int total_notes) {
    if (remaining < 0) remaining = 0;
    if (cur_combo < 0) cur_combo = 0;
    if (cur_max_combo < 0) cur_max_combo = 0;
    long long best_combo = (long long) cur_combo + (long long) remaining;
    if (best_combo > total_notes) best_combo = total_notes;
    if (cur_max_combo > best_combo) best_combo = cur_max_combo;
    return policy_score(perfect + remaining, good, (int) best_combo, total_notes);
}

/* Soft-zone width (in score points) for a given floor (1..1000000). */
static inline long long policy_soft_zone(int floor) {
    if (floor >= 1000000) return 0;
    if (floor < 1) floor = 1;
    long long budget = 1000000LL - (long long) floor;
    long long zone = (budget * POLICY_SOFT_ZONE_PCT) / 100LL;
    if (zone > POLICY_SOFT_ZONE_CAP) zone = POLICY_SOFT_ZONE_CAP;
    if (zone < 0) zone = 0;
    return zone;
}

/* Rescue probability in basis points (0..10000) for a given `slack >= 0`.
 * Returns 0 outside the soft zone, and ramps quadratically toward 10000 as
 * `slack` approaches 0. */
static inline int policy_soft_rescue_bps(int floor, long long slack) {
    if (slack < 0) return 10000;
    long long zone = policy_soft_zone(floor);
    if (zone <= 0 || slack >= zone) return 0;
    long long used = zone - slack;
    /* (used / zone)^2 * 10000, computed in integer math without overflow. */
    long long t_bps = (used * 10000LL) / zone;
    long long p_bps = (t_bps * t_bps) / 10000LL;
    if (p_bps < 0) return 0;
    if (p_bps > 10000) return 10000;
    return (int) p_bps;
}

/* Deterministic hash roll in 0..9999 derived from state when caller does not
 * supply an external PRNG value. */
static inline uint32_t policy_state_roll(int total_notes, int judged, int perfect,
                                         int good, int bad, int miss, int prev_combo, int floor) {
    uint32_t h = (uint32_t) total_notes * 0x9e3779b1u;
    h ^= (uint32_t) judged * 0x85ebca77u;
    h ^= (uint32_t) (perfect + 3) * 0xc2b2ae3du;
    h ^= (uint32_t) (good + 7) * 0x27d4eb2fu;
    h ^= (uint32_t) (bad + 11) * 0x165667b1u;
    h ^= (uint32_t) (miss + 13) * 0xd3a2646cu;
    h ^= (uint32_t) (prev_combo + 17) * 0xfd7046c5u;
    h ^= (uint32_t) floor * 0xb55a4f09u;
    h ^= h >> 15;
    h *= 0x2c1b3c6du;
    h ^= h >> 12;
    h *= 0x297a2d39u;
    h ^= h >> 15;
    return h % 10000u;
}

/* Decide how far an incoming note should be promoted under the progressive
 * score-floor guard.
 *
 * `roll_bps` is an integer in 0..9999; the note is soft-rescued when
 * `roll_bps < policy_soft_rescue_bps(floor, slack)`.
 *
 * `prev_combo` and `prev_max_combo` are the combo values from *before* this
 * note was judged. Counts (`perfect`, `good`, `bad`, `miss`) already include
 * the incoming note.
 *
 * Returns the wanted judgment: 0 (Perfect), 1 (Good), or unchanged `incoming`. */
static inline int policy_floor_want_ex(int floor, int total_notes, int prev_max_combo, int prev_combo,
                                       int perfect, int good, int bad, int miss, int incoming,
                                       uint32_t roll_bps) {
    if (floor < 1 || incoming <= 0 || incoming > 3) return incoming;
    if (total_notes < 1) {
        /* The note count of the level is unknown, so the floor cannot be
         * evaluated against the real formula. Promote to Perfect so the run
         * can still guarantee the target. */
        return 0;
    }

    int judged = perfect + good + bad + miss;
    int remaining = total_notes - judged;
    if (remaining < 0) remaining = 0;

    /* 1. Compute max achievable final score if we leave `incoming` untouched. */
    int cur_combo_keep = (incoming == 1) ? (prev_combo + 1) : 0;
    int cur_max_keep = prev_max_combo;
    if (cur_combo_keep > cur_max_keep) cur_max_keep = cur_combo_keep;
    long long max_keep = policy_max_achievable_score(
            perfect, good, cur_combo_keep, cur_max_keep, remaining, total_notes);

    /* 2. Compute max achievable final score if Bad/Miss is rescued to Good. */
    long long max_good = max_keep;
    if (incoming >= 2) {
        int combo_g = prev_combo + 1;
        if (combo_g < 1) combo_g = 1;
        int max_g = prev_max_combo;
        if (combo_g > max_g) max_g = combo_g;
        max_good = policy_max_achievable_score(
                perfect, good + 1, combo_g, max_g, remaining, total_notes);
    }

    /* 3. Hard rescue: keeping this note makes `floor` unreachable even with
     *    all remaining notes Perfect. Guarantee the floor (or best possible). */
    if (max_keep < (long long) floor) {
        if (incoming >= 2 && max_good >= (long long) floor) {
            return 1; /* cheapest rescue that still keeps the floor reachable */
        }
        return 0;     /* need Perfect (or best possible if floor is unreachable) */
    }

    /* 4. Headroom still exists: never silently promote Good; only soft-rescue
     *    Bad/Miss as the remaining slack tightens inside the soft zone. */
    if (incoming == 1) return 1;

    long long slack = max_keep - (long long) floor;
    int prob_bps = policy_soft_rescue_bps(floor, slack);
    if (prob_bps > 0 && (int) (roll_bps % 10000u) < prob_bps) {
        return (max_good >= (long long) floor) ? 1 : 0;
    }
    return incoming;
}

static inline int policy_floor_want(int floor, int total_notes, int prev_max_combo, int prev_combo,
                                    int perfect, int good, int bad, int miss, int incoming) {
    int judged = perfect + good + bad + miss;
    uint32_t roll = policy_state_roll(total_notes, judged, perfect, good, bad, miss, prev_combo, floor);
    return policy_floor_want_ex(floor, total_notes, prev_max_combo, prev_combo,
                                perfect, good, bad, miss, incoming, roll);
}

/* Pick the judgment an incoming note should really have had.
 * `total_notes` is the note count of the level, `prev_combo`/`prev_max_combo`
 * the combo values the game had before this note; both are only used by the
 * score floor guard. */
static inline int guard_apply_ex(int kind, int floor, int total_notes, int prev_max_combo, int prev_combo,
                                 int perfect, int good, int bad, int miss, int incoming,
                                 uint32_t roll_bps) {
    if (incoming < 0 || incoming > 3 || kind < 1 || kind > 3) return incoming;
    if (incoming == 0) return 0;
    if (kind == 1) return 0;                                   /* AP */
    if (kind == 2) return incoming >= 2 ? 1 : incoming;        /* FC */
    return policy_floor_want_ex(floor, total_notes, prev_max_combo, prev_combo,
                                perfect, good, bad, miss, incoming, roll_bps);
}

static inline int guard_apply(int kind, int floor, int total_notes, int prev_max_combo, int prev_combo,
                              int perfect, int good, int bad, int miss, int incoming) {
    int judged = perfect + good + bad + miss;
    uint32_t roll = policy_state_roll(total_notes, judged, perfect, good, bad, miss, prev_combo, floor);
    return guard_apply_ex(kind, floor, total_notes, prev_max_combo, prev_combo,
                          perfect, good, bad, miss, incoming, roll);
}

/* Apply a rescued judgment consistently to ScoreControl state.
 * Preserves combo, maxCombo, isAllPerfect (gold line), isFullCombo (blue line),
 * and undoes Good's early/late tally when promoted to Perfect.
 *
 * Returns true if the note was promoted. */
static inline bool apply_score_promotion_ex(
        int kind, int floor, int total_notes, int incoming,
        int *perfect, int *good, int *bad, int *miss,
        int *combo, int *max_combo, uint8_t *is_ap, uint8_t *is_fc,
        int *early, int *late,
        int prev_combo, int prev_max_combo, uint8_t prev_ap, uint8_t prev_fc,
        int prev_early, int prev_late,
        uint32_t roll_bps) {
    int want = guard_apply_ex(kind, floor, total_notes, prev_max_combo, prev_combo,
                              *perfect, *good, *bad, *miss, incoming, roll_bps);
    if (want == incoming) return false;

    int *slots[4] = {perfect, good, bad, miss};
    if (*slots[incoming] <= 0) return false;   /* nothing to rescue, counters stay untouched */
    (*slots[incoming])--;
    (*slots[want])++;

    if (incoming >= 2 && want <= 1) {
        /* Rescued from Bad/Miss -> Perfect/Good: the note is a real hit now,
         * so the combo streak stays unbroken and the peak combo is restored. */
        int next_combo = prev_combo + 1;
        if (next_combo < 1) next_combo = 1;
        *combo = next_combo;
        int peak = *max_combo;
        if (prev_max_combo > peak) peak = prev_max_combo;
        if (next_combo > peak) peak = next_combo;
        *max_combo = peak;
    }
    /* Blue (FC) and gold (Phi) lines follow the judgement counts, which is
     * what the result screen uses to pick the settlement symbol. */
    *is_fc = (uint8_t)((*bad + *miss) == 0 ? 1 : 0);
    *is_ap = (uint8_t)((*good + *bad + *miss) == 0 ? 1 : 0);
    if (incoming == 1 && want == 0) {
        /* Rescued from Good -> Perfect: undo Good's early/late bump. */
        *early = prev_early;
        *late = prev_late;
    }
    (void) prev_ap;
    (void) prev_fc;
    return true;
}

static inline bool apply_score_promotion(
        int kind, int floor, int total_notes, int incoming,
        int *perfect, int *good, int *bad, int *miss,
        int *combo, int *max_combo, uint8_t *is_ap, uint8_t *is_fc,
        int *early, int *late,
        int prev_combo, int prev_max_combo, uint8_t prev_ap, uint8_t prev_fc,
        int prev_early, int prev_late) {
    int judged = *perfect + *good + *bad + *miss;
    uint32_t roll = policy_state_roll(total_notes, judged, *perfect, *good, *bad, *miss, prev_combo, floor);
    return apply_score_promotion_ex(
            kind, floor, total_notes, incoming,
            perfect, good, bad, miss, combo, max_combo, is_ap, is_fc, early, late,
            prev_combo, prev_max_combo, prev_ap, prev_fc, prev_early, prev_late, roll);
}

/* Settlement symbol is derived by the game from the judgment counts.
 * 0 leave the counts, 1 Phi (all Perfect), 2 FC (no Bad, no Miss). */
static inline void force_symbol(int symbol, int *perfect, int *good, int *bad, int *miss) {
    if (symbol == 1) {
        int total = *perfect + *good + *bad + *miss;
        *perfect = total;
        *good = *bad = *miss = 0;
    } else if (symbol == 2) {
        *bad = 0;
        *miss = 0;
    }
}
#endif
