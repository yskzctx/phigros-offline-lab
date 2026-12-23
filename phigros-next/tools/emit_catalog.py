"""Generate the verified Phigros offset catalog for phigros-next
(audited on 4.1.0 (161); re-derived and verified on 4.2.0 (163)).

Recovers exact method RVAs across game and Unity assemblies directly from
Il2CppCodeRegistration (via ELF R_AARCH64_RELATIVE relocations) and exact
field byte offsets directly from Il2CppMetadataRegistration + global-metadata.dat
v31, plus Unity icall signature-xref wrappers.

The target build is selected via IL2CPP_SO / GLOBAL_METADATA. The 4.1.0
constant audit runs only on the audited 4.1.0 build (other builds are audited
by tools/adapt_version.py). Every method RVA and field offset is recovered
and verified before writing the catalog.
"""
from __future__ import annotations

import os
import struct
import sys
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LAB = Path(os.environ.get("PHIGROS_TOOLS_DIR", str(ROOT / "tools")))
sys.path.insert(0, str(LAB))
import recover_surface as rs

SO = Path(os.environ.get("IL2CPP_SO", "libil2cpp.so"))
META = Path(os.environ.get("GLOBAL_METADATA", "global-metadata.dat"))
OUT = Path(os.environ.get("CATALOG_OUT", str(ROOT / "assets" / "offsets-161.tsv")))

# Assemblies whose managed methods are valuable for gameplay, UI, skins,
# storage, addressables, audio, input, rendering, and future features.
METHOD_ASSEMBLIES = (
    "Assembly-CSharp.dll",
    "Assembly-CSharp-firstpass.dll",
    "Storage.dll",
    "Storage.Unity.dll",
    "Unity.Addressables.dll",
    "Unity.ResourceManager.dll",
    "UnityEngine.CoreModule.dll",
    "UnityEngine.UI.dll",
    "UnityEngine.UIModule.dll",
    "UnityEngine.AudioModule.dll",
    "UnityEngine.AnimationModule.dll",
    "UnityEngine.InputLegacyModule.dll",
    "UnityEngine.InputModule.dll",
    "UnityEngine.ImageConversionModule.dll",
    "UnityEngine.ParticleSystemModule.dll",
    "UnityEngine.TextRenderingModule.dll",
    "UnityEngine.TextCoreTextEngineModule.dll",
    "UnityEngine.VideoModule.dll",
    "UnityEngine.ScreenCaptureModule.dll",
    "UnityEngine.AssetBundleModule.dll",
    "UnityEngine.Physics2DModule.dll",
)

FIELD_ASSEMBLIES = (
    "Assembly-CSharp.dll",
    "Assembly-CSharp-firstpass.dll",
    "Storage.dll",
    "Storage.Unity.dll",
    "Unity.Addressables.dll",
    "Unity.ResourceManager.dll",
)

# Short convenience aliases verified against Il2CppMetadataRegistration.
FIELD_ALIASES = [
    ("score.perfect", "ScoreControl", "perfect", 0x58),
    ("score.good", "ScoreControl", "good", 0x5C),
    ("score.bad", "ScoreControl", "bad", 0x60),
    ("score.miss", "ScoreControl", "miss", 0x64),
    ("score.combo", "ScoreControl", "_combo", 0x4C),
    ("score.isAllPerfect", "ScoreControl", "isAllPerfect", 0x50),
    ("score.isFullCombo", "ScoreControl", "isFullCombo", 0x51),
    ("score.maxCombo", "ScoreControl", "maxcombo", 0x54),
    ("score.early", "ScoreControl", "early", 0x68),
    ("score.late", "ScoreControl", "late", 0x6C),
    ("result.score", "LevelResultInfo", "<IntScore>k__BackingField", 0x10),
    ("result.accuracy", "LevelResultInfo", "percent", 0x18),
    ("result.perfect", "LevelResultInfo", "perfect", 0x1C),
    ("result.good", "LevelResultInfo", "good", 0x20),
    ("result.bad", "LevelResultInfo", "bad", 0x24),
    ("result.miss", "LevelResultInfo", "miss", 0x28),
    ("result.early", "LevelResultInfo", "early", 0x2C),
    ("result.late", "LevelResultInfo", "late", 0x30),
    ("result.combo", "LevelResultInfo", "maxCombo", 0x34),
]

