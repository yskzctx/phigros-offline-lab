"""IL2CPP v31 surface recovery primitives for phigros-next.

Implements the small helper API that ``emit_catalog.py`` consumes, so a new game
build can be re-catalogued by pointing ``IL2CPP_SO`` / ``GLOBAL_METADATA`` at the
newly extracted files:

    load_elf(path)                    -> (data, segs)
    va_to_off(segs, va) / off_to_va(segs, off)
    Metadata(path)                    -> parsed global-metadata.dat
    index_xrefs(data, segs)           -> {target_va: [pc_va, ...]}
    function_start(data, segs, pc)    -> function entry VA (or None)
    prefix_of(data, segs, va)         -> first bytes at VA
    looks_like_code(blob)             -> bool

Layouts are pinned to Il2CppGlobalMetadata v31 as shipped by Unity 2021+/2022+
(offset/size header pairs, 88-byte type definitions, 36-byte method definitions,
12-byte field definitions, 40-byte image definitions). Every assumption is
re-validated at runtime against the catalog's audited constants by
``emit_catalog.py``, which aborts on any mismatch instead of emitting bad data.
"""
from __future__ import annotations

import struct
from pathlib import Path

# ---------------------------------------------------------------- ELF parsing

PT_LOAD = 1
PF_X = 1
SHT_RELA = 4
R_AARCH64_RELATIVE = 0x403


def load_elf(path) -> tuple[bytes, list[dict]]:
    """Return (file bytes, PT_LOAD segments as dicts with va/sz/filesz/off/exec)."""
    data = Path(path).read_bytes()
    if data[:4] != b"\x7fELF" or data[4] != 2:
        raise SystemExit(f"{path}: not a 64-bit ELF")
    phoff, = struct.unpack_from("<Q", data, 0x20)
    phentsize, phnum = struct.unpack_from("<HH", data, 0x36)
    segs: list[dict] = []
    for i in range(phnum):
        base = phoff + i * phentsize
        p_type, p_flags = struct.unpack_from("<II", data, base)
        if p_type != PT_LOAD:
            continue
        p_offset, p_vaddr, _p_paddr, p_filesz, p_memsz = struct.unpack_from("<QQQQQ", data, base + 8)
        segs.append({
            "va": p_vaddr,
            "sz": p_memsz,
            "filesz": p_filesz,
            "off": p_offset,
            "exec": bool(p_flags & PF_X),
        })
    if not segs:
        raise SystemExit(f"{path}: no PT_LOAD segments")
    return data, segs


def va_to_off(segs, va: int):
    for s in segs:
        if s["va"] <= va < s["va"] + s["filesz"]:
            return s["off"] + (va - s["va"])
    return None


def off_to_va(segs, off: int):
    for s in segs:
        if s["off"] <= off < s["off"] + s["filesz"]:
            return s["va"] + (off - s["off"])
    return None


def exec_segments(segs):
    return [s for s in segs if s["exec"] and s["filesz"] > 0]


# ------------------------------------------------------------- relocations

def load_relocations(data: bytes):
    """Decode SHT_RELA entries. Returns (va -> addend, addend -> [va])."""
    shoff, = struct.unpack_from("<Q", data, 0x28)
    shentsize, shnum, _shstrndx = struct.unpack_from("<HHH", data, 0x3A)
    reloc: dict[int, int] = {}
    inv: dict[int, list[int]] = {}
    for i in range(shnum):
        base = shoff + i * shentsize
        sh_type = struct.unpack_from("<I", data, base + 4)[0]
        if sh_type != SHT_RELA:
            continue
        sh_offset, sh_size = struct.unpack_from("<QQ", data, base + 24)
        for pos in range(sh_offset, sh_offset + sh_size, 24):
            r_off, r_info, r_add = struct.unpack_from("<QQq", data, pos)
            if (r_info & 0xFFFFFFFF) != R_AARCH64_RELATIVE:
                continue
            reloc[r_off] = r_add
            inv.setdefault(r_add, []).append(r_off)
    return reloc, inv


# ---------------------------------------------------------------- metadata

TYPE_SIZE = 88
METHOD_SIZE = 36
FIELD_SIZE = 12
IMAGE_SIZE = 40

