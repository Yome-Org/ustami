"""Build a listening track from recordings of real people: one narrator reads the instructions, a recipe names the excerpts.

A new track needs only audio/<name>.cut.json, see content/README.md."""
import argparse
import array
import hashlib
import json
import math
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
import urllib.request
import wave

RATE = 44_100
ROOT = Path(__file__).resolve().parents[1] / "content/telc-b1/audio"
NARRATOR = "Piper Thorsten High"  # One voice for all tracks: the learner can tell instructions from the texts at once.
NARRATOR_MODEL = "de_DE-thorsten-high.onnx"
RULES = "Entscheiden Sie bei jeder Aussage, ob sie richtig oder falsch ist. Markieren Sie Ihre Antworten."
FIRST = ("einundvierzig", "zweiundvierzig", "dreiundvierzig", "vierundvierzig", "fünfundvierzig")
THIRD = ("sechsundfünfzig", "siebenundfünfzig", "achtundfünfzig", "neunundfünfzig", "sechzig")
TITLES = {1: "eins", 2: "zwei", 3: "drei"}
LOUDNESS = -20  # dBFS, mean loudness of speech without pauses
BREATH = 1  # Seconds after a text. The learner starts each part and can answer after the recording, so longer silence only delays.
CHECK = "Nummer eins. Nummer zwei. Nummer drei."


def convert(source, output, audio_format, encoding, *options):
    subprocess.run(["afconvert", "-f", audio_format, "-d", encoding, *options, str(source), str(output)], check=True)