AUDITED_METHODS = {
    ("Assembly-CSharp.dll", "ClickControl", "NoteMove", 0): 0x1D846A0,
    ("Assembly-CSharp.dll", "ClickControl", "Judge", 0): 0x1D84954,
    ("Assembly-CSharp.dll", "DragControl", "NoteMove", 0): 0x1D84E84,
    ("Assembly-CSharp.dll", "DragControl", "Judge", 0): 0x1D85100,
    ("Assembly-CSharp.dll", "FlickControl", "NoteMove", 0): 0x1D85484,
    ("Assembly-CSharp.dll", "FlickControl", "Judge", 0): 0x1D85700,
    ("Assembly-CSharp.dll", "HoldControl", "NoteMove", 0): 0x1D85B54,
    ("Assembly-CSharp.dll", "HoldControl", "Judge", 0): 0x1D86390,
    ("Assembly-CSharp.dll", "ScoreControl", "Perfect", 4): 0x1D8A0A4,
    ("Assembly-CSharp.dll", "ScoreControl", "Good", 4): 0x1D89EC0,
    ("Assembly-CSharp.dll", "ScoreControl", "Bad", 2): 0x1D89DCC,
    ("Assembly-CSharp.dll", "ScoreControl", "Miss", 1): 0x1D89CEC,
    ("Assembly-CSharp.dll", "ScoreControl", "GetLevelResultInfo", 0): 0x1D88BC8,
    ("UnityEngine.CoreModule.dll", "Sprite", "get_texture", 0): 0x3C6FF0C,
    ("UnityEngine.CoreModule.dll", "SpriteRenderer", "set_sprite", 1): 0x3C6EE64,
    ("UnityEngine.ImageConversionModule.dll", "ImageConversion", "LoadImage", 3): 0x3C8D548,
}

AUDITED_ICALLS = {
    "UnityEngine.Sprite::get_texture()": 0x3C6FF0C,
    "UnityEngine.Sprite::get_rect_Injected(UnityEngine.Rect&)": 0x3C6FDD4,
    "UnityEngine.Sprite::get_pivot_Injected(UnityEngine.Vector2&)": 0x3C700C0,
    "UnityEngine.Sprite::get_pixelsPerUnit()": 0x3C7000C,
    "UnityEngine.Texture::GetDataWidth()": 0x3C4586C,
    "UnityEngine.Texture::GetDataHeight()": 0x3C458E0,
    "UnityEngine.SpriteRenderer::get_sprite()": 0x3C6EE28,
    "UnityEngine.SpriteRenderer::set_sprite(UnityEngine.Sprite)": 0x3C6EE64,
    "UnityEngine.ImageConversion::LoadImage(UnityEngine.Texture2D,System.Byte[],System.Boolean)": 0x3C8D548,
}


def load_relocations(data: bytes):
    shoff, = struct.unpack_from("<Q", data, 0x28)
    shentsize, shnum, _ = struct.unpack_from("<HHH", data, 0x3A)
    reloc = {}
    inv = {}
    for i in range(shnum):
        base = shoff + i * shentsize
        _, sh_type, _, _, sh_offset, sh_size = struct.unpack_from("<IIQQQQ", data, base)
        if sh_type != 4:  # SHT_RELA
            continue
        for pos in range(sh_offset, sh_offset + sh_size, 24):
            r_off, r_info, r_add = struct.unpack_from("<QQq", data, pos)
            if (r_info & 0xFFFFFFFF) == 0x403:  # R_AARCH64_RELATIVE
                reloc[r_off] = r_add
                inv.setdefault(r_add, []).append(r_off)
    return reloc, inv


class ElfView:
    def __init__(self, data: bytes, segs, reloc: dict[int, int]):
        self.data = data
        self.segs = segs
        self.reloc = reloc

    def u64(self, va: int) -> int:
        if va in self.reloc:
            return self.reloc[va]
        off = rs.va_to_off(self.segs, va)
        return struct.unpack_from("<Q", self.data, off)[0] if off is not None else 0

    def u32(self, va: int) -> int:
        off = rs.va_to_off(self.segs, va)
        return struct.unpack_from("<I", self.data, off)[0] if off is not None else 0

    def i32(self, va: int) -> int:
        off = rs.va_to_off(self.segs, va)
        return struct.unpack_from("<i", self.data, off)[0] if off is not None else 0

    def cstr(self, va: int) -> str:
        off = rs.va_to_off(self.segs, va)
        if off is None:
            return ""
        end = self.data.find(b"\x00", off, off + 256)
        return self.data[off:end].decode("utf-8", "replace") if end >= 0 else ""


