"""Portable project and contract checks. Does not compile Swift."""
import json
import plistlib
import re
import struct
import xml.etree.ElementTree as XML
from pathlib import Path

ios = Path(__file__).resolve().parents[1]
project = ios / 'TuneMind.xcodeproj'
pbx = (project / 'project.pbxproj').read_text()
objects = set(re.findall(r'^\t\t([A-F0-9]{24}) = \{', pbx, re.M))
assert objects and set(re.findall(r'\b[A-F0-9]{24}\b', pbx)) == objects
assert pbx.count("isa = PBXNativeTarget;") == 3
for folder in ['App', 'Tests', 'UITests']:
    for source in (ios / folder).glob('*.swift'):
        assert pbx.count('path = "' + source.relative_to(ios).as_posix() + '";') == 1, source
schemes = list(project.glob('xcshareddata/xcschemes/*.xcscheme'))
assert len(schemes) == 2
for path in schemes:
    scheme = XML.parse(path)
    assert len(scheme.findall('.//TestableReference')) == 2
    for target in scheme.findall('.//BuildableReference'):
        assert target.attrib['BlueprintIdentifier'] in objects
    if path.stem == 'TuneMind':
        assert not scheme.findall('.//StoreKitConfigurationFileReference')
for name in ['Info.plist', 'PrivacyInfo.xcprivacy', 'TuneMind.entitlements']:
    data = plistlib.loads((ios / 'App' / name).read_bytes())
    assert 'UIBackgroundModes' not in data and 'NSAppTransportSecurity' not in data
    assert not data.get('NSPrivacyTracking')
for path in (ios / 'App/Assets.xcassets').rglob('Contents.json'):
    for item in json.loads(path.read_text()).get('images', []):
        image = (path.parent / item['filename']).read_bytes()
        if item['filename'] == 'icon.png':
            assert struct.unpack('>II', image[16:24]) == (1024, 1024)
            assert image[25] == 2
product = json.loads((ios / 'Testing.storekit').read_text())['subscriptionGroups'][0]['subscriptions'][0]
store = (ios / 'App/Store.swift').read_text()
assert product['productID'] in store and 'environment == .xcode' in store
assert 'product.purchase(' not in re.sub(r'#if DEBUG.*?#endif', '', store, flags=re.S)
backend = ios.parent / 'backend/src'
routes = (backend / 'app.ts').read_text()
for route in ['events', 'account', 'billing']:
    assert "'/api/v1/" + route + "'" in routes
assert "'/api/chat'" in routes
for file, fragments in {
    'api/v1/events.ts': ['has_more:', 'next_offset:', 'events }'],
    'api/v1/universalLinks.ts': ['/api/v1/universal-links', 'publicUrl:'],
    'api/v1/account.ts': ['auth_user_deleted: true', "status: 'deleted'"],
    'api/v1/billing.ts': ["'/entitlement'", 'entitlement }'],
    'domain/events/ListeningObservationStorage.ts': ['payload_json: JSON.stringify'],
}.items():
    source = (backend / file).read_text(encoding='utf-8')
    for fragment in fragments:
        assert fragment in source, (file, fragment)
print("Project references, schemes, privacy files, assets, purchase gate and server route markers passed.")
