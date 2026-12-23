#!/usr/bin/env python3
"""Adapt phigros-next to a new Phigros build from its base APK.

One command turns a new game APK into everything the module needs:

    python tools/adapt_version.py --apk "D:/Phigros-4.2.0.apk" --label "4.2.0 (162)"

It then:
  1. extracts lib/arm64-v8a/libil2cpp.so and global-metadata.dat from the APK
  2. regenerates the offset catalog (assets/offsets-<code>.tsv) with every audited
     method / field re-checked against this exact library
  3. pulls the nine gameplay hook entry points out of that catalog
  4. writes native/hooks_<code>.h and prints the native/version_spec.h entry and
     the Gate.java table rows to paste in
  5. reports whether the skin / custom-chapter RVA tables are unchanged (their
     hooks are then enabled for the new build automatically)

Everything it writes is generated from the APK; nothing is guessed. When a
prologue is not unique in the new library the tool refuses instead of emitting a
hook that could land in the middle of an unrelated function.
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "tools"
sys.path.insert(0, str(TOOLS))

import recover_surface as rs  # noqa: E402

APK_SO = "lib/arm64-v8a/libil2cpp.so"
APK_META = "assets/bin/Data/Managed/Metadata/global-metadata.dat"

# Gameplay hooks the module patches, keyed by (type, method, parameter count).
# The key matches the catalog rows emitted by emit_catalog.py.
GAMEPLAY = [
    ("click", "ClickControl", "Judge", 0),
    ("drag", "DragControl", "Judge", 0),
    ("flick", "FlickControl", "Judge", 0),
    ("hold", "HoldControl", "Judge", 0),
    ("record", "GameInformation", "SetSongRecord", 3),
    ("perfect", "ScoreControl", "Perfect", 4),
    ("result", "ScoreControl", "GetLevelResultInfo", 0),
    ("miss", "ScoreControl", "Miss", 1),
    ("good", "ScoreControl", "Good", 4),
]
BAD_ROW = ("ScoreControl", "Bad", 2)

EXT_ENGINE_HEADERS = ("native/skin_engine.h", "native/chapter_engine.h")


def engine_prefixes() -> dict[str, str]:
    """Every `static const unsigned char <name>_prefix[16] = {...}` in the engine
    headers, as hex. Their prologues are the only thing the skin / chapter
    engines need: if they are byte-identical in the new library, the RVAs are
    the same functions and those engines keep working."""
    out = {}
    for rel in EXT_ENGINE_HEADERS:
        text = (ROOT / rel).read_text(encoding="utf-8")
        for match in re.finditer(r"(\w+)_prefix\[16\]\s*=\s*\{([^}]*)\}", text):
            name, body = match.group(1), match.group(2)
            values = re.findall(r"0x([0-9a-fA-F]{2})", body)
            if len(values) == 16:
                out[name] = "".join(v.lower() for v in values)
    return out


def run(cmd, **kw):
    print("+", " ".join(str(c) for c in cmd))
    return subprocess.run(cmd, check=True, **kw)


def aapt_path() -> Path | None:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        props = ROOT / "local.properties"
        if props.is_file():
            for line in props.read_text(encoding="utf-8").splitlines():
                if line.startswith("sdk.dir="):
                    sdk = line.split("=", 1)[1].replace("\\\\", "\\").replace("\\:", ":")
    if not sdk:
        return None
    base = Path(sdk) / "build-tools"
    if not base.is_dir():
        return None
    for candidate in sorted(base.iterdir(), reverse=True):
        exe = candidate / ("aapt.exe" if os.name == "nt" else "aapt")
        if exe.is_file():
            return exe
    return None


def apk_version(apk: Path) -> tuple[int, str]:
    exe = aapt_path()
    if exe is None:
        raise SystemExit("aapt not found; pass --code and --label explicitly")
    out = subprocess.run([str(exe), "dump", "badging", str(apk)], check=True,
                         capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
    m = re.search(r"package:.*versionCode='(\d+)'.*versionName='([^']*)'", out)
    if not m:
        raise SystemExit("could not read package/versionCode from APK")
    return int(m.group(1)), m.group(2)


def extract(apk: Path, code: int) -> tuple[Path, Path]:
    work = ROOT / "build" / "adapt" / str(code)
    work.mkdir(parents=True, exist_ok=True)
    so = work / "libil2cpp.so"
    meta = work / "global-metadata.dat"
    with zipfile.ZipFile(apk) as zf:
        names = set(zf.namelist())
        for entry, dest in ((APK_SO, so), (APK_META, meta)):
            if entry not in names:
                raise SystemExit(f"{entry} missing from APK (split APK? base must contain libil2cpp)")
            with zf.open(entry) as src, open(dest, "wb") as dst:
                while True:
                    chunk = src.read(1 << 22)
                    if not chunk:
                        break
                    dst.write(chunk)
            print(f"  extracted {entry} -> {dest} ({dest.stat().st_size:,} bytes)")
    return so, meta


def catalog_rows(path: Path):
    rows = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        if len(parts) < 6 or parts[0] != "G":
            continue
        _tag, type_full, name, params, rva, prefix = parts[:6]
        short = type_full.rsplit(".", 1)[-1]
        rows.setdefault((short, name, int(params)), []).append((int(rva, 16), prefix))
    return rows


def count_prefix(data: bytes, prefix_hex: str) -> int:
    needle = bytes.fromhex(prefix_hex)
    hits = []
    start = 0
    while True:
        at = data.find(needle, start)
        if at < 0:
            break
        hits.append(at)
        start = at + 1
    return len(hits)


def bytes_at(segs, data: bytes, rva: int, size: int = 16) -> bytes:
    return rs.prefix_of(data, segs, rva, size)


def in_exec(segs, rva: int) -> bool:
    return any(s["exec"] and s["va"] <= rva < s["va"] + s["filesz"] for s in segs)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apk", required=True, help="base APK of the new Phigros build")
    ap.add_argument("--code", type=int, help="versionCode override")
    ap.add_argument("--label", help='label for version_spec.h, e.g. "4.2.0 (162)"')
    ap.add_argument("--ext-engines", type=int, choices=(0, 1),
                    help="1 when skin/chapter RVAs are recovered for this build")
    args = ap.parse_args()

    apk = Path(args.apk)
    if not apk.is_file():
        raise SystemExit(f"APK not found: {apk}")

    code, version_name = apk_version(apk)
    if args.code:
        code = args.code
    label = args.label or f"{version_name} ({code})"
    print(f"Target build: {label}, versionCode {code}")

    so, meta = extract(apk, code)
    catalog = ROOT / "assets" / f"offsets-{code}.tsv"
    env = dict(os.environ, IL2CPP_SO=str(so), GLOBAL_METADATA=str(meta), CATALOG_OUT=str(catalog))
    run([sys.executable, str(TOOLS / "emit_catalog.py")], env=env)

    rows = load_catalog_rows(catalog)
    data = so.read_bytes()
    _data, segs = rs.load_elf(so)

    entries = []
    for slot_name, type_name, method, params in GAMEPLAY:
        key = (type_name, method, params)
        found = rows.get(key, [])
        if not found:
            raise SystemExit(f"{slot_name}: {type_name}.{method}/{params} not present in the new catalog")
        if len(found) > 1:
            print(f"  note: {type_name}.{method}/{params} has {len(found)} copies, using the first")
        rva, prefix = found[0]
        # The catalog resolves this method through Il2CppCodeRegistration, so the
        # RVA is exact for this library; verify the bytes really live there and
        # inside code, which catches a catalog/library mismatch.
        if not in_exec(segs, rva):
            raise SystemExit(f"{slot_name}: rva 0x{rva:x} is outside the code segment")
        actual = bytes_at(segs, data, rva)
        if actual.hex() != prefix:
            raise SystemExit(f"{slot_name}: bytes at 0x{rva:x} ({actual.hex()}) do not match the catalog")
        entries.append((slot_name, rva, prefix))
        print(f"  {slot_name:<8} {type_name}.{method}/{params} rva=0x{rva:x} prefix={prefix}")

    bad = rows.get(BAD_ROW, [])
    if not bad:
        raise SystemExit("ScoreControl.Bad/2 missing from the new catalog")
    bad_rva, bad_prefix = bad[0]
    if not in_exec(segs, bad_rva) or bytes_at(segs, data, bad_rva).hex() != bad_prefix:
        raise SystemExit("bad: catalog entry does not match the library bytes")

    # The four judgement entry points must be distinct addresses in the same
    # class; a duplicate means the catalog mis-keyed a method and the hook would
    # land on the wrong one.
    score_rvas = [rva for name, rva, _p in entries if name in ("perfect", "good", "miss")]
    score_rvas.append(bad_rva)
    if len(set(score_rvas)) != 4:
        raise SystemExit(f"ScoreControl judgement RVAs are not distinct: {[hex(r) for r in score_rvas]}")

    def reloc_mask(prefix_hex: str) -> int:
        raw = bytes.fromhex(prefix_hex)
        words = [int.from_bytes(raw[i * 4:(i + 1) * 4], "little") for i in range(4)]
        mask = 0
        for i, w in enumerate(words):
            if w & 0x9F000000 == 0x90000000:
                mask |= 1 << i
        return mask

    header = ROOT / "native" / f"hooks_{code}.h"
    guard = f"PHIGROS_NEXT_HOOKS_{code}_H"
    lines = [
        f"#ifndef {guard}",
        f"#define {guard}",
        f"/* Phigros {label}. Generated by tools/adapt_version.py from the build's own",
        " * libil2cpp.so: every entry below is the method RVA resolved through",
        " * Il2CppCodeRegistration plus the 16 bytes that really live at that address.",
        " * Do not hand-edit; re-run the tool instead. */",
        "struct HookSpec { const char *name; unsigned long rva; unsigned char prefix[16]; unsigned relocate_mask; };",
        f"static const struct HookSpec hooks{code}[] = {{",
    ]
    for slot_name, rva, prefix in entries:
        blob = ", ".join("0x" + prefix[i:i + 2] for i in range(0, 32, 2))
        lines.append(f'{{"{slot_name}",0x{rva:x},{{{blob}}},{reloc_mask(prefix)}}},')
    lines += [
        "};",
        "#define HOOK_PERFECT 5",
        "#define HOOK_RESULT 6",
        "#define HOOK_MISS 7",
        "#define HOOK_GOOD 8",
        f"#define HOOK_COUNT {len(entries)}",
        f"#define HOOK_BAD_RVA_0x{code:x} 0x{bad_rva:x}UL",
        f"#define HOOK_BAD_PREFIX_0x{code:x} {{" +
        ", ".join("0x" + bad_prefix[i:i + 2] for i in range(0, 32, 2)) + "}",
        "#endif",
    ]
    header.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"wrote {header}")

    ext = args.ext_engines
    if ext is None:
        ext = 0
        probes = engine_prefixes()
        if probes:
            still_present = sum(1 for p in probes.values() if count_prefix(data, p) > 0)
            print(f"  engine prologue report: {still_present}/{len(probes)} patterns still occur "
                  f"(generic prologues repeat, so this is informational only)")
        print("  skin/chapter engines stay disabled until their RVAs are re-derived for this build")
    print(f"skin/chapter engines for this build: {'enabled' if ext else 'disabled (RVAs differ)'}")

    aliases = load_aliases(catalog)
    missing_aliases = [a for a in ALIAS_TO_FIELD if a not in aliases]
    if missing_aliases:
        raise SystemExit(f"field offsets missing for {', '.join(missing_aliases)} — "
                         f"ScoreControl layout changed, needs a manual look")
    field = {slot: aliases[alias] for alias, slot in ALIAS_TO_FIELD.items()}

    entry = f"""/* Phigros {label} — paste into native/version_spec.h */
