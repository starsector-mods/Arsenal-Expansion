import json
import os
import glob
import re

def strip_comments(text):
    text = re.sub(r'(?m)^\s*#.*$', '', text)
    text = re.sub(r'(?m)//.*$', '', text)
    return text

ships = glob.glob('data/hulls/**/*.ship', recursive=True)
weapons = [os.path.basename(f).replace('.wpn', '') for f in glob.glob('data/weapons/**/*.wpn', recursive=True)]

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

missing_builtin_weapons = set()
missing_builtin_wings = set()

for ship_file in ships:
    with open(ship_file, 'r') as f:
        content = f.read()
    
    # Check builtInWeapons
    biw_match = re.search(r'"builtInWeapons"\s*:\s*{(.*?)}', content, re.DOTALL)
    if biw_match:
        biw_text = biw_match.group(1)
        w_matches = re.findall(r'"[^"]+"\s*:\s*"([^"]+)"', biw_text)
        for w in w_matches:
            if w.startswith('ae_') and w not in weapons and w != "ae_flourish_undershield": # we know this is a module
                missing_builtin_weapons.add(w)
                print(f"File {ship_file} references missing built-in weapon: {w}")

    # Check builtInWings
    biwing_match = re.search(r'"builtInWings"\s*:\s*\[(.*?)\]', content, re.DOTALL)
    if biwing_match:
        biwing_text = biwing_match.group(1)
        wing_matches = re.findall(r'"([^"]+)"', biwing_text)
        for w in wing_matches:
            if w.startswith('ae_') and w not in wings:
                missing_builtin_wings.add(w)
                print(f"File {ship_file} references missing built-in wing: {w}")

print("Missing built-in weapons count:", len(missing_builtin_weapons))
print("Missing built-in wings count:", len(missing_builtin_wings))
