"""Choose installed iPhone runtimes by version, without assuming device UUIDs."""
import json
import re
import subprocess
import sys

def sim(*args):
    return subprocess.check_output(['xcrun', 'simctl', *args], text=True)

devices = json.loads(sim('list', 'devices', 'available', '--json'))['devices']
runtimes = {}
for key, items in devices.items():
    if '.iOS-' not in key:
        continue
    version = tuple(map(int, key.split('.iOS-')[1].split('-')))
    phones = [item for item in items if item['name'].startswith('iPhone')]
    if phones and version[0] >= 17:
        runtimes[version] = phones
assert runtimes, 'No supported iPhone Simulator runtime available'
compact = sys.argv[1] == 'compact'
version = min(runtimes) if compact else max(runtimes)
def size(item):
    name = item['name']
    if re.search(' SE|mini', name):
        return 0
    if 'Max' in name or 'Plus' in name:
        return 2
    return 1
device = (min if compact else max)(runtimes[version], key=size)
print('Testing', version, device['name'], file=sys.stderr)
print(device['udid'])