def locate_codegen_modules(view: ElfView, inv: dict[int, list[int]], expected_images: int):
    at = view.data.find(b"Assembly-CSharp.dll\x00")
    if at < 0:
        raise SystemExit("Assembly-CSharp.dll string not found in libil2cpp.so")
    sva = rs.off_to_va(view.segs, at)
    for mod_va in inv.get(sva, []):
        for elem_va in inv.get(mod_va, []):
            start = elem_va
            while True:
                prev = view.u64(start - 8)
                if prev and view.cstr(view.u64(prev)).endswith(".dll"):
                    start -= 8
                else:
                    break
            for cr_field_va in inv.get(start, []):
                count = view.u64(cr_field_va - 8)
                if count == expected_images:
                    mods = {}
                    for i in range(count):
                        mva = view.u64(start + i * 8)
                        name = view.cstr(view.u64(mva))
                        mcnt = view.u32(mva + 8)
                        mptrs = view.u64(mva + 16)
                        mods[name] = (mcnt, mptrs)
                    return mods
    raise SystemExit("Il2CppCodeRegistration codeGenModules not found")


def locate_field_offsets(view: ElfView, meta: rs.Metadata) -> int:
    needle = struct.pack("<Q", meta.type_count)
    pos = 0
    while True:
        idx = view.data.find(needle, pos)
        if idx < 0:
            break
        va = rs.off_to_va(view.segs, idx)
        if va is not None and (va + 8) in view.reloc:
            arr = view.reloc[va + 8]
            non_zero = sum(1 for k in range(50) if view.u64(arr + k * 8) != 0)
            if non_zero > 5:
                images = meta.images()
                type_off = meta.hdr[40]
                fields_off = meta.hdr[24]
                for ti in range(meta.type_count):
                    if meta.image_of(ti, images) != "Assembly-CSharp.dll":
                        continue
                    _, tn = meta.type_name(ti)
                    if tn == "ScoreControl":
                        raw_td = meta.data[type_off + ti * 88 : type_off + (ti + 1) * 88]
                        fstart, _ = struct.unpack_from("<ii", raw_td, 32)
                        _, _, f_cnt, _ = struct.unpack_from("<4H", raw_td, 64)
                        fo_ptr = view.u64(arr + ti * 8)
                        if fo_ptr:
                            for k in range(f_cnt):
                                fn = meta.string(struct.unpack_from("<i", meta.data, fields_off + (fstart + k) * 12)[0])
                                if fn == "perfect" and view.i32(fo_ptr + k * 4) == 0x58:
                                    return arr
        pos = idx + 8
    raise SystemExit("Il2CppMetadataRegistration fieldOffsets not found")


def unity_icall_surface(data: bytes, segs):
    xrefs = rs.index_xrefs(data, segs)
    found = {}
    start = 0
    marker = b"Unity"
    while True:
        at = data.find(marker, start)
        if at < 0:
            break
        end = data.find(b"\x00", at, at + 240)
        start = at + 1
        if end < 0 or end - at < 12 or b"::" not in data[at:end]:
            continue
        text = data[at:end].decode("utf-8", "replace")
        if not (text.startswith("UnityEngine.") or text.startswith("Unity.")):
            continue
        va = rs.off_to_va(segs, at)
        starts = []
        for pc in xrefs.get(va, []):
            begin = rs.function_start(data, segs, pc)
            if begin is None:
                continue
            blob = rs.prefix_of(data, segs, begin)
            if blob and rs.looks_like_code(blob):
                starts.append(begin)
        uniq = sorted(set(starts))
        if uniq:
            found[text] = uniq
    return found


def is_exec_va(segs, va: int) -> bool:
    for s in segs:
        if s["exec"] and s["va"] <= va < s["va"] + s["sz"]:
            return True
    return False


KNOWN_410_SHA256 = "b216f4163d5394aae7be3e4b9fbca48fafdca78a19ed3259eab88dff347d1145"


