import csv
import glob
import os

wings_to_variant = {}
try:
    with open('data/hulls/wing_data.csv', 'r') as f:
        reader = csv.DictReader(f)
        for row in reader:
            if row.get('id') and row.get('variant'):
                wings_to_variant[row['id']] = row['variant']
except Exception as e:
    print("Error reading wing_data:", e)

# get variant to hull mapping
variant_to_hull = {}
variants = glob.glob('data/variants/**/*.variant', recursive=True)
for v in variants:
    with open(v, 'r') as f:
        content = f.read()
        import re
        hull_match = re.search(r'"hullId"\s*:\s*"([^"]+)"', content)
        if hull_match:
            var_id = os.path.basename(v).replace('.variant', '')
            variant_to_hull[var_id] = hull_match.group(1)

# print out wings that correspond to these supposedly unused hulls
unused_hulls = ['ae_phosphor', 'ae_reaver', 'ae_peon', 'ae_phoenix', 'ae_parapet', 'ae_daemon', 'ae_swallow', 'ae_mantidae', 'ae_pike', 'ae_bombardier', 'ae_flicker', 'ae_borer_upgraded', 'ae_mimic', 'ae_cackle', 'ae_brattice']

faction_files = glob.glob('data/world/factions/*.faction') + ['data/world/factions/default_ship_roles.json']
faction_content = ""
for ff in faction_files:
    with open(ff, 'r') as f:
        faction_content += f.read()

still_unused = []

for h in unused_hulls:
    # check if any wing uses a variant that uses this hull
    used_as_wing = False
    for wing_id, var_id in wings_to_variant.items():
        if variant_to_hull.get(var_id) == h:
            if wing_id in faction_content:
                used_as_wing = True
                break
    
    if not used_as_wing:
        still_unused.append(h)

print("Hulls truly unused in factions:", still_unused)