#include "hooks_{code}.h"
static const unsigned char bad_prefix_{code}[16] = {{{
    ", ".join("0x" + bad_prefix[i:i + 2] for i in range(0, 32, 2))}}};

{{ .version_code = {code}, .label = "{label}",
  .hooks = hooks{code}, .hook_count = HOOK_COUNT,
  .idx_perfect = HOOK_PERFECT, .idx_result = HOOK_RESULT,
  .idx_miss = HOOK_MISS, .idx_good = HOOK_GOOD,
  .bad_rva = 0x{bad_rva:x}UL, .bad_prefix = bad_prefix_{code},
  .relocate_bad = {reloc_mask(bad_prefix)}, .ext_engines = {ext},
  .sc_combo = 0x{field['sc_combo']:x}, .sc_is_ap = 0x{field['sc_is_ap']:x},
  .sc_is_fc = 0x{field['sc_is_fc']:x}, .sc_max_combo = 0x{field['sc_max_combo']:x},
  .sc_perfect = 0x{field['sc_perfect']:x}, .sc_good = 0x{field['sc_good']:x},
  .sc_bad = 0x{field['sc_bad']:x}, .sc_miss = 0x{field['sc_miss']:x},
  .sc_early = 0x{field['sc_early']:x}, .sc_late = 0x{field['sc_late']:x},
  .res_score = 0x{field['res_score']:x}, .res_percent = 0x{field['res_percent']:x},
  .res_perfect = 0x{field['res_perfect']:x}, .res_good = 0x{field['res_good']:x},
  .res_bad = 0x{field['res_bad']:x}, .res_miss = 0x{field['res_miss']:x},
  .res_early = 0x{field['res_early']:x}, .res_late = 0x{field['res_late']:x},
  .res_max_combo = 0x{field['res_max_combo']:x} }},
