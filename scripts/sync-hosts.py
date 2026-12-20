"""Check the four app version catalogs. Use --write to update kframe."""
from pathlib import Path
import argparse
import re

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--write', action='store_true')
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
version = re.search(r'^LIB_VERSION=(v[\d.]+)$', (root / 'gradle.properties').read_text(), re.M)[1]
hosts = ['AirDice/AirdiceAndroid', 'Speedometer/SpeedometerAndroid', 'MyTracks/MyTracksAndroid', 'StepToday']
for host in hosts:
    path = root.parent / host / 'gradle/libs.versions.toml'
    original = path.read_text()
    coordinates = [line for line in original.splitlines() if 'com.github.karsonluos.agame-common:' in line]
    if not coordinates or any('version.ref = "kframe"' not in line for line in coordinates):
        raise SystemExit(f'{host}: unexpected version reference')
    # Verify actual app dependencies, not only the aliases available to Gradle.
    script = (path.parents[1] / 'app/build.gradle.kts').read_text()
    required = ['frame', 'gpay', 'adsui', 'admob.next.gen']
    if host != hosts[0]:
        required += ['sportcore', 'sportui', 'trajectory', 'ilocation', 'imap']
    if host in hosts[2:]:
        required += ['paywallui']
    bindings = set(re.findall(r'^\s*implementation\(libs\.agame\.([\w.]+)\)', script, re.M))
    catalog = {m[1] for line in coordinates if (m := re.match(
        r'^agame-([\w-]+)\s*=\s*\{\s*module\s*=\s*"com.github.karsonluos.agame-common:\1"', line))}
    # These provider modules export their corresponding interfaces with Gradle api().
    providers = {'ilocation': {'googlelocation', 'mapboxlocation', 'amaplocation'},
                 'imap': {'googlemap', 'mapboxmap', 'openfreemap', 'osmmap', 'amapmap'}}
    active = {alias.replace('.', '-') for alias in bindings} & catalog
    for alias in required:
        key = alias.replace('.', '-')
        if not active.intersection({key} | providers.get(key, set())):
            raise SystemExit(f'{host}: missing {alias} binding')
    updated, count = re.subn(r'^kframe = "v[\d.]+"$', f'kframe = "{version}"', original, flags=re.M)
    if count != 1:
        raise SystemExit(f'{host}: expected one kframe version')
    if updated != original:
        if not args.write:
            raise SystemExit(f'Out of date: {path}')
        path.write_text(updated)
    print(host, version, len(coordinates))
