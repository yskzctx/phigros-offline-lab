#!/usr/bin/env python3
"""
Fast streaming APK assembler for Phigros 4.2.0 arm64 Offline Modded Edition.
Preserves stock compression types for the ~2.5 GB Unity asset bundle and performs
16 KB page alignment (zipalign -P 16) + APK Signature Scheme v2/v3 signing.
"""
import argparse
import os
import shutil
import subprocess
import time
import zipfile

zipfile.ZIP64_LIMIT = (1 << 32) - 1
CHUNK = 4 * 1024 * 1024


def copy_entry(src_zip: zipfile.ZipFile, dst_zip: zipfile.ZipFile, info: zipfile.ZipInfo, force_stored=False):
    out_info = zipfile.ZipInfo(filename=info.filename, date_time=(1981, 1, 1, 0, 0, 0))
    out_info.compress_type = zipfile.ZIP_STORED if force_stored else info.compress_type
    out_info.external_attr = info.external_attr
    with src_zip.open(info, "r") as src_f, dst_zip.open(out_info, "w") as dst_f:
        while True:
            buf = src_f.read(CHUNK)
            if not buf:
                break
            dst_f.write(buf)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--shell-apk", required=True)
    ap.add_argument("--extra-dex", required=True)
    ap.add_argument("--base-apk", required=True)
    ap.add_argument("--out-apk", required=True)
    ap.add_argument("--zipalign", default=os.environ.get("ZIPALIGN_BIN", "zipalign"))
    ap.add_argument("--apksigner", default=os.environ.get("APKSIGNER_BIN", "apksigner"))
    ap.add_argument("--keystore", required=True)
    ap.add_argument("--key-alias", required=True)
    ap.add_argument("--ks-pass-env", default="PHIGROS_KEYSTORE_PASSWORD")
    args = ap.parse_args()

    t0 = time.time()
    work_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    build_dir = os.path.join(work_dir, "build")
    os.makedirs(build_dir, exist_ok=True)
    os.makedirs(os.path.dirname(os.path.abspath(args.out_apk)), exist_ok=True)

    unsigned_apk = os.path.join(build_dir, "Phigros-Offline-unsigned.apk")
    aligned_apk = os.path.join(build_dir, "Phigros-Offline-aligned.apk")

    written = set()
    max_shell_dex_idx = 0

    with zipfile.ZipFile(args.shell_apk, "r") as shell_z, \
         zipfile.ZipFile(args.base_apk, "r") as base_z, \
         zipfile.ZipFile(unsigned_apk, "w", allowZip64=False, compresslevel=9) as out_z:

        for info in shell_z.infolist():
            name = info.filename
            if info.is_dir():
                continue
            if name.startswith("META-INF/") and name.endswith((".SF", ".RSA", ".DSA", ".EC", "MANIFEST.MF")):
                continue
            if name.startswith("classes") and name.endswith(".dex") and "/" not in name:
                mid = name[len("classes"):-len(".dex")]
                idx = 1 if mid == "" else int(mid)
                if idx > max_shell_dex_idx:
                    max_shell_dex_idx = idx
            force_stored = (name == "resources.arsc")
            copy_entry(shell_z, out_z, info, force_stored=force_stored)
            written.add(name)

        extra_dex_name = f"classes{max_shell_dex_idx + 1}.dex"
        dex_info = zipfile.ZipInfo(filename=extra_dex_name, date_time=(1981, 1, 1, 0, 0, 0))
        dex_info.compress_type = zipfile.ZIP_DEFLATED
        with open(args.extra_dex, "rb") as df, out_z.open(dex_info, "w") as dst_f:
            shutil.copyfileobj(df, dst_f, CHUNK)
        written.add(extra_dex_name)

        for info in base_z.infolist():
            name = info.filename
            if info.is_dir() or name in written:
                continue
            keep = (
                name.startswith("assets/")
                or name.startswith("lib/arm64-v8a/")
                or (name.endswith(".properties") and "/" not in name)
            )
            if not keep:
                continue
            force_stored = name.endswith(".so")
            copy_entry(base_z, out_z, info, force_stored=force_stored)
            written.add(name)

    t1 = time.time()
    print(f"Assembled {len(written)} entries (extra={extra_dex_name}) in {t1 - t0:.1f}s -> {unsigned_apk}")

    subprocess.run([args.zipalign, "-P", "16", "-f", "4", unsigned_apk, aligned_apk], check=True)
    t2 = time.time()
    print(f"zipalign -P 16 completed in {t2 - t1:.1f}s")

    ks_pass = os.environ.get(args.ks_pass_env, "")
    if not ks_pass:
        raise RuntimeError(f"Set environment variable {args.ks_pass_env} with keystore password")

    subprocess.run([
        args.apksigner, "sign",
        "--ks", args.keystore,
        "--ks-key-alias", args.key_alias,
        "--ks-pass", f"env:{args.ks_pass_env}",
        "--v1-signing-enabled", "false",
        "--v2-signing-enabled", "true",
        "--v3-signing-enabled", "true",
        "--out", args.out_apk,
        aligned_apk,
    ], check=True)
    t3 = time.time()
    print(f"apksigner sign completed in {t3 - t2:.1f}s -> {args.out_apk}")

    subprocess.run([args.apksigner, "verify", "--verbose", args.out_apk], check=True)


if __name__ == "__main__":
    main()
