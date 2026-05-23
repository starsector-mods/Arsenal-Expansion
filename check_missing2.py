import json
import os
import glob
import re

def strip_comments(text):
    text = re.sub(r'(?m)^\s*#.*$', '', text)
    text = re.sub(r'(?m)//.*$', '', text)
    return text

variants = glob.glob('data/variants/**/*.variant', recursive=True)
hulls = [os.path.basename(f).replace('.ship', '') for f in glob.glob('data/hulls/**/*.ship', recursive=True)]
weapons = [os.path.basename(f).replace('.wpn', '') for f in glob.glob('data/weapons/**/*.wpn', recursive=True)]
# read wings from wing_data.csv
wings = []
try:
    with open('data/hulls/wing_data.csv', 'r') as f:
        lines = f.readlines()
        for i, line in enumerate(lines):
            if i == 0: continue
            parts = line.split(',')
            if len(parts) > 1 and parts[1].strip():
                wings.append(parts[0].strip())
except Exception:
    pass

missing_hulls = set()
missing_weapons = set()
missing_wings = set()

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

    # extract wings (simple regex for strings in "wings": [ ... ])
    wings_match = re.search(r'"wings"\s*:\s*\[(.*?)\]', content, re.DOTALL)
    if wings_match:
        w_list = re.findall(r'"([^"]+)"', wings_match.group(1))
        for w in w_list:
            if w.startswith('ae_') and w not in wings:
                missing_wings.add(w)
                print(f"File {var_file} references missing wing: {w}")

    # extract weapons correctly (under weaponGroups)
    wg_match = re.search(r'"weaponGroups"\s*:\s*\[(.*?)\]\s*,\s*"(wings|modules)"', content, re.DOTALL)
    if not wg_match:
        wg_match = re.search(r'"weaponGroups"\s*:\s*\[(.*?)\]\s*}', content, re.DOTALL)
        
    if wg_match:
        wg_text = wg_match.group(1)
        w_matches = re.findall(r'"WS\s*[0-9A-Za-z]+"\s*:\s*"([^"]+)"', wg_text)
        for w_match in w_matches:
            if w_match.startswith('ae_') and w_match not in weapons:
                missing_weapons.add(w_match)
                print(f"File {var_file} references missing weapon: {w_match}")

print("Missing hulls count:", len(missing_hulls))
print("Missing weapons count:", len(missing_weapons))
print("Missing wings count:", len(missing_wings))