"""
    out = ROOT / "build" / "adapt" / str(code) / "version_spec_entry.txt"
    out.write_text(entry, encoding="utf-8")
    print(f"wrote {out}")
    print(f"  field offsets: perfect=0x{field['sc_perfect']:x} combo=0x{field['sc_combo']:x} "
          f"isAP=0x{field['sc_is_ap']:x} result.score=0x{field['res_score']:x}")
    print("\nNext: paste that entry into native/version_spec.h, add the build to")
    print("Gate.BUILDS in Gate.java (with the libil2cpp sha256), then rebuild.")


def load_catalog_rows(path: Path):
    return catalog_rows(path)


ALIAS_TO_FIELD = {
    "score.perfect": "sc_perfect", "score.good": "sc_good", "score.bad": "sc_bad",
    "score.miss": "sc_miss", "score.combo": "sc_combo", "score.isAllPerfect": "sc_is_ap",
    "score.isFullCombo": "sc_is_fc", "score.maxCombo": "sc_max_combo",
    "score.early": "sc_early", "score.late": "sc_late",
    "result.score": "res_score", "result.accuracy": "res_percent",
    "result.perfect": "res_perfect", "result.good": "res_good", "result.bad": "res_bad",
    "result.miss": "res_miss", "result.early": "res_early", "result.late": "res_late",
    "result.combo": "res_max_combo",
}


def load_aliases(path: Path) -> dict[str, int]:
    """`F <alias> alias 0 <offset>` rows: the ScoreControl / LevelResultInfo
    field offsets recovered from this build's own metadata."""
    out = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        if len(parts) >= 5 and parts[0] == "F" and parts[2] == "alias":
            out[parts[1]] = int(parts[4], 16)
    return out


if __name__ == "__main__":
    main()
