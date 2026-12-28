"""Extract only named screenshots from the UI review journey, leaving PNG pixels intact."""
import json
import os
import re
import subprocess
import tempfile
from pathlib import Path

dest = Path("screenshots")
dest.mkdir(exist_ok=True)
expected = set(re.findall(r'(?:screen|capture)\("(\d\d-[a-z-]+)"',
                          Path("UITests/JourneyTests.swift").read_text()))
assert len(expected) == 20
seen = set()


def collect(name, path):
    if name not in expected or name in seen:
        return
    data = path.read_bytes()
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        (dest / (name + ".png")).write_bytes(data)
        seen.add(name)
        print(name, len(data))


device = Path.home() / "Library/Developer/CoreSimulator/Devices" / os.environ["SIMULATOR_ID"]
for path in device.glob("data/Containers/Data/Application/*/Documents/TuneMindReview/*.png"):
    collect(path.stem, path)

if seen != expected:
    with tempfile.TemporaryDirectory() as temp:
        folder = Path(temp) / "attachments"
        subprocess.run(["xcrun", "xcresulttool", "export", "attachments", "--path",
                        "Tests.xcresult", "--output-path", str(folder)], check=True)
        for test in json.loads((folder / "manifest.json").read_text()):
            for item in test["attachments"]:
                match = re.search(r"review-(\d\d-[a-z-]+)", item.get("suggestedHumanReadableName", ""))
                if match:
                    collect(match.group(1), folder / item["exportedFileName"])

if expected != seen:
    raise SystemExit("Missing review PNGs: " + ", ".join(sorted(expected - seen)))