def pcm(path):
    """Mono samples of any file macOS can read. afconvert may write an extended WAV header, so the data chunk is found by name."""
    with TemporaryDirectory() as folder:
        wav = Path(folder) / "take.wav"
        convert(path, wav, "WAVE", f"LEI16@{RATE}", "-c", "1")
        body = wav.read_bytes()
    start = body.index(b"data") + 8
    size = int.from_bytes(body[start - 4:start], "little")
    return array.array("h", body[start:start + size // 2 * 2])


def level(samples):
    """Loudness of speech in dBFS: quiet frames are pauses and do not count."""
    size = RATE // 20
    frames = [sum(x * x for x in samples[at:at + size:4]) / (size / 4) for at in range(0, len(samples) - size, size)]
    loud = sorted(frames)[len(frames) // 2:]
    return 10 * math.log10(max(1, sum(loud) / max(1, len(loud)))) - 20 * math.log10(32768)


def balance(samples):
    """Bring the excerpt to the common loudness without clipping, and soften both edges of the cut."""
    peak = max(1, max(abs(x) for x in samples))
    gain = min(10 ** ((LOUDNESS - level(samples)) / 20), 0.89 * 32767 / peak)
    fade = RATE // 50
    edge = lambda at: min(1, at / fade, (len(samples) - 1 - at) / fade)
    return array.array("h", (round(x * gain * edge(at)) for at, x in enumerate(samples)))


def fetch(text, folder):
    """Sources stay outside Git. The recipe pins their hash, so a changed original cannot slip in."""
    path = folder / (text["sha256"] + Path(text["file"]).suffix)
    if not path.exists():
        if not text["file"].startswith("https://"):
            raise ValueError(f"unexpected source {text['file']}")
        request = urllib.request.Request(text["file"], headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(request, timeout=120) as response:
            body = response.read()
        if hashlib.sha256(body).hexdigest() != text["sha256"]:
            raise ValueError(f"{text['file']}: the original has changed, check it and its licence again")
        path.write_bytes(body)
    if hashlib.sha256(path.read_bytes()).hexdigest() != text["sha256"]:
        raise ValueError(f"{path.name}: damaged download")
    return path


def excerpt(text, folder):
    """Cuts are seconds of the original. A short silence keeps every join audible."""
    samples = pcm(fetch(text, folder))
    parts = []
    for start, end in text["cuts"]:
        if not 0 <= start < end <= len(samples) / RATE + 0.05:
            raise ValueError(f"{text['file']}: cut {start}–{end} is outside the recording")
        parts.append(balance(samples[round(start * RATE):round(end * RATE)]))
    joined = parts[0]
    for part in parts[1:]:
        joined = joined + array.array("h", bytes(round(1.2 * RATE) * 2)) + part
    return joined


def stages(part, count):
    """The exam script around the texts. Numbers in the result point to the texts of the recipe."""
    say = lambda text: ("sprecher", text)
    if part == 2:
        body = [say(f"Sie hören gleich ein Gespräch und bearbeiten dazu zehn Aufgaben. Das Gespräch hören Sie zweimal. {RULES} "
                    "Lesen Sie nun die Aufgaben sechsundvierzig bis fünfundfünfzig. Dafür haben Sie eine Minute Zeit."),
                ("pause", 60), say("Jetzt beginnt das Gespräch."), ("pause", 1.5), ("text", 0), ("pause", 62),
                say("Sie hören das Gespräch jetzt ein zweites Mal. Prüfen Sie dabei Ihre Antworten."),
                ("pause", 1.5), ("text", 0), ("pause", BREATH)]
    elif part == 1 and count == len(FIRST):
        body = [say(f"Sie hören fünf kurze Texte, jeden Text einmal. {RULES} Lesen Sie jetzt die Aufgaben einundvierzig bis "
                    "fünfundvierzig. Dafür haben Sie dreißig Sekunden Zeit."),
                ("pause", 30), say("Jetzt beginnen die Hörtexte."), ("pause", 1)]
        for index, number in enumerate(FIRST):
            body += [say(f"Aufgabe {number}."), ("pause", 1.5), ("text", index), ("pause", BREATH)]
    elif part == 3 and count == len(THIRD):
        body = [say(f"Sie hören fünf kurze Ansagen. Jede Ansage wird zweimal abgespielt. {RULES} "
                    "Die Aufgaben kommen einzeln an die Reihe."), ("pause", 1)]
        for index, number in enumerate(THIRD):
            body += [say(f"Lesen Sie jetzt Aufgabe {number}."), ("pause", 5), say("Jetzt hören Sie die Ansage."), ("pause", 1.5),
                     ("text", index), ("pause", BREATH), say("Die Ansage kommt jetzt noch einmal."), ("pause", 1.5),
                     ("text", index), ("pause", BREATH)]
    else:
        raise ValueError(f"part {part} cannot have {count} texts")
    return [say(f"Hörverstehen, Teil {TITLES[part]}."), ("pause", 1.5), *body, say(f"Damit endet Teil {TITLES[part]} des Hörverstehens.")]


def speak(text, model, takes, folder):
    if text not in takes:
        path = folder / "voice.wav"
        subprocess.run(["piper", "-m", str(model), "-f", str(path)], input=text.encode(), check=True, stderr=subprocess.DEVNULL)
        takes[text] = balance(pcm(path))
    return takes[text]


def save(samples, target, folder, texts=(), title=None):
    wav = folder / "track.wav"
    with wave.open(str(wav), "wb") as track:
        track.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        track.writeframes(samples.tobytes())
    convert(wav, target, "m4af", "aac")
    if texts:
        from mutagen.mp4 import MP4  # The credit travels with the file even when it is downloaded on its own.
        media = MP4(target)
        media["\xa9nam"] = title
        media["\xa9ART"] = " / ".join(dict.fromkeys(name for text in texts for name in text["speakers"]))
        media["cprt"] = " / ".join(dict.fromkeys(text["license"] for text in texts))
        media["\xa9cmt"] = "Quellen: " + " · ".join(dict.fromkeys(text["page"] for text in texts)) + ". Ustami: Schnitt, Lautstärke, Ansagen und Pausen."
        media.save()


def build(path, destination, sources, model, takes, folder):
    name = path.name[:-len(".cut.json")]
    recipe = json.loads(path.read_text(encoding="utf-8"))
    texts = recipe["texts"]
    audio = [excerpt(text, sources) for text in texts]
    track, lines, heard = array.array("h"), [], set()
    for kind, value in stages(recipe["part"], len(texts)):
        if kind == "pause":
            track.extend(array.array("h", bytes(round(value * RATE) * 2)))
        elif kind == "sprecher":
            track.extend(speak(value, model, takes, folder))
            lines.append("Sprecher: " + value)
        else:
            track.extend(audio[value])
            lines.append("[Wiederholung]" if value in heard else texts[value]["transcript"])
            heard.add(value)
    save(track, destination / f"{name}.m4a", folder, texts, recipe["title"])
    (destination / f"{name}.txt").write_text("\n\n".join(lines) + "\n", encoding="utf-8")
    print(f"{name}: {len(track) / RATE:.1f} s, texts " + ", ".join(f"{len(item) / RATE:.1f}" for item in audio))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("narrator", type=Path, help=f"path to {NARRATOR_MODEL}")
    parser.add_argument("destination", type=Path)
    parser.add_argument("--sources", type=Path, required=True, help="folder for downloaded originals")
    parser.add_argument("--only", help="regular expression for track names")
    args = parser.parse_args()
    if args.narrator.name != NARRATOR_MODEL:
        sys.exit(f"Every track uses the same narrator: {NARRATOR_MODEL}")
    for folder in (args.destination, args.sources):
        folder.mkdir(parents=True, exist_ok=True)
    wanted = lambda name: not args.only or re.fullmatch(args.only, name)
    takes = {}
    with TemporaryDirectory() as working:
        work = Path(working)
        for path in sorted(ROOT.glob("*.cut.json")):
            if wanted(path.name[:-len(".cut.json")]):
                build(path, args.destination, args.sources, args.narrator, takes, work)
        if wanted("check"):
            save(speak(CHECK, args.narrator, takes, work), args.destination / "check.m4a", work)


if __name__ == "__main__":
    main()
