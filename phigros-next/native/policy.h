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
 *                  (N = the note count of the level) - never with a per-note
 *                  ratio - so the number the user types is the number the run
 *                  has to reach.
 *                  A Bad/Miss is rescued to Good (the cheapest rescue) and to
 *                  Perfect while the run does not yet hold enough Perfect
 *                  notes to carry the floor.  A Good is promoted to Perfect
 *                  for the same reason, otherwise the floor could never be
 *                  reached on a run that is mostly Good.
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

/* Number of Perfect notes the run needs so that the final score reaches
 * `floor`, given the combo the run is going to reach.
 *
 * While the score floor guard is active every Bad/Miss is rescued to at least
 * Good, so a finished run holds p Perfect and (N - p) Good notes and
 *     score = 585000 + 315000 * p / N + 100000 * combo_end / N
 * `combo_end` is the largest combo the run can still reach. */
static inline int policy_required_perfects(int floor, int total_notes, long long combo_end) {
    if (floor <= 0 || total_notes < 1) return 0;
    long long need = (long long) (floor - POLICY_SCORE_GOOD_BASE) * (long long) total_notes
                   - (long long) POLICY_SCORE_COMBO * combo_end;
    if (need <= 0) return 0;
    long long req = (need + POLICY_SCORE_PERFECT_OVER_GOOD - 1) / POLICY_SCORE_PERFECT_OVER_GOOD;
    if (req > total_notes) req = total_notes;   /* beyond N the floor is unreachable */
    return (int) req;
}

/* Decide how far an incoming note has to be promoted so the final score can
 * still reach `floor`.
 *
 * The counts are the post-judgement tallies (the incoming note is already
 * included).  `combo` and `max_combo` are the values from *before* this note,
 * because the game has already broken the combo when the hook runs.
 *
 * The guard cannot see the rest of the level, so it protects the floor
 * against the worst case: every note still to come may come out Good.  A
 * rescue therefore has to be a Perfect while the run does not yet hold enough
 * Perfect notes to carry the floor on its own; from then on a Good - the
 * cheapest rescue - is enough.
 *
 * Returns the wanted judgment: 0 (Perfect) or the unchanged incoming value. */
static inline int policy_floor_want(int floor, int total_notes, int max_combo, int combo,
                                     int perfect, int good, int bad, int miss, int incoming) {
    if (floor < 1) return incoming;
    if (total_notes < 1) {
        /* The note count of the level is unknown, so the floor cannot be
         * verified against the real formula.  Promote to Perfect, the only
         * judgement that maximises the final score (1,000,000). */
        return 0;
    }
    int judged = perfect + good + bad + miss;
    int remaining = total_notes - judged;
    if (remaining < 0) remaining = 0;
    /* The rescued note continues the streak, every note after it adds one. */
    long long combo_end = (long long) combo + 1 + (long long) remaining;
    if (combo_end > total_notes) combo_end = total_notes;
    if (max_combo > combo_end) combo_end = max_combo;
    int required = policy_required_perfects(floor, total_notes, combo_end);
    if (perfect >= required) {
        /* The Perfect notes the run holds already carry the floor: rescue
         * Bad/Miss to Good (cheapest) and leave a Good alone. */
        return (incoming >= 2) ? 1 : incoming;
    }
    /* The run still needs Perfect notes to reach the floor. */
    return 0;
}

/* Pick the judgment an incoming note should really have had.
 * `total_notes` is the note count of the level, `combo`/`max_combo` the combo
 * values the game had before this note; both are only used by the score
 * floor guard. */
static inline int guard_apply(int kind, int floor, int total_notes, int max_combo, int combo,
                              int perfect, int good, int bad, int miss, int incoming) {
    if (incoming < 0 || incoming > 3 || kind < 1 || kind > 3) return incoming;
    if (incoming == 0) return 0;
    if (kind == 1) return 0;                                   /* AP */
    if (kind == 2) return incoming >= 2 ? 1 : incoming;        /* FC */
    return policy_floor_want(floor, total_notes, max_combo, combo,
                              perfect, good, bad, miss, incoming);
}

/* Apply a rescued judgment consistently to ScoreControl state.
 * Preserves combo, maxCombo, isAllPerfect (gold line), isFullCombo (blue line),
 * and undoes Good's early/late tally when promoted to Perfect.
 *
 * `prev_combo`/`prev_max_combo` are the combo values from before the note was
 * judged: the game has already broken the combo when the hook runs, so they
 * are the only reliable source for the streak that has to be restored - the
 * game only ever raises maxCombo, it never lowers it.
 *
 * Returns true if the note was promoted. */
static inline bool apply_score_promotion(
        int kind, int floor, int total_notes, int incoming,
        int *perfect, int *good, int *bad, int *miss,
        int *combo, int *max_combo, uint8_t *is_ap, uint8_t *is_fc,
        int *early, int *late,
        int prev_combo, int prev_max_combo, uint8_t prev_ap, uint8_t prev_fc,
        int prev_early, int prev_late) {
    int want = guard_apply(kind, floor, total_notes, prev_max_combo, prev_combo,
                           *perfect, *good, *bad, *miss, incoming);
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
