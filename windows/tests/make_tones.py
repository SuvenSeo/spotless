"""Generate a matched, known PCM reference and lossless FLAC, without a network or encoder dependency."""
from __future__ import annotations
import hashlib
import math
import struct
import sys
import wave
from pathlib import Path

RATE, COUNT, BLOCK = 44100, 176400, 3600


def crc(data: bytes, bits: int, polynomial: int) -> bytes:
    value = 0
    for item in data:
        value ^= item << (bits - 8)
        for _ in range(8):
            value = ((value << 1) ^ (polynomial if value & (1 << (bits - 1)) else 0)) & ((1 << bits) - 1)
    return value.to_bytes(bits // 8, 'big')


def comment(text: str) -> bytes:
    value = text.encode('utf-8')
    return struct.pack('<I', len(value)) + value


def create(directory: Path) -> None:
    samples = [round(10000 * math.sin(2 * math.pi * i * 440 / RATE)) for i in range(COUNT)]
    pcm = b''.join(struct.pack('<hh', n, n) for n in samples)
    directory.mkdir(parents=True, exist_ok=True)
    with wave.open(str(directory / 'tone.wav'), 'wb') as reference:
        reference.setparams((2, 2, RATE, COUNT, 'NONE', 'Uncompressed'))
        reference.writeframes(pcm)

    # FLAC fixed-block STREAMINFO; stereo 16-bit, no interchannel decorrelation.
    # Each frame uses independently decodable verbatim subframes (RFC 9639).
    stream = struct.pack('>HH', BLOCK, BLOCK) + bytes(6)
    stream += struct.pack('>Q', RATE << 44 | 1 << 41 | 15 << 36 | COUNT)
    stream += hashlib.md5(pcm, usedforsecurity=False).digest()  # FLAC STREAMINFO field
    tags = ['TITLE=Reference tone', 'ALBUM=QA', 'ARTIST=Spotless test', 'TRACKNUMBER=1', 'DATE=2026']
    comments = comment('Spotless') + struct.pack('<I', len(tags)) + b''.join(map(comment, tags))
    with (directory / 'tone.flac').open('wb') as output:
        output.write(b'fLaC\x00\x00\x00\x22' + stream + b'\x84' + len(comments).to_bytes(3, 'big') + comments)
        for frame, start in enumerate(range(0, COUNT, BLOCK)):
            header = b'\xff\xf8\x79\x18' + struct.pack('>BH', frame, BLOCK - 1)
            subframe = b'\x02' + struct.pack(f'>{BLOCK}h', *samples[start:start + BLOCK])
            payload = header + crc(header, 8, 0x07) + subframe * 2
            output.write(payload + crc(payload, 16, 0x8005))
    (directory / 'tone.lrc').write_text('[ti:Reference tone]\n[00:00.00]Start\n[00:01.50]இசை\n[00:03.00]संगीत\n', encoding='utf-8')
    print(f'4 s × 44.1 kHz × 2 channels × 16 bit; PCM SHA-256 {hashlib.sha256(pcm).hexdigest()}')


if __name__ == '__main__':
    create(Path(sys.argv[1]))
