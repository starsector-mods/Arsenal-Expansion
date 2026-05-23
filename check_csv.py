import csv
import glob
import os

ships = set([os.path.basename(f).replace('.ship', '') for f in glob.glob('data/hulls/**/*.ship', recursive=True)])
csv_ships = set()

with open('data/hulls/ship_data.csv', 'r') as f:
    reader = csv.DictReader(f)
    for row in reader:
        if row.get('id'):
            csv_ships.add(row['id'])

missing_in_csv = ships - csv_ships
missing_in_folder = csv_ships - ships

print("Ships in folder but missing from CSV:", [s for s in missing_in_csv if s.startswith('ae_') or s == 'mimic_decoy' or s == 'torment_reactor'])
print("Ships in CSV but missing from folder:", [s for s in missing_in_folder if s.startswith('ae_')])
