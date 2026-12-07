#!/usr/bin/env python3
"""
Splits a large single APK/file into a standard PKWARE APPNOTE §8.5 multi-volume
ZIP archive (.z01, .z02, ..., .zip) using ZIP_STORED so Android ZArchiver/MT
Manager and Windows 7-Zip/WinRAR can extract it cleanly without re-compression.
"""
import argparse
import hashlib
import os
import struct
import zlib

DEFAULT_VOL_SIZE = 1_000_000_000
CHUNK = 8 * 1024 * 1024
EXT_SIG = b"PK\x07\x08"


def compute_crc_sha_size(path: str):
    crc = 0
    sha = hashlib.sha256()
    size = 0
    with open(path, "rb") as f:
        while True:
            buf = f.read(CHUNK)
            if not buf:
                break
            crc = zlib.crc32(buf, crc)
            sha.update(buf)
            size += len(buf)
    return crc & 0xFFFFFFFF, sha.hexdigest(), size


def compute_sha256(path: str) -> str:
    sha = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            buf = f.read(CHUNK)
            if not buf:
                break
            sha.update(buf)
    return sha.hexdigest()


def build_split_zip(src_file: str, out_dir: str, split_size: int):
    os.makedirs(out_dir, exist_ok=True)
    inner_name = os.path.basename(src_file)
    base_stem = os.path.splitext(inner_name)[0]
    name_bytes = inner_name.encode("utf-8")

    crc32, apk_sha, file_size = compute_crc_sha_size(src_file)
    if file_size >= 0xFFFFFFFF:
        raise ValueError(f"File >= 4 GiB not supported in 32-bit multi-volume mode: {file_size}")

    mod_time = (10 << 11) | (50 << 5) | 0
    mod_date = ((2026 - 1980) << 9) | (12 << 5) | 7
    lfh_offset = len(EXT_SIG)
    lfh = struct.pack(
        "<IHHHHHIIIHH",
        0x04034B50, 20, 0x0800, 0, mod_time, mod_date,
        crc32, file_size, file_size, len(name_bytes), 0,
    ) + name_bytes

    cdh = struct.pack(
        "<IHHHHHHIIIHHHHHII",
        0x02014B50, 20, 20, 0x0800, 0, mod_time, mod_date,
        crc32, file_size, file_size, len(name_bytes), 0, 0, 0, 0, 0, lfh_offset,
    ) + name_bytes

    total_payload_stream = len(EXT_SIG) + len(lfh) + file_size
    num_full = total_payload_stream // split_size
    rem = total_payload_stream % split_size
    if rem == 0 or rem + len(cdh) + 22 > split_size:
        if rem == 0:
            num_full = max(0, num_full - 1)

    vol_paths = []
    disk_idx = 0
    written_in_disk = 0

    def next_disk_path(idx: int, is_final: bool) -> str:
        return os.path.join(out_dir, f"{base_stem}.zip" if is_final else f"{base_stem}.z{idx + 1:02d}")

    cur_is_final = (num_full == 0)
    cur_path = next_disk_path(disk_idx, cur_is_final)
    vol_paths.append(cur_path)
    out_f = open(cur_path, "wb")

    def write_chunked(data: bytes):
        nonlocal disk_idx, written_in_disk, out_f, cur_is_final
        mv = memoryview(data)
        pos = 0
        while pos < len(mv):
            if not cur_is_final:
                avail = split_size - written_in_disk
                if avail <= 0:
                    out_f.close()
                    disk_idx += 1
                    cur_is_final = (disk_idx == num_full)
                    next_p = next_disk_path(disk_idx, cur_is_final)
                    vol_paths.append(next_p)
                    out_f = open(next_p, "wb")
                    written_in_disk = 0
                    avail = split_size
                take = min(avail, len(mv) - pos)
            else:
                take = len(mv) - pos
            out_f.write(mv[pos : pos + take])
            written_in_disk += take
            pos += take

    try:
        write_chunked(EXT_SIG)
        write_chunked(lfh)
        with open(src_file, "rb") as sf:
            while True:
                buf = sf.read(CHUNK)
                if not buf:
                    break
                write_chunked(buf)

        if not cur_is_final:
            out_f.close()
            disk_idx += 1
            cur_is_final = True
            next_p = next_disk_path(disk_idx, True)
            vol_paths.append(next_p)
            out_f = open(next_p, "wb")
            written_in_disk = 0

        cd_offset_in_final = written_in_disk
        cd_disk = disk_idx
        out_f.write(cdh)
        out_f.write(struct.pack(
            "<IHHHHIIH",
            0x06054B50, cd_disk, cd_disk, 1, 1, len(cdh), cd_offset_in_final, 0,
        ))
    finally:
        out_f.close()

    sums_path = os.path.join(out_dir, "SHA256SUMS.txt")
    with open(sums_path, "w", encoding="utf-8", newline="\n") as sf:
        for vp in vol_paths:
            h = compute_sha256(vp)
            sf.write(f"{h}  {os.path.basename(vp)}\n")
        sf.write(f"{apk_sha}  {inner_name}\n")
    return vol_paths, apk_sha


