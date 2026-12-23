package com.phigros.next;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Lazy on-demand catalog of Phigros 4.1.0 (161) verified method RVAs,
 * Unity icall wrappers, field byte offsets, and 16-byte prologues.
 *
 * Never parsed during startup or during a judgment; reads from the module's own
 * APK via ModuleAssets so Xposed hooks inside Phigros always find offsets-161.tsv.
 */
public final class Catalog {
    private static volatile boolean loaded;
    private static Map<String, int[]> gameMethods;
    private static Map<String, int[]> asmMethods;
    private static Map<String, int[]> unityIcalls;
    private static Map<String, Integer> fields;
    private static Map<Integer, String> prefixes;
    private static int[] cachedStats;

    private Catalog() {}

    /** Assembly-CSharp method lookup by type (or ns.type) and method name. */
    public static int[] game(Context context, String type, String name) {
        ensure(context);
        int[] found = gameMethods.get(type + "\n" + name);
        return found == null ? new int[0] : found.clone();
    }

    /** Multi-assembly method lookup (e.g. "Storage.dll", "UnityEngine.UI.dll"). */
    public static int[] method(Context context, String assembly, String type, String name) {
        ensure(context);
        if ("Assembly-CSharp.dll".equals(assembly)) {
            return game(context, type, name);
        }
        int[] found = asmMethods.get(assembly + "\n" + type + "\n" + name);
        return found == null ? new int[0] : found.clone();
    }

    /** Unity icall wrapper lookup by signature string (e.g. "UnityEngine.Sprite::get_texture()"). */
    public static int[] unity(Context context, String signature) {
        ensure(context);
        int[] found = unityIcalls.get(signature);
        return found == null ? new int[0] : found.clone();
    }

    /** Field byte offset by short alias (e.g. "score.combo") or "Type.fieldName" (e.g. "ScoreControl._combo"). */
    public static int field(Context context, String key) {
        ensure(context);
        Integer found = fields.get(key);
        return found == null ? -1 : found;
    }

    /** Field byte offset by type and field name. */
    public static int field(Context context, String type, String fieldName) {
        return field(context, type + "." + fieldName);
    }