# Il2CppTypeDefinition field positions verified against Phigros 4.1.0 (161)
# and re-verified unchanged on Phigros 4.2.0 (163):
# fieldStart at +32, methodStart at +36, field_count (u16) at +68.
TD_FIELD_START = 32
TD_METHOD_START = 36
TD_FIELD_COUNT = 68

# Il2CppMethodDefinition: nameIndex +0, declaringType +4, returnType +8,
# parameterStart +16, token +24, flags +28, parameterCount +34.
MD_NAME = 0
MD_DECL = 4
MD_PARAM_START = 16
MD_TOKEN = 24
MD_PARAM_COUNT = 34

# Il2CppFieldDefinition: nameIndex +0, typeIndex +4, token +8.
FD_NAME = 0

# Il2CppImageDefinition: nameIndex +0, assemblyIndex +4, typeStart +8, typeCount +12.
ID_NAME = 0
ID_TYPE_START = 8
ID_TYPE_COUNT = 12


class Metadata:
    """Parsed Il2CppGlobalMetadata v31 with the accessors emit_catalog needs."""

    def __init__(self, path):
        self.path = Path(path)
        self.data = self.path.read_bytes()
        if len(self.data) < 256:
            raise SystemExit(f"{path}: metadata too small")
        self.hdr = list(struct.unpack_from("<64i", self.data, 0))
        sanity = self.hdr[0] & 0xFFFFFFFF
        self.version = self.hdr[1]
        if sanity != 0xFAB11BAF:
            raise SystemExit(f"{path}: bad metadata sanity {sanity:#x}")
        if self.version != 31:
            raise SystemExit(f"{path}: metadata v{self.version} unsupported (need v31)")

        self.string_off = self._off(6)
        self.method_off = self._off(12)
        self.field_off = self._off(24)
        self.type_off = self._off(40)
        self.image_off = self._off(42)

        # v31 stores byte sizes next to each offset; counts are size/stride.
        self.type_count = self._size(41) // TYPE_SIZE
        self.image_count = self._size(43) // IMAGE_SIZE
        self.method_count = self._size(13) // METHOD_SIZE
        self.field_count = self._size(25) // FIELD_SIZE
        if not (0 < self.type_count < 1_000_000):
            raise SystemExit(f"{path}: implausible type count {self.type_count}")

        self._images: list[tuple[str, int, int]] | None = None
        self._image_bounds: list[tuple[int, int, str]] | None = None

    # -- header helpers
    def _off(self, idx: int) -> int:
        value = self.hdr[idx]
        if value < 0 or value > len(self.data):
            raise SystemExit(f"{self.path}: header[{idx}]={value} out of range")
        return value

    def _size(self, idx: int) -> int:
        value = self.hdr[idx]
        if value < 0:
            raise SystemExit(f"{self.path}: header[{idx}]={value} negative size")
        return value

    # -- strings
    def string(self, index: int) -> str:
        if index < 0:
            return ""
        start = self.string_off + index
        if start >= len(self.data):
            return ""
        end = self.data.find(b"\x00", start, min(start + 512, len(self.data)))
        if end < 0:
            return ""
        return self.data[start:end].decode("utf-8", "replace")

    # -- images
    def images(self):
        if self._images is None:
            out = []
            for i in range(self.image_count):
                base = self.image_off + i * IMAGE_SIZE
                name_i, = struct.unpack_from("<i", self.data, base + ID_NAME)
                type_start, type_count = struct.unpack_from("<ii", self.data, base + ID_TYPE_START)
                out.append((self.string(name_i), type_start, type_count))
            self._images = out
            self._image_bounds = sorted(
                (start, start + max(count, 0), name) for name, start, count in out if count > 0
            )
        return self._images

    def image_of(self, type_index: int, images=None) -> str:
        self.images()
        for start, end, name in self._image_bounds or []:
            if start <= type_index < end:
                return name
        return ""

    # -- types
    def type_row(self, index: int):
        base = self.type_off + index * TYPE_SIZE
        if base + TYPE_SIZE > len(self.data):
            return None
        name_i, ns_i = struct.unpack_from("<ii", self.data, base)
        field_start = struct.unpack_from("<i", self.data, base + TD_FIELD_START)[0]
        method_start = struct.unpack_from("<i", self.data, base + TD_METHOD_START)[0]
        field_count = struct.unpack_from("<H", self.data, base + TD_FIELD_COUNT)[0]
        return {
            "name": self.string(name_i),
            "namespace": self.string(ns_i),
            "field_start": field_start,
            "field_count": field_count,
            "method_start": method_start,
        }

    def type_name(self, index: int):
        row = self.type_row(index)
        if row is None:
            return "", ""
        return row["namespace"], row["name"]

    # -- fields
    def field_name(self, index: int) -> str:
        if index < 0:
            return ""
        base = self.field_off + index * FIELD_SIZE
        if base + FIELD_SIZE > len(self.data):
            return ""
        name_i, = struct.unpack_from("<i", self.data, base + FD_NAME)
        return self.string(name_i)

    # -- methods
    def method_row(self, index: int):
        base = self.method_off + index * METHOD_SIZE
        if base + METHOD_SIZE > len(self.data):
            return None
        name_i, decl = struct.unpack_from("<ii", self.data, base)
        param_start, = struct.unpack_from("<i", self.data, base + MD_PARAM_START)
        token, = struct.unpack_from("<I", self.data, base + MD_TOKEN)
        param_count = struct.unpack_from("<H", self.data, base + MD_PARAM_COUNT)[0]
        return {
            "name": self.string(name_i),
            "declaring_type": decl,
            "param_start": param_start,
            "param_count": param_count,
            "token": token,
            "rid": token & 0x00FFFFFF,
        }

    def methods(self):
        """Yield one row per method definition with its owning image/type."""
        images = self.images()
        rows = []
        for index in range(self.method_count):
            row = self.method_row(index)
            if row is None:
                continue
            if row["rid"] == 0:
                continue
            decl = row["declaring_type"]
            if decl < 0 or decl >= self.type_count:
                continue
            namespace, type_name = self.type_name(decl)
            if not type_name:
                continue
            rows.append({
                "index": index,
                "rid": row["rid"],
                "token": row["token"],
                "name": row["name"],
                "type": type_name,
                "ns": namespace,
                "params": row["param_count"],
                "image": self.image_of(decl, images),
            })
        return rows


