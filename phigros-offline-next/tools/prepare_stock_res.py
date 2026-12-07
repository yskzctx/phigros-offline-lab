#!/usr/bin/env python3
"""
Prepares stock Phigros 4.1.0 decoded resources for merging into the standalone
offline Gradle build (com.PigeonGames.Phigros.offline).
"""
import argparse
import os
import shutil
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_RES = os.path.join(ROOT, "build", "generated-stock-res")
OUT_IDS = os.path.join(ROOT, "build", "stable-ids.txt")
APP_PKG = "com.PigeonGames.Phigros.offline"

ANDROIDX_CORE_ATTRS = {
    "alpha",
    "font",
    "fontProviderAuthority",
    "fontProviderCerts",
    "fontProviderFetchStrategy",
    "fontProviderFetchTimeout",
    "fontProviderPackage",
    "fontProviderQuery",
    "fontStyle",
    "fontVariationSettings",
    "fontWeight",
    "ttcIndex",
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src-res", default=os.environ.get("PHIGROS_DEC_RES", os.path.join(ROOT, "stock-res")))
    args = ap.parse_args()

    if not os.path.isdir(args.src_res):
        raise FileNotFoundError(
            f"Decoded stock res directory not found: {args.src_res}. "
            "Decode official Phigros 4.1.0 APK resources first or pass --src-res / PHIGROS_DEC_RES."
        )

    if os.path.exists(OUT_RES):
        shutil.rmtree(OUT_RES)
    shutil.copytree(args.src_res, OUT_RES)

    public_xml = os.path.join(OUT_RES, "values", "public.xml")
    tree = ET.parse(public_xml)
    os.remove(public_xml)

    id_lines = []
    for elem in tree.getroot().findall("public"):
        rtype = elem.attrib["type"]
        rname = elem.attrib["name"]
        rid = elem.attrib["id"]
        id_lines.append(f"{APP_PKG}:{rtype}/{rname} = {rid}")

    os.makedirs(os.path.dirname(OUT_IDS), exist_ok=True)
    with open(OUT_IDS, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(id_lines) + "\n")

    attrs_xml = os.path.join(OUT_RES, "values", "attrs.xml")
    if os.path.isfile(attrs_xml):
        atree = ET.parse(attrs_xml)
        aroot = atree.getroot()
        for child in list(aroot):
            if child.tag == "attr" and child.attrib.get("name") in ANDROIDX_CORE_ATTRS:
                aroot.remove(child)
        atree.write(attrs_xml, encoding="utf-8", xml_declaration=True)

    strings_xml = os.path.join(OUT_RES, "values", "strings.xml")
    if os.path.isfile(strings_xml):
        stree = ET.parse(strings_xml)
        sroot = stree.getroot()
        for child in sroot.findall("string"):
            if child.attrib.get("name") == "app_name":
                child.text = "Phigros 离线版"
        stree.write(strings_xml, encoding="utf-8", xml_declaration=True)

    print(f"Prepared {OUT_RES} and {OUT_IDS} ({len(id_lines)} stable IDs)")


if __name__ == "__main__":
    main()
