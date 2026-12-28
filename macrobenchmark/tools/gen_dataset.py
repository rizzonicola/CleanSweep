#!/usr/bin/env python3
"""Genera dataset benchmark CleanSweep deterministico. Solo stdlib.

Uso:
  python3 gen_dataset.py --count 10000 --out ./bench-dataset --seed 42

Composizione (scalata su --count): 70% uniche, 15% copie esatte in
gruppi da 2-4, 10% varianti simili, 3% stessa size/contenuto diverso,
1% grandi 8000x6000, 0.5% corrotte, resto audio WAV + documenti txt.
Manifest JSON con ground truth (categoria, gruppo atteso, SHA-256).

PNG sintetici != JPEG reali: validi per confronti identici tra run,
non per numeri assoluti da utente reale (vedi docs/PERF.md).
NON eseguito in fase di preparazione dell'harness.
"""
import argparse
import hashlib
import json
import random
import struct
import wave
import zlib
from pathlib import Path


def chunk(tag: bytes, data: bytes) -> bytes:
    return (struct.pack(">I", len(data)) + tag + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))


def _row(w: int, y: int, base: tuple, tweak: bool) -> bytes:
    """Riga RGB gradiente+blocchi; tweak altera un blocco (variante simile)."""
    base_r, base_g, base_b = base
    row = bytearray(b"\x00")
    g = (base_g + y * 255 // 1024) & 0xFF
    for x in range(w):
        block = (x // 64) + (y // 64) * 7
        r = (base_r + x * 255 // max(w, 1) + block * 13) & 0xFF
        b = (base_b + ((x + y) // 32) * 7) & 0xFF
        if tweak and 100 <= x < 132 and 100 <= y < 132:
            r = (r + 8) & 0xFF
        row += bytes((r, g, b))
    return bytes(row)


def png_bytes(w: int, h: int, rng: random.Random,
              text: str = "", tweak_block: bool = False) -> bytes:
    base = tuple(rng.randrange(256) for _ in range(3))
    # 128 righe distinte ripetute: generazione veloce anche a 48 MP,
    # struttura a blocchi sufficiente per pHash/thumbnail.
    strip = [_row(w, y, base, tweak_block) for y in range(min(h, 128))]
    raw = b"".join(strip[y % len(strip)] for y in range(h))
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)
    out = [b"\x89PNG\r\n\x1a\n", chunk(b"IHDR", ihdr)]
    if text:
        out.append(chunk(b"tEXt", b"bench\x00" + text.encode()))
    out.append(chunk(b"IDAT", zlib.compress(raw, 6)))
    out.append(chunk(b"IEND", b""))
    return b"".join(out)


def with_text(template: bytes, text: str) -> bytes:
    """Inserisce chunk tEXt unico prima di IEND (byte diversi, decode uguale)."""
    return (template[:-12]
            + chunk(b"tEXt", b"bench\x00" + text.encode())
            + template[-12:])


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--count", type=int, default=10_000)
    ap.add_argument("--out", type=Path, default=Path("bench-dataset"))
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()
    if args.count < 100:
        raise SystemExit("--count minimo 100")
    rng = random.Random(args.seed)
    root = args.out / "CleanSweepBench"
    root.mkdir(parents=True, exist_ok=True)
    manifest = []
    n = args.count
    sizes = [(1024, 768), (1600, 1200), (2400, 1800), (4000, 3000)]
    templates = {s: png_bytes(*s, rng) for s in sizes}
    big = png_bytes(8000, 6000, rng)

    def emit(name: str, data: bytes, category: str, group):
        p = root / name
        p.write_bytes(data)
        manifest.append({
            "path": f"CleanSweepBench/{name}", "category": category,
            "group": group, "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        })

    # 70% uniche: template + tEXt unico (ogni 20 una davvero nuova)
    for k in range(int(n * 0.70)):
        s = sizes[k % len(sizes)]
        data = (png_bytes(*s, rng, text=f"u{k}") if k % 20 == 0
                else with_text(templates[s], f"u{k}"))
        emit(f"unique_{k:05d}.png", data, "unique", None)

    # 15% copie byte-identiche in gruppi da 2-4
    made, g = 0, 0
    while made < int(n * 0.15):
        s = sizes[g % len(sizes)]
        data = png_bytes(*s, rng, text=f"dup{g}")
        copies = min(2 + (g % 3), int(n * 0.15) - made)
        if copies < 2:  # mai un gruppo exact da 1
            break
        for c in range(copies):
            emit(f"dup_{g:04d}_{c}.png", data, "exact_duplicate", f"exact-{g}")
        made += copies
        g += 1

    # 10% simili: originale + variante con blocco alterato.
    # Stesso seme locale per la coppia: cambia solo il blocco tweak.
    for k in range(int(n * 0.10) // 2):
        s = sizes[k % len(sizes)]
        pair_seed = rng.randrange(1 << 30)
        emit(f"sim_{k:04d}_a.png",
             png_bytes(*s, random.Random(pair_seed), text=f"s{k}"),
             "similar", f"sim-{k}")
        emit(f"sim_{k:04d}_b.png",
             png_bytes(*s, random.Random(pair_seed), text=f"s{k}",
                       tweak_block=True),
             "similar", f"sim-{k}")

    # 3% stessa dimensione file, contenuto diverso
    for k in range(int(n * 0.03)):
        emit(f"samesize_{k:04d}.png",
             png_bytes(1024, 768, rng, text=f"{k:08d}"),
             "same_size", None)

    # 1% grandi 48 MP, 0.5% corrotte/troncate
    for k in range(int(n * 0.01)):
        emit(f"big_{k:03d}.png", with_text(big, f"big{k}"), "big", None)
    for k in range(int(n * 0.005)):
        emit(f"corrupt_{k:03d}.png", templates[(1024, 768)][:512 + k],
             "corrupt", None)

    # Resto fino a count: meta' audio WAV, meta' documenti txt
    rest = n - len(manifest)
    for k in range(rest // 2):
        p = root / f"audio_{k:02d}.wav"
        with wave.open(str(p), "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(8000)
            wf.writeframes(b"\x00\x00" * 8000)
        data = p.read_bytes()
        manifest.append({
            "path": f"CleanSweepBench/{p.name}", "category": "audio",
            "group": None, "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        })
    for k in range(rest - rest // 2):
        emit(f"doc_{k:02d}.txt", (f"bench doc {k}\n" * 100).encode(),
             "document", None)

    manifest_path = args.out / "manifest.json"
    manifest_path.write_text(json.dumps(
        {"seed": args.seed, "count": len(manifest), "files": manifest},
        indent=1))
    exact_groups = len({m["group"] for m in manifest
                        if m["category"] == "exact_duplicate"})
    similar_groups = len({m["group"] for m in manifest
                          if m["category"] == "similar"})
    print(f"files={len(manifest)} exact_groups={exact_groups} "
          f"similar_groups={similar_groups} "
          f"manifest_sha256={hashlib.sha256(manifest_path.read_bytes()).hexdigest()}")


if __name__ == "__main__":
    main()