def verify_split_zip(zip_path: str, expected_sha: str | None = None):
    out_dir = os.path.dirname(os.path.abspath(zip_path))
    stem = os.path.splitext(os.path.basename(zip_path))[0]
    with open(zip_path, "rb") as f:
        data = f.read()
    sig, this_disk, cd_disk, n_disk, n_total, cd_size, cd_off, cmt_len = struct.unpack_from(
        "<IHHHHIIH", data, len(data) - 22
    )
    if sig != 0x06054B50 or this_disk != cd_disk or n_disk != 1 or n_total != 1 or cmt_len != 0:
        raise AssertionError("Invalid split EOCD header")
    vol_paths = [os.path.join(out_dir, f"{stem}.z{i + 1:02d}") for i in range(this_disk)] + [zip_path]
    cdh_bytes = data[cd_off : cd_off + cd_size]
    cd_vals = struct.unpack_from("<IHHHHHHIIIHHHHHII", cdh_bytes, 0)
    if cd_vals[0] != 0x02014B50:
        raise AssertionError("Bad CDH signature")
    cd_crc, cd_csize, cd_usize, nlen, exlen, _, dstart, _, _, lfh_off = cd_vals[7:17]
    if dstart != 0 or cd_csize != cd_usize:
        raise AssertionError("Unexpected CDH disk/size")
    with open(vol_paths[0], "rb") as vf:
        first_hdr = vf.read(4 + 30 + nlen + exlen)
    if first_hdr[:4] != EXT_SIG:
        raise AssertionError("Missing PK\\x07\\x08 spanning marker")
    lfh_vals = struct.unpack_from("<IHHHHHIIIHH", first_hdr, lfh_off)
    if lfh_vals[0] != 0x04034B50 or lfh_vals[6] != cd_crc or lfh_vals[7] != cd_usize:
        raise AssertionError("LFH/CDH mismatch")
    payload_start = lfh_off + 30 + lfh_vals[9] + lfh_vals[10]
    remaining = cd_usize
    crc = 0
    sha = hashlib.sha256()
    for idx, vp in enumerate(vol_paths):
        vsize = os.path.getsize(vp)
        with open(vp, "rb") as vf:
            start = payload_start if idx == 0 else 0
            vf.seek(start)
            avail = cd_off - start if idx == len(vol_paths) - 1 else vsize - start
            to_read = min(avail, remaining)
            while to_read > 0:
                buf = vf.read(min(CHUNK, to_read))
                if not buf:
                    raise EOFError("Unexpected EOF reading split volume")
                crc = zlib.crc32(buf, crc)
                sha.update(buf)
                to_read -= len(buf)
                remaining -= len(buf)
    if remaining != 0 or (crc & 0xFFFFFFFF) != cd_crc:
        raise AssertionError("Reassembled CRC/size mismatch")
    got_sha = sha.hexdigest().upper()
    if expected_sha and got_sha != expected_sha.upper():
        raise AssertionError(f"SHA256 mismatch: {got_sha} != {expected_sha.upper()}")
    print(f"VERIFIED OK: {len(vol_paths)} volumes, payload={cd_usize} bytes, sha256={got_sha}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apk", required=True)
    ap.add_argument("--out-dir", required=True)
    ap.add_argument("--split-size", type=int, default=DEFAULT_VOL_SIZE)
    ap.add_argument("--verify", action="store_true")
    args = ap.parse_args()
    vol_paths, apk_sha = build_split_zip(args.apk, args.out_dir, args.split_size)
    if args.verify:
        verify_split_zip(vol_paths[-1], apk_sha)


if __name__ == "__main__":
    main()
