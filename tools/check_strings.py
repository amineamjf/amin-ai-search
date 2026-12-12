#!/usr/bin/env python3
"""Checks the Android string resources: well-formed XML, same keys in every language, same format placeholders,
no unescaped apostrophes, no Arabic-Indic digits. Run from the repository root: python3 tools/check_strings.py"""
import re, sys, glob
import xml.etree.ElementTree as ET

base = "app/src/main/res"
files = {"en": f"{base}/values/strings.xml", **{p.split("values-")[1].split("/")[0]: p for p in glob.glob(f"{base}/values-*/strings.xml")}}
errors = []
tables = {}
for lang, path in files.items():
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as e:
        errors.append(f"{path}: not well-formed XML: {e}")
        continue
    t = {}
    for el in root:
        name = el.get("name")
        if name in t:
            errors.append(f"{lang}: duplicate key {name}")
        t[name] = (el.get("translatable") == "false", "".join(el.itertext()))
    tables[lang] = t
    raw = open(path, encoding="utf-8").read()
    for m in re.finditer(r'<string name="([^"]+)"[^>]*>(.*?)</string>', raw, re.S):
        body = m.group(2)
        if re.search(r"(?<!\\)'", body):
            errors.append(f"{lang}: {m.group(1)} has an unescaped apostrophe")
        if re.search(r"[٠-٩۰-۹]", body):
            errors.append(f"{lang}: {m.group(1)} contains Arabic-Indic digits")
        if re.search(r"%(?![0-9]+\$[sd]|%)", body):
            errors.append(f"{lang}: {m.group(1)} has a placeholder without a position: {body}")

def holders(text):
    return sorted(re.findall(r"%\d+\$[sd]", text))

en = tables.get("en", {})
required = {k for k, (nt, _) in en.items() if not nt}
for lang, t in tables.items():
    if lang == "en":
        continue
    missing = required - set(t)
    extra = set(t) - set(en)
    if missing: errors.append(f"{lang}: missing {sorted(missing)}")
    if extra: errors.append(f"{lang}: extra {sorted(extra)}")
    for k in required & set(t):
        if holders(en[k][1]) != holders(t[k][1]):
            errors.append(f"{lang}: {k} placeholders differ: {holders(en[k][1])} vs {holders(t[k][1])}")
for lang, t in sorted(tables.items()):
    print(f"{lang}: {len(t)} strings ({sum(1 for nt,_ in t.values() if not nt)} translatable)")
print("languages:", ", ".join(sorted(tables)))
if errors:
    print("\n".join("ERROR " + e for e in errors)); sys.exit(1)
print("OK: well-formed, same keys, same placeholders, apostrophes escaped, Latin digits only")