# ------------------------------------------------------------ code scanning

def prefix_of(data: bytes, segs, va: int, size: int = 16) -> bytes:
    off = va_to_off(segs, va)
    if off is None:
        return b""
    return data[off:off + size]


def looks_like_code(blob: bytes) -> bool:
    """Cheap heuristic: a real arm64 prologue stores x29/x30 or x19.. and keeps
    the low nibble pattern of STP/SUB sp instructions."""
    if len(blob) < 8:
        return False
    first = struct.unpack_from("<I", blob, 0)[0]
    # STP x29,x30,[sp,#-N]! / STR x30,[sp,#-N]! / SUB sp,sp,#N
    if first & 0xFFC07FFF in (0xA9807BFD, 0xA9BF7BFD):
        return True
    if first & 0xFF000000 in (0xD1000000, 0x90000000, 0xA9000000, 0x29000000, 0x2D000000):
        return True
    # STP/STR of x29/x30 family
    if first & 0x3F800000 in (0x29000000, 0x2D000000, 0xA9000000, 0xAD000000):
        return True
    return False


def _is_prologue(insn: int) -> bool:
    """STP x29,x30,[sp,#-N]! / STP x30,xN,[sp,#-N]! / STR x30,[sp,#-N]!"""
    if insn & 0xFFC07BFD == 0xA9807BFD:
        return True
    if insn & 0xFFC07FFF == 0xA9807BFE:
        return True
    if insn & 0xFFC07FFF == 0xA9807FFE:
        return True
    return False


def _boundary_before(data: bytes, segs, va: int) -> bool:
    """A prologue candidate is only trusted when it directly follows padding,
    a RET, or an unconditional branch — that keeps us out of the middle of a
    function whose body happens to contain the same STP sequence."""
    prev = prefix_of(data, segs, va - 4, 4)
    if not prev:
        return True
    insn, = struct.unpack_from("<I", prev, 0)
    if insn == 0 or insn == 0xD503201F:                  # zero padding / NOP
        return True
    if insn & 0xFFFFFC1F == 0xD65F0000:                  # RET
        return True
    if insn & 0x7C000000 == 0x14000000:                  # B / BL
        return True
    return False


