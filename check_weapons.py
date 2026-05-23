import csv
import glob
import os

weapons = set([os.path.basename(f).replace('.wpn', '') for f in glob.glob('data/weapons/**/*.wpn', recursive=True)])
csv_weapons = set()

with open('data/weapons/weapon_data.csv', 'r') as f:
    reader = csv.DictReader(f)
    for row in reader:
        if row.get('id'):
            csv_weapons.add(row['id'])

missing_in_csv = weapons - csv_weapons
missing_in_folder = csv_weapons - weapons

print("Weapons in folder but missing from CSV:", [w for w in missing_in_csv if w.startswith('ae_') or w == 'mimic_decoy'])
print("Weapons in CSV but missing from folder:", [w for w in missing_in_folder if w.startswith('ae_')])
