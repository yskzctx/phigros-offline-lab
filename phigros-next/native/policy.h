#ifndef PHIGROS_NEXT_POLICY_H
#define PHIGROS_NEXT_POLICY_H
#include <stdbool.h>
#include <stdint.h>

/* Judgments use the game's own numbering: 0 Perfect, 1 Good, 2 Bad, 3 Miss.
 * Protection never downgrades a note and never injects a touch.
 *   0 off   pass-through
 *   1 AP    any non-Perfect becomes Perfect
 *   2 FC    Bad and Miss become Good; Good stays Good
 *   3 score Bad and Miss become Good only while the running score is under the floor
 * The counts are the tallies after the game has already recorded this note. */
static inline int guard_apply(int kind, int floor, int perfect, int good, int bad, int miss, int incoming) {
    if (incoming < 0 || incoming > 3 || kind < 1 || kind > 3) return incoming;
    if (incoming == 0) return 0;
    if (kind == 1) return 0;
    if (kind == 2) return incoming >= 2 ? 1 : incoming;
    if (floor < 1 || incoming < 2) return incoming;
    int total = perfect + good + bad + miss;
    if (total < 1) return 1;
    long long points = (long long) perfect * 1000000LL + (long long) good * 650000LL;
    return points < (long long) floor * total ? 1 : incoming;
}

/* Apply a rescued judgment consistently to ScoreControl state.
 * Preserves combo, maxCombo, isAllPerfect (gold line), isFullCombo (blue line),
 * and undoes Good's early/late tally when promoted to Perfect.
 * Returns true if the note was promoted. */
static inline bool apply_score_promotion(
        int kind, int floor, int incoming,
        int *perfect, int *good, int *bad, int *miss,
        int *combo, int *max_combo, uint8_t *is_ap, uint8_t *is_fc,
        int *early, int *late,
        int prev_combo, uint8_t prev_ap, uint8_t prev_fc,
        int prev_early, int prev_late) {
    int want = guard_apply(kind, floor, *perfect, *good, *bad, *miss, incoming);
    if (want == incoming) return false;

    int *slots[4] = {perfect, good, bad, miss};
    if (*slots[incoming] <= 0) return false;
    (*slots[incoming])--;
    (*slots[want])++;

    if (incoming >= 2 && want <= 1) {
        /* Rescued from Bad/Miss -> Perfect/Good: restore combo streak and FC/AP line flags. */
        int next_combo = prev_combo + 1;
        *combo = next_combo;
        if (next_combo > *max_combo) *max_combo = next_combo;
        *is_fc = prev_fc;
        if (want == 0) {
            *is_ap = prev_ap;
        }
    } else if (incoming == 1 && want == 0) {
        /* Rescued from Good -> Perfect: keep AP gold line and undo Good's early/late bump. */
        *is_ap = prev_ap;
        *early = prev_early;
        *late = prev_late;
    }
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