def function_start(data: bytes, segs, pc: int, back: int = 0x2000):
    """Best-effort function entry for the instruction at `pc`."""
    if prefix_of(data, segs, pc, 4) == b"":
        return None
    for step in range(0, back, 4):
        candidate = pc - step
        blob = prefix_of(data, segs, candidate, 4)
        if not blob:
            break
        insn, = struct.unpack_from("<I", blob, 0)
        if _is_prologue(insn) and _boundary_before(data, segs, candidate):
            return candidate
    return None


def _scan_adrp_add(window: bytes, va_base: int):
    """Yield (pc_va, target_va) for every adrp(+add) / adr pair in the window."""
    import numpy as np

    words = np.frombuffer(window, dtype="<u4", count=len(window) // 4)
    out = []
    # ADRP: bits 31..24 = 1xx10000 pattern -> (insn & 0x9F000000) == 0x90000000
    adrp_idx = np.nonzero((words & np.uint32(0x9F000000)) == np.uint32(0x90000000))[0]
    for idx in adrp_idx:
        insn = int(words[idx])
        rd = insn & 0x1F
        imm = (((insn >> 5) & 0x7FFFF) << 2) | ((insn >> 29) & 0x3)
        if imm & (1 << 20):
            imm -= 1 << 21
        page = ((va_base + idx * 4) & ~0xFFF) + (imm << 12)
        for ahead in range(1, 7):
            p2 = int(idx) + ahead
            if p2 >= len(words):
                break
            insn2 = int(words[p2])
            if insn2 & 0x7F000000 in (0x11000000, 0xB1000000):   # ADD/ADDS imm
                if (insn2 >> 5) & 0x1F == rd:                     # Rn == adrp.Rd
                    shift = (insn2 >> 22) & 0x3
                    imm12 = (insn2 >> 10) & 0xFFF
                    out.append((va_base + int(idx) * 4, page + (imm12 << (12 if shift == 1 else 0))))
                    break
            if insn2 & 0xFFC00000 in (0xF9400000, 0xF9000000, 0xB9400000, 0xB9000000):  # LDR/STR via xN
                if (insn2 >> 5) & 0x1F == rd:                     # Rn == adrp.Rd
                    break
    adr_idx = np.nonzero((words & np.uint32(0x9F000000)) == np.uint32(0x10000000))[0]
    for idx in adr_idx:
        insn = int(words[idx])
        imm = (((insn >> 5) & 0x7FFFF) << 2) | ((insn >> 29) & 0x3)
        if imm & (1 << 20):
            imm -= 1 << 21
        out.append((va_base + int(idx) * 4, va_base + int(idx) * 4 + imm))
    return out


def index_xrefs(data: bytes, segs):
    """Map target VA -> list of code PCs that compute it (adrp+add / adr).

    il2cpp generated code reaches metadata strings through the metadata usage
    table, so the literal slot that holds the string VA is also resolved: a slot
    address counts as a second target for the same string.
    """
    xrefs: dict[int, list[int]] = {}
    for seg in exec_segments(segs):
        start = seg["off"]
        end = start + seg["filesz"]
        va_base = seg["va"] - seg["off"]
        window = data[start:end]
        for pc_va, target in _scan_adrp_add(window, va_base):
            xrefs.setdefault(target, []).append(pc_va)
    # il2cpp reaches metadata strings through the usage table: generated code
    # computes the slot address, and the slot holds the string pointer. Attribute
    # those call sites to the pointee as well.
    for target in list(xrefs):
        off = va_to_off(segs, target)
        if off is None or off + 8 > len(data):
            continue
        pointee, = struct.unpack_from("<Q", data, off)
        if pointee == 0 or pointee == target:
            continue
        p_off = va_to_off(segs, pointee)
        if p_off is None or p_off >= len(data):
            continue
        head = data[p_off:p_off + 4]
        if len(head) < 4 or not all(32 <= c < 127 for c in head):
            continue
        xrefs.setdefault(pointee, []).extend(xrefs[target])
    return xrefs
