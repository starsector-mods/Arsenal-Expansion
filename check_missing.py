import json
import os
import glob
import re

def strip_comments(text):
    text = re.sub(r'(?m)^\s*#.*$', '', text)
    text = re.sub(r'(?m)//.*$', '', text)
    return text

def parse_json_lenient(text):
    text = strip_comments(text)
    # Handle trailing commas
    text = re.sub(r',\s*}', '}', text)
    text = re.sub(r',\s*\]', ']', text)
    try:
        return json.loads(text)
    except json.JSONDecodeError as e:
        # If it fails, we will fallback to simple regex
        return None

variants = glob.glob('data/variants/**/*.variant', recursive=True)
hulls = [os.path.basename(f).replace('.ship', '') for f in glob.glob('data/hulls/**/*.ship', recursive=True)]
weapons = [os.path.basename(f).replace('.wpn', '') for f in glob.glob('data/weapons/**/*.wpn', recursive=True)]

# Assume vanilla ships/weapons are fine, we only care if a mod variant references a non-existent mod/vanilla thing.
# But since we don't have vanilla files, we can just extract everything, filter out known mod things, and see what's left.
# Wait, this might produce many false positives for vanilla weapons.
# Let's check for "ae_" prefix to specifically find missing MOD ships/weapons.

missing_hulls = set()
missing_weapons = set()

for var_file in variants:
    with open(var_file, 'r') as f:
        content = f.read()
    
    # regex extract hullId
    hull_match = re.search(r'"hullId"\s*:\s*"([^"]+)"', content)
    if hull_match:
        hull_id = hull_match.group(1)
        if hull_id.startswith('ae_') and hull_id not in hulls:
            missing_hulls.add(hull_id)
            print(f"File {var_file} references missing hull: {hull_id}")

    # regex extract weapons
    weapon_matches = re.findall(r'"WS\s*[0-9A-Za-z]+"\s*:\s*"([^"]+)"', content)
    # Also handle the dict format: "weapons": {"WS 001": "ae_gun"}
    for w_match in weapon_matches:
        if w_match.startswith('ae_') and w_match not in weapons:
            missing_weapons.add(w_match)
            print(f"File {var_file} references missing weapon: {w_match}")

print("Missing hulls count:", len(missing_hulls))
print("Missing weapons count:", len(missing_weapons))
