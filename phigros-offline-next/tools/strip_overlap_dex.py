#!/usr/bin/env python3
"""
Strips classes already present in the shell APK (classes*.dex) from stock Phigros
classes.dex using apktool d -r + smali filtering + apktool b on a minimal dummy APK.
"""
import argparse
import os
import struct
import subprocess
import tempfile
import zipfile


def read_dex_types(dex_bytes: bytes) -> set[str]:
    sc, so = struct.unpack_from("<II", dex_bytes, 56)
    tc, to = struct.unpack_from("<II", dex_bytes, 64)
    cc, co = struct.unpack_from("<II", dex_bytes, 96)
    strs = []
    for i in range(sc):
        p = struct.unpack_from("<I", dex_bytes, so + i * 4)[0]
        while dex_bytes[p] & 0x80:
            p += 1
        p += 1
        e = dex_bytes.index(0, p)
        strs.append(dex_bytes[p:e].decode("utf-8", "replace"))
    types = [strs[struct.unpack_from("<I", dex_bytes, to + i * 4)[0]] for i in range(tc)]
    return {types[struct.unpack_from("<I", dex_bytes, co + i * 32)[0]] for i in range(cc)}


def collect_apk_dex_types(apk_path: str) -> set[str]:
    out = set()
    with zipfile.ZipFile(apk_path, "r") as zf:
        for info in zf.infolist():
            name = info.filename
            if name.startswith("classes") and name.endswith(".dex") and "/" not in name:
                out |= read_dex_types(zf.read(name))
    return out


def extract_smali_descriptor(smali_path: str) -> str | None:
    with open(smali_path, "r", encoding="utf-8", errors="replace") as f:
        first = f.readline().strip()
    if not first.startswith(".class "):
        return None
    for tok in reversed(first.split()):
        if tok.startswith("L") and tok.endswith(";"):
            return tok
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--shell-apk", required=True)
    ap.add_argument("--base-apk", required=True)
    ap.add_argument("--out-dex", required=True)
    ap.add_argument("--apktool-jar", default=os.environ.get("APKTOOL_JAR", "apktool.jar"))
    args = ap.parse_args()

    shell_types = collect_apk_dex_types(args.shell_apk)
    if "Lcom/unity3d/player/UnityPlayerActivity;" in shell_types:
        raise RuntimeError("UnityPlayerActivity stub leaked into shell APK!")

    with tempfile.TemporaryDirectory(prefix="strip_dex_") as tmp:
        dummy_in = os.path.join(tmp, "dummy-in.apk")
        dec_dir = os.path.join(tmp, "dec")
        dummy_out = os.path.join(tmp, "dummy-out.apk")

        with zipfile.ZipFile(args.base_apk, "r") as bz, zipfile.ZipFile(dummy_in, "w") as dz:
            for entry in ("AndroidManifest.xml", "classes.dex"):
                dz.writestr(entry, bz.read(entry), compress_type=zipfile.ZIP_STORED)

        subprocess.run(
            ["java", "-Xmx1536m", "-jar", args.apktool_jar, "d", "-f", "-r", dummy_in, "-o", dec_dir],
            check=True,
        )

        removed = 0
        kept = 0
        for root_dir, _, files in os.walk(dec_dir):
            for fn in files:
                if not fn.endswith(".smali"):
                    continue
                fp = os.path.join(root_dir, fn)
                desc = extract_smali_descriptor(fp)
                if desc and desc in shell_types:
                    os.remove(fp)
                    removed += 1
                else:
                    kept += 1

        subprocess.run(
            ["java", "-Xmx1536m", "-jar", args.apktool_jar, "b", dec_dir, "-o", dummy_out],
            check=True,
        )

        os.makedirs(os.path.dirname(os.path.abspath(args.out_dex)), exist_ok=True)
        with zipfile.ZipFile(dummy_out, "r") as oz:
            out_bytes = oz.read("classes.dex")
        out_types = read_dex_types(out_bytes)
        if "Lcom/unity3d/player/UnityPlayerActivity;" not in out_types:
            raise RuntimeError("UnityPlayerActivity missing from stripped base dex!")
        with open(args.out_dex, "wb") as f:
            f.write(out_bytes)

        print(
            f"strip_overlap_dex: shellTypes={len(shell_types)}, kept={kept}, "
            f"removedOverlap={removed}, outDexTypes={len(out_types)} -> {args.out_dex}"
        )


if __name__ == "__main__":
    main()
