package com.phigros.next;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Phigros 4.1.0 B27 + AP3 RKS calculator and target-RKS score solver.
 *
 * Charts whose difficulty constant is blank/NaN in chart-catalog.tsv are kept
 * for unlocking but cleanly excluded from RKS arithmetic.
 */
public strictfp final class RksEngine {
    public static final class Chart {
        public final String key;
        public final float difficulty;

        public Chart(String key, float difficulty) {
            this.key = key;
            this.difficulty = difficulty;
        }
    }

    public static final class Record {
        public final Chart chart;
        public float accuracy;
        public int score;
        public boolean ap;
        public int combo;

        public Record(Chart chart, float accuracy, boolean ap) {
            this.chart = chart;
            this.accuracy = accuracy;
            this.ap = ap;
        }

        public String toJson() {
            return "{\"s\":" + score + ",\"a\":" + Float.toString(accuracy) + ",\"c\":" + combo + "}";
        }
    }

    private RksEngine() {}

    /** Parse chart-catalog.tsv into Chart entries (blank difficulty -> Float.NaN). */
    public static List<Chart> parseCatalog(InputStream stream) throws IOException {
        List<Chart> out = new ArrayList<Chart>(1100);
        Set<String> seen = new HashSet<String>(2048);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8), 16384)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                String[] part = line.split("\t", -1);
                if (part.length < 2) throw new IOException("谱面定数目录格式错误");
                String key = part[0].trim();
                if (key.isEmpty()) continue;
                if (!seen.add(key)) throw new IOException("谱面目录存在重复条目：" + key);
                String rawDiff = part[1].trim();
                float diff = rawDiff.isEmpty() ? Float.NaN : Float.parseFloat(rawDiff);
                if (!Float.isNaN(diff) && (!Float.isFinite(diff) || diff <= 0f || diff > 100f)) {
                    throw new IOException("谱面定数超出合理范围：" + key);
                }
                out.add(new Chart(key, diff));
            }
        }
        if (out.isEmpty()) throw new IOException("谱面定数目录为空");
        return out;
    }

    public static float contribution(float difficulty, float accuracy) {
        if (Float.isNaN(difficulty) || accuracy <= 70f) return 0f;
        float ratio = (accuracy - 55f) / 45f;
        return ratio * ratio * difficulty;
    }

    public static float calculate(List<Record> records) {
        ArrayList<Float> best = new ArrayList<Float>(records.size());
        ArrayList<Float> phi = new ArrayList<Float>(32);
        for (Record r : records) {
            if (Float.isNaN(r.chart.difficulty)) continue;
            if (r.accuracy > 70f) best.add(contribution(r.chart.difficulty, r.accuracy));
            if (Math.abs(r.accuracy - 100f) < 0.0001f) phi.add(r.chart.difficulty);
        }
        Collections.sort(best, Collections.reverseOrder());
        Collections.sort(phi, Collections.reverseOrder());
        float sum = 0f;
        float apSum = 0f;
        for (int i = 0; i < Math.min(27, best.size()); i++) sum += best.get(i);
        for (int i = 0; i < Math.min(3, phi.size()); i++) apSum += phi.get(i);
        return (sum + apSum) / 30f;
    }

    public static List<Chart> knownDifficulty(List<Chart> charts) {
        List<Chart> out = new ArrayList<Chart>(charts.size());
        for (Chart c : charts) {
            if (!Float.isNaN(c.difficulty)) out.add(c);
        }
        return out;
    }

    public static float maximumRks(List<Chart> charts) {
        List<Chart> known = knownDifficulty(charts);
        ArrayList<Record> all = new ArrayList<Record>(known.size());
        for (Chart c : known) all.add(new Record(c, 100f, true));
        return calculate(all);
    }

    public static float minimumPositiveRks(List<Chart> charts) {
        float min = Float.POSITIVE_INFINITY;
        for (Chart c : knownDifficulty(charts)) {
            if (c.difficulty < min) min = c.difficulty;
        }
        return Float.isFinite(min) ? min / 270f : 0f;
    }

    public static List<Record> allAp(List<Chart> charts) {
        ArrayList<Record> out = new ArrayList<Record>(charts.size());
        for (Chart c : charts) {
            Record r = new Record(c, 100f, true);
            r.score = 1000000;
            r.combo = 1;
            out.add(r);
        }
        return out;
    }

    /** Generate a realistic record set whose B27+AP3 RKS matches target within 0.00004. */
    public static List<Record> generateForTarget(List<Chart> allCharts, float target) {
        List<Chart> charts = knownDifficulty(allCharts);
        float maximum = maximumRks(charts);
        float shownMaximum = Math.round(maximum * 100f) / 100f;
        if (charts.size() < 30 || !Float.isFinite(target) || target < 0f || target > shownMaximum) {
            throw new IllegalArgumentException("目标 RKS 超出当前版本可达范围 (0 ~ " + shownMaximum + ")");
        }
        if (target >= (float) (Math.floor(maximum * 10000.0) / 10000.0)) {
            return allAp(allCharts);
        }
        if (target == 0f) {
            ArrayList<Record> zero = new ArrayList<Record>(allCharts.size());
            for (Chart c : allCharts) {
                Record r = new Record(c, 0f, false);
                r.score = 0;
                r.combo = 0;
                zero.add(r);
            }
            return zero;
        }
        if (target < minimumPositiveRks(charts)) {
            throw new IllegalArgumentException("该低 RKS 在真实公式中不可达");
        }

        ArrayList<Chart> sorted = new ArrayList<Chart>(charts);
        Collections.sort(sorted, new Comparator<Chart>() {
            public int compare(Chart a, Chart b) {
                return Float.compare(b.difficulty, a.difficulty);
            }
        });

        if (target < 2f) {
            float need = target * 30f;
            float capacity = 0f;
            Set<String> active = new HashSet<String>();
            if (need <= sorted.get(0).difficulty) {
                Chart one = sorted.get(0);
                for (Chart c : sorted) {
                    if (c.difficulty >= need) one = c;
                }
                active.add(one.key);
                capacity = one.difficulty;
            } else {
                for (Chart c : sorted) {
                    active.add(c.key);
                    capacity += c.difficulty;
                    if (capacity >= need) break;
                }
            }
            float acc = (float) Math.min(99.9998, Math.max(70.00001, 55.0 + 45.0 * Math.sqrt(need / capacity)));
            ArrayList<Record> low = new ArrayList<Record>(charts.size());
            for (Chart c : charts) {
                low.add(new Record(c, active.contains(c.key) ? acc : (float) (54.0 + 15.0 * variation(c.key + "low")), false));
            }
            if (Math.abs(calculate(low) - target) > 0.00004f) {
                throw new IllegalArgumentException("该低 RKS 在真实公式中不可达");
            }
            finishScores(low);
            return low;
        }

        Set<String> fixed = new HashSet<String>();
        int phi = 0;
        for (Chart c : sorted) {
            if (c.difficulty <= target || target >= 16.9f) {
                fixed.add(c.key);
                if (++phi == 3) break;
            }
        }
        for (Chart c : charts) {
            if (c.difficulty <= target - 1.4f && variation(c.key + "phi") < 0.16) {
                fixed.add(c.key);
            }
        }
        for (Chart c : sorted) {
            if (calculate(profile(charts, fixed, target, 16.0)) >= target) break;
            fixed.add(c.key);
        }

        double lo = 0.0, hi = 16.0;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) * 0.5;
            if (calculate(profile(charts, fixed, target, mid)) <= target) lo = mid;
            else hi = mid;
        }
        List<Record> result = profile(charts, fixed, target, lo);

        for (int pass = 0; pass < 4 && Math.abs(calculate(result) - target) > 0.00001f; pass++) {
            float before = calculate(result);
            if (before > target) break;
            ArrayList<Record> best = new ArrayList<Record>(result);
            Collections.sort(best, new Comparator<Record>() {
                public int compare(Record a, Record b) {
                    return Float.compare(
                            contribution(b.chart.difficulty, b.accuracy),
                            contribution(a.chart.difficulty, a.accuracy));
                }
            });
            Record tune = null;
            float room = 0f;
            for (int i = 0; i < Math.min(27, best.size()); i++) {
                Record r = best.get(i);
                float head = contribution(r.chart.difficulty, 99.9998f) - contribution(r.chart.difficulty, r.accuracy);
                if (!r.ap && r.accuracy > 70f && head > room) {
                    tune = r;
                    room = head;
                }
            }
            if (tune == null) break;
            float a = tune.accuracy, b = 99.9998f;
            for (int i = 0; i < 40; i++) {
                float mid = (a + b) * 0.5f;
                tune.accuracy = mid;
                if (calculate(result) < target) a = mid;
                else b = mid;
            }
            tune.accuracy = a;
            float errA = Math.abs(calculate(result) - target);
            tune.accuracy = b;
            if (Math.abs(calculate(result) - target) > errA) tune.accuracy = a;
        }

        if (Math.abs(calculate(result) - target) > 0.00004f) {
            throw new IllegalArgumentException("目标 RKS 无法按真实公式精确生成，请微调小数");
        }
        finishScores(result);
        return result;
    }

    private static double variation(String s) {
        return (Integer.toUnsignedLong(s.hashCode()) % 10007L) / 10007.0;
    }

    private static List<Record> profile(List<Chart> charts, Set<String> fixed, float target, double scale) {
        ArrayList<Record> result = new ArrayList<Record>(charts.size());
        for (Chart c : charts) {
            boolean ap = fixed.contains(c.key);
            float acc;
            if (ap) {
                acc = 100f;
            } else {
                double potential = Math.min(c.difficulty, Math.max(0.0, target + 0.7)) * (0.93 + 0.07 * variation(c.key));
                double rks = Math.min(c.difficulty, scale * potential);
                acc = (float) Math.min(99.9998, 55.0 + 45.0 * Math.sqrt(rks / c.difficulty));
                if (acc <= 70f) acc = (float) (54.0 + 15.0 * variation(c.key + "low"));
            }
            result.add(new Record(c, acc, ap));
        }
        return result;
    }

    private static void finishScores(List<Record> records) {
        for (Record r : records) {
            if (r.ap) {
                r.score = 1000000;
                r.combo = 1;
            } else {
                boolean fc = r.accuracy >= 92f && variation(r.chart.key + "fc") < 0.2;
                float comboRatio = fc ? 1f : (float) Math.max(0.2, 0.65 + 0.34 * variation(r.chart.key + "combo"));
                r.score = Math.min(999999, Math.max(0, Math.round(9000f * r.accuracy + 100000f * comboRatio)));
                r.combo = fc ? 1 : 0;
            }
        }
    }
}
