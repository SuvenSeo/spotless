"""Use artist/catalog artwork in a review screenshot, never in an APK."""
import concurrent.futures
import json
from pathlib import Path
import sys
from urllib.parse import urlencode, urlsplit
from urllib.request import urlopen

albums = {
    "after": 1499385848,  # The Weeknd — After Hours
    "sour": 1560734944,   # Olivia Rodrigo — SOUR
    "vaar": 293939954,    # Vaaranam Aayiram OST
    "ram": 617154241,     # Daft Punk — Random Access Memories
    "rock": 1123241840,   # Rockstar OST
    "param": 1227049864,  # Paramore — After Laughter
    "leo": 1712662870,    # Leo OST
}
destination = Path(sys.argv[1])
destination.mkdir(parents=True, exist_ok=True)

def fetch(item):
    name, album_id = item
    with urlopen("https://itunes.apple.com/lookup?" + urlencode({"id": album_id, "country": "US"}), timeout=15) as result:
        album = next(a for a in json.load(result)["results"] if a.get("collectionId") == album_id)
    source = album["artworkUrl100"].replace("100x100bb", "600x600bb")
    assert urlsplit(source).scheme == "https" and urlsplit(source).hostname.endswith(".mzstatic.com")
    with urlopen(source, timeout=15) as image:
        data = image.read(2_000_000)
    assert data.startswith(b"\xff\xd8"), name
    (destination / (name + ".jpg")).write_bytes(data)

with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:
    list(pool.map(fetch, albums.items()))
