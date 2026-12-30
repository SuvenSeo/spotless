#!/usr/bin/env python3
"""Offline smoke: generate our own stereo PCM, round-trip real files, run the production Java policy.
Does not simulate MediaExtractor, Compose, hardware, USB, Bluetooth, the Android player or a licensed catalog.
Requires Python 3, FFmpeg/ffprobe, and Java 11+ with jdk.compiler.
"""
from pathlib import Path
import json, math, struct, subprocess, tempfile
from xml.etree import ElementTree
ROOT=Path(__file__).resolve().parents[2]
def run(*args): return subprocess.check_output([str(a) for a in args])
def ff(*args): return run("ffmpeg","-hide_banner","-loglevel","error","-nostdin",*args)
def probe(path):
    return json.loads(run("ffprobe","-v","error","-select_streams","a:0","-show_streams","-of","json",path))["streams"][0]
with tempfile.TemporaryDirectory(prefix="spotless-originals-") as name:
    tmp=Path(name)
    for bits,hz in [(16,44100),(24,96000)]:
        raw=b"".join(int(((1<<(bits-2))-1)*math.sin(2*math.pi*freq*i/hz)).to_bytes(bits//8,"little",signed=True) for i in range(hz//5) for freq in (313,997))
        pcm=tmp/f"input{bits}.pcm";pcm.write_bytes(raw)
        fmt=f"s{bits}le"
        common=["-f",fmt,"-ar",hz,"-ac",2,"-i",pcm]
        for codec,ext in [("flac","flac"),("alac","m4a"),(f"pcm_s{bits}le","wav")]:
            f=tmp/f"{bits}.{ext}";ff(*common,"-c:a",codec,f)
            data=probe(f);assert data["codec_name"]==codec and int(data["sample_rate"])==hz and int(data["channels"])==2
            assert ff("-i",f,"-f",fmt,"-c:a",f"pcm_s{bits}le","-")==raw, (bits,codec)
            if codec=="flac":
                (tmp/f"fl{bits}").write_bytes(f.read_bytes()[:42])
            if codec=="alac":
                # Find the ALACSpecificConfig full atom, not the outer ALAC sample entry.
                payload=f.read_bytes();marker=bytes.fromhex("00000024616c616300000000")
                a=payload.index(marker);assert payload.count(marker)==1
                (tmp/f"al{bits}").write_bytes(payload[a:a+36])
        lossy=tmp/f"{bits}-lossy.m4a";ff(*common,"-c:a","aac",lossy)
        assert probe(lossy)["codec_name"]=="aac"
        assert ff("-i",lossy,"-f",fmt,"-c:a",f"pcm_s{bits}le","-")!=raw
    print("6 lossless fixture PCM round trips byte-exact, 2 AAC negative controls",flush=True)
    src=ROOT/"base/app/src/main/java/com/music/spotui/audio/OriginalAudio.java"
    test=Path(__file__).with_name("OriginalAudioCheck.java")
    subprocess.run(["java","-m","jdk.compiler/com.sun.tools.javac.Main","-d",str(tmp),str(src),str(test)],check=True)
    subprocess.run(["java","-cp",str(tmp),"OriginalAudioCheck",str(tmp)],check=True)
    for f in (ROOT/"base/app/src/main/res").glob("values*/local_original.xml"):
        assert [x.get("name") for x in ElementTree.parse(f).getroot()]==["local_original_open","local_original_not_opened"]