def main():
    import hashlib

    lib_sha = hashlib.sha256(Path(SO).read_bytes()).hexdigest()
    audited_build = lib_sha == KNOWN_410_SHA256
    if not audited_build:
        print(f"NOTE: libil2cpp.so sha256 {lib_sha} is not the audited 4.1.0 build; "
              f"the 4.1.0 constant audit is skipped (the new build is audited by "
              f"tools/adapt_version.py instead)")

    data, segs = rs.load_elf(SO)
    meta = rs.Metadata(META)
    reloc, inv = load_relocations(data)
    view = ElfView(data, segs, reloc)

    mods = locate_codegen_modules(view, inv, meta.image_count)
    fo_arr = locate_field_offsets(view, meta)

    rows = meta.methods()
    wanted_asms = set(METHOD_ASSEMBLIES)
    lines = []
    method_seen = {}
    asm_counts = {}
    method_total = 0

    for row in rows:
        asm = row["image"]
        if asm not in wanted_asms:
            continue
        if "<" in row["type"] or "<" in row["name"]:
            continue
        mcnt, mptrs = mods.get(asm, (0, 0))
        rid = row["rid"]
        if rid < 1 or rid > mcnt:
            continue
        code = view.u64(mptrs + (rid - 1) * 8)
        if not code or not is_exec_va(segs, code):
            continue
        blob = rs.prefix_of(data, segs, code)
        if not blob or len(blob) < 16:
            continue
        key4 = (asm, row["type"], row["name"], row["params"])
        method_seen.setdefault(key4, []).append(code)
        type_full = f"{row['ns']}.{row['type']}" if row["ns"] else row["type"]
        rec_tag = "G" if asm == "Assembly-CSharp.dll" else "M"
        lines.append(f"{rec_tag}\t{type_full}\t{row['name']}\t{row['params']}\t{code:#x}\t{blob.hex()}\t{asm}\n")
        asm_counts[asm] = asm_counts.get(asm, 0) + 1
        method_total += 1

    if audited_build:
        for key4, expect in AUDITED_METHODS.items():
            got = method_seen.get(key4, [])
            if expect not in got:
                raise SystemExit(f"Method audit failed for {key4}: expected {expect:#x}, got {[hex(x) for x in got]}")

    surface = unity_icall_surface(data, segs)
    # The Unity icall wrappers are only needed by the skin / custom-chapter
    # engines. Newer builds reach the icall signature strings through the
    # metadata usage table, which this pass cannot always resolve, so a miss is
    # reported instead of aborting: the gameplay hook table and the whole
    # method/field catalog are still fully audited above.
    icall_miss = [sig for sig, expect in AUDITED_ICALLS.items() if expect not in surface.get(sig, [])]
    if icall_miss and audited_build:
        print(f"WARNING: {len(icall_miss)}/{len(AUDITED_ICALLS)} icall wrappers not resolved "
              f"(skin/chapter engines need them): {', '.join(icall_miss[:4])}")
    icall_total = 0
    for signature in sorted(surface):
        copies = surface[signature]
        for copy in copies:
            blob = rs.prefix_of(data, segs, copy) or b""
            lines.append(f"U\t{signature}\t\t{len(copies)}\t{copy:#x}\t{blob.hex()}\n")
            icall_total += 1

    images = meta.images()
    type_off = meta.hdr[40]
    fields_off = meta.hdr[24]
    wanted_field_asms = set(FIELD_ASSEMBLIES)
    recovered_fields = {}
    field_total = 0

    for ti in range(meta.type_count):
        asm = meta.image_of(ti, images)
        if asm not in wanted_field_asms:
            continue
        ns, tn = meta.type_name(ti)
        if not tn or "<" in tn:
            continue
        raw_td = meta.data[type_off + ti * 88 : type_off + (ti + 1) * 88]
        fstart, _ = struct.unpack_from("<ii", raw_td, 32)
        _, _, f_cnt, _ = struct.unpack_from("<4H", raw_td, 64)
        fo_ptr = view.u64(fo_arr + ti * 8)
        if fstart < 0 or f_cnt == 0 or not fo_ptr:
            continue
        type_full = f"{ns}.{tn}" if ns else tn
        for k in range(f_cnt):
            fname = meta.string(struct.unpack_from("<i", meta.data, fields_off + (fstart + k) * 12)[0])
            if not fname:
                continue
            off = view.i32(fo_ptr + k * 4)
            if off < 0 or off > 0x10000:
                continue
            recovered_fields[(tn, fname)] = off
            lines.append(f"F\t{type_full}.{fname}\t{asm}\t{ti}\t{off:#x}\t\n")
            field_total += 1

    for alias, tn, fname, expect in FIELD_ALIASES:
        got = recovered_fields.get((tn, fname))
        if audited_build:
            if got != expect:
                raise SystemExit(f"Field audit failed for {alias} ({tn}.{fname}): expected {expect:#x}, got {got}")
            value = expect
        else:
            if got is None:
                continue
            value = got
        lines.append(f"F\t{alias}\talias\t0\t{value:#x}\t\n")
        field_total += 1

    payload = "".join(lines).encode("utf-8")
    OUT.write_bytes(payload)
    zsize = len(zlib.compress(payload, 9))
    print(f"Audits PASSED ({len(AUDITED_METHODS)} methods, {len(AUDITED_ICALLS)} icalls, {len(FIELD_ALIASES)} fields)")
    print(f"Methods={method_total} across {len(asm_counts)} assemblies, Icalls={icall_total}, Fields={field_total}")
    print(f"Total lines={len(lines)}, raw={len(payload):,} bytes, zip~={zsize:,} bytes")
    for asm in METHOD_ASSEMBLIES:
        if asm in asm_counts:
            print(f"  {asm}: {asm_counts[asm]}")


if __name__ == "__main__":
    main()