    /** Expected 16-byte prologue for a cataloged RVA (for Native.probePrologue), or null. */
    public static byte[] prologue(Context context, int rva) {
        ensure(context);
        String hex = prefixes.get(rva);
        if (hex == null || hex.length() < 8 || (hex.length() & 1) != 0) return null;
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /** Optional background pre-warm for callers that want zero first-query latency. */
    public static void warm(Context context) { ensure(context); }

    /** Returns {gameMethods, otherAssemblyMethods, unityIcalls, fields}. */
    public static int[] stats(Context context) {
        ensure(context);
        return cachedStats.clone();
    }

    /** Lightweight keyword search across game methods, icalls, and fields for diagnostics UI. */
    public static ArrayList<String> search(Context context, String query, int limit) {
        ensure(context);
        ArrayList<String> out = new ArrayList<String>();
        if (query == null) return out;
        String q = query.trim().toLowerCase();
        if (q.isEmpty() || limit <= 0) return out;
        for (Map.Entry<String, int[]> e : gameMethods.entrySet()) {
            String key = e.getKey().replace('\n', '.');
            if (key.toLowerCase().contains(q)) {
                out.add("[G] " + key + "  @  0x" + Integer.toHexString(e.getValue()[0]));
                if (out.size() >= limit) return out;
            }
        }
        for (Map.Entry<String, Integer> e : fields.entrySet()) {
            if (e.getKey().toLowerCase().contains(q)) {
                out.add("[F] " + e.getKey() + "  +0x" + Integer.toHexString(e.getValue()));
                if (out.size() >= limit) return out;
            }
        }
        for (Map.Entry<String, int[]> e : unityIcalls.entrySet()) {
            if (e.getKey().toLowerCase().contains(q)) {
                out.add("[U] " + e.getKey() + "  @  0x" + Integer.toHexString(e.getValue()[0]));
                if (out.size() >= limit) return out;
            }
        }
        for (Map.Entry<String, int[]> e : asmMethods.entrySet()) {
            String key = e.getKey().replace('\n', ' ');
            if (key.toLowerCase().contains(q)) {
                out.add("[M] " + key + "  @  0x" + Integer.toHexString(e.getValue()[0]));
                if (out.size() >= limit) return out;
            }
        }
        return out;
    }

    /** Parse from an explicit InputStream (for standalone tests). */
    public static synchronized void loadFromStream(InputStream stream) throws Exception {
        Map<String, ArrayList<Integer>> games = new HashMap<String, ArrayList<Integer>>(4096);
        Map<String, ArrayList<Integer>> others = new HashMap<String, ArrayList<Integer>>(16384);
        Map<String, ArrayList<Integer>> unities = new HashMap<String, ArrayList<Integer>>(4096);
        Map<String, Integer> fieldMap = new HashMap<String, Integer>(8192);
        Map<Integer, String> prefixMap = new HashMap<Integer, String>(20480);

        int gCount = 0, mCount = 0, uCount = 0, fCount = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8), 32768)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                String[] part = line.split("\t", -1);
                if (part.length < 5) continue;
                String tag = part[0];
                int addr = (int) Long.parseLong(part[4].substring(2), 16);
                if ("G".equals(tag)) {
                    add(games, part[1] + "\n" + part[2], addr);
                    if (part.length >= 6 && !part[5].isEmpty()) prefixMap.put(addr, part[5]);
                    gCount++;
                } else if ("M".equals(tag)) {
                    String asm = part.length >= 7 ? part[6] : "";
                    add(others, asm + "\n" + part[1] + "\n" + part[2], addr);
                    if (part.length >= 6 && !part[5].isEmpty()) prefixMap.put(addr, part[5]);
                    mCount++;
                } else if ("U".equals(tag)) {
                    add(unities, part[1], addr);
                    if (part.length >= 6 && !part[5].isEmpty()) prefixMap.put(addr, part[5]);
                    uCount++;
                } else if ("F".equals(tag)) {
                    fieldMap.put(part[1], addr);
                    fCount++;
                }
            }
        }
        gameMethods = freeze(games);
        asmMethods = freeze(others);
        unityIcalls = freeze(unities);
        fields = fieldMap;
        prefixes = prefixMap;
        cachedStats = new int[] {gCount, mCount, uCount, fCount};
        loaded = true;
    }

    private static void ensure(Context context) {
        if (loaded) return;
        synchronized (Catalog.class) {
            if (loaded) return;
            // Pick the offset catalog matching the installed game build; fall back
            // through the known builds so diagnostics still work if one is absent.
            int code = TargetGame.versionCode(context);
            String[] candidates = { "offsets-" + code + ".tsv", "offsets-163.tsv", "offsets-161.tsv" };
            boolean ok = false;
            for (String name : candidates) {
                try (InputStream in = ModuleAssets.open(context, name)) {
                    loadFromStream(in);
                    ok = true;
                    break;
                } catch (Exception ignored) {
                    // try next candidate
                }
            }
            if (!ok) {
                gameMethods = new HashMap<String, int[]>();
                asmMethods = new HashMap<String, int[]>();
                unityIcalls = new HashMap<String, int[]>();
                fields = new HashMap<String, Integer>();
                prefixes = new HashMap<Integer, String>();
                cachedStats = new int[] {0, 0, 0, 0};
                loaded = true;
            }
        }
    }

    private static void add(Map<String, ArrayList<Integer>> into, String key, int address) {
        ArrayList<Integer> list = into.get(key);
        if (list == null) {
            list = new ArrayList<Integer>(2);
            into.put(key, list);
        }
        list.add(address);
    }

    private static Map<String, int[]> freeze(Map<String, ArrayList<Integer>> source) {
        Map<String, int[]> out = new HashMap<String, int[]>(source.size() * 4 / 3 + 1);
        for (Map.Entry<String, ArrayList<Integer>> entry : source.entrySet()) {
            ArrayList<Integer> list = entry.getValue();
            int[] values = new int[list.size()];
            for (int i = 0; i < values.length; i++) values[i] = list.get(i);
            out.put(entry.getKey(), values);
        }
        return out;
    }
}
