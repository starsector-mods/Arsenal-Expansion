import glob
import os
import re

# Exclude known modules and deco
exclude_hulls = ['ae_flourish_undershield', 'mimic_decoy', 'torment_reactor']

# Get all AE hulls
hulls = [os.path.basename(f).replace('.ship', '') for f in glob.glob('data/hulls/**/*.ship', recursive=True)]
ae_hulls = [h for h in hulls if h.startswith('ae_') and h not in exclude_hulls]

# We should also check for fighters (wings) because they don't have variants in the same way
wings = []
try:
    with open('data/hulls/wing_data.csv', 'r') as f:
        for i, line in enumerate(f):
            if i == 0: continue
            parts = line.split(',')
            if len(parts) > 1 and parts[1].strip():
                wings.append(parts[0].strip())
except Exception:
    pass

variants = glob.glob('data/variants/**/*.variant', recursive=True)
hull_to_variants = {h: set() for h in ae_hulls}

for v in variants:
    with open(v, 'r') as f:
        content = f.read()
        hull_match = re.search(r'"hullId"\s*:\s*"([^"]+)"', content)
        if hull_match:
            h_id = hull_match.group(1)
            if h_id in hull_to_variants:
                var_id = os.path.basename(v).replace('.variant', '')
                hull_to_variants[h_id].add(var_id)
                var_id_match = re.search(r'"variantId"\s*:\s*"([^"]+)"', content)
                if var_id_match:
                    hull_to_variants[h_id].add(var_id_match.group(1))

# Read faction files and default_ship_roles.json
faction_files = glob.glob('data/world/factions/*.faction') + ['data/world/factions/default_ship_roles.json']
faction_content = ""
for ff in faction_files:
    with open(ff, 'r') as f:
        faction_content += f.read()

unused_hulls = []
for h in ae_hulls:
    if h in faction_content:
        continue
    used = False
    for v in hull_to_variants[h]:
        if v in faction_content:
            used = True
            break
    
    # If it's a fighter wing, we should check if the wing ID is in the faction content
    # The ship ID is used for the fighter, but factions assign the wing ID
    # We can check if any wing ending in "_wing" associated with this ship is used
    if not used:
        # A simple check: if h + "_wing" is in faction_content
        if h + "_wing" in faction_content:
            used = True
        else:
            # Let's check all wings to see if any contain this hull ID
            # (In wing_data.csv, the variant might refer to it)
            pass

    if not used:
        unused_hulls.append(h)

print("Unused AE ships (hulls) in factions:")
for u in unused_hulls:
    print(f" - {u}")
