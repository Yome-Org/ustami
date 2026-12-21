"""Build the narrated telc B1 listening tracks from author scripts and, optionally, the KIT MP3."""
import argparse
import json
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
import wave

RATE = 44_100
ROOT = Path(__file__).resolve().parents[1] / "content/telc-b1/audio"
KIT_SOURCE = "https://doi.org/10.5445/IR/1000184148"
KIT_TRACK = "hoeren-2-kit-verkehr-narrated"
LICENSE = "https://creativecommons.org/licenses/by-sa/4.0/"


def convert(source, output, audio_format, encoding):
    subprocess.run(["afconvert", "-f", audio_format, "-d", encoding, str(source), str(output)], check=True)


def read_pcm(path, start=0, end=None):
    with wave.open(str(path), "rb") as track:
        if (track.getnchannels(), track.getsampwidth(), track.getframerate()) != (1, 2, RATE):
            raise ValueError(f"{path.name}: expected a mono 16-bit {RATE} Hz recording")
        track.setpos(start)
        length = (end if end is not None else track.getnframes()) - start
        audio = track.readframes(length)
        if len(audio) != length * 2:
            raise ValueError(f"{path.name}: incomplete recording")
        return audio


def script(number):
    text = (ROOT / f"hoeren-{number}.txt").read_text(encoding="utf-8").strip()
    return re.split(r"Nummer (?:eins|zwei|drei|vier|fünf)\. ", text)[1:]


def render(stem, stages, work, destination, narrator, demo):
    wav = work / f"{stem}.wav"
    transcript = []
    takes = {}
    with wave.open(str(wav), "wb") as track:
        track.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        for voice, value in stages:
            if voice == "pause":
                track.writeframesraw(bytes(round(value * RATE) * 2))
                continue
            if voice == "kit":
                track.writeframesraw(value)
                transcript.append("[Gespräch: " + ("erster Durchgang." if not any(t.startswith("[Gespräch:") for t in transcript) else "zweiter Durchgang.") + "]")
                continue
            if (voice, value) not in takes:
                syllables = work / "voice.wav"
                converted = work / "voice-44k.wav"
                syllables.unlink(missing_ok=True)
                converted.unlink(missing_ok=True)
                model = narrator if voice == "sprecher" else demo
                subprocess.run(["piper", "-m", str(model), "-f", str(syllables)], input=value.encode(), check=True)
                convert(syllables, converted, "WAVE", "LEI16@44100")
                takes[voice, value] = read_pcm(converted)
            track.writeframesraw(takes[voice, value])
            transcript.append(("Sprecher: " if voice == "sprecher" else "") + value.strip())
    m4a = destination / (stem + ".m4a")
    convert(wav, m4a, "m4af", "aac")
    with wave.open(str(wav), "rb") as track:
        seconds = track.getnframes() / RATE
    if stem == KIT_TRACK:
        source_text = (ROOT / "hoeren-2-kit-verkehr.txt").read_text(encoding="utf-8").strip()
        transcript.insert(transcript.index("[Gespräch: erster Durchgang.]") + 1, source_text)
        from mutagen.mp4 import MP4  # Нужен только для авторства в метаданных записи KIT.
        media = MP4(m4a)
        media["\xa9nam"] = "Bus, Bahn und Auto – Hören 2 (KIT-Ausschnitt)"
        media["\xa9ART"] = "Gabi Zachmann / Nadine Kostorz-Weiß / Karlsruher Institut für Technologie (KIT)"
        media["cprt"] = "CC BY-SA 4.0 · " + LICENSE
        media["\xa9cmt"] = (f"Zwischen Stau, Sharing und Schiene. Quelle: {KIT_SOURCE} · Ausschnitt 21:57.83–24:49.16. "
                             "Ustami: Schnitt, zwei Durchgänge, gesprochene Anweisungen und Pausen.")
        media.save()
    (destination / (stem + ".txt")).write_text("\n\n".join(transcript) + "\n", encoding="utf-8")
    return seconds


def conversation(interview, rules):
    """Hören 2: one minute to read, then the same conversation twice."""
    return [("sprecher", f"Sie hören gleich ein Gespräch und bearbeiten dazu zehn Aufgaben. "
                         f"Das Gespräch hören Sie zweimal. {rules} "
                         "Lesen Sie nun die Aufgaben sechsundvierzig bis fünfundfünfzig. "
                         "Dafür haben Sie eine Minute Zeit."),
            ("pause", 60), ("sprecher", "Jetzt beginnt das Gespräch."), ("pause", 1.5), *interview,
            ("pause", 62), ("sprecher", "Sie hören das Gespräch jetzt ein zweites Mal. Prüfen Sie dabei Ihre Antworten."),
            ("pause", 1.5), *interview, ("pause", 60)]


def third(words, rules):
    """Hören 3: every announcement has its own task and is played twice."""
    stages = [("sprecher", f"Sie hören fünf kurze Ansagen. Jede Ansage wird zweimal abgespielt. {rules} "
                           "Die Aufgaben kommen einzeln an die Reihe."), ("pause", 1)]
    for number, text in zip(words[5:], script(3)):
        stages.extend([("sprecher", f"Lesen Sie jetzt Aufgabe {number}."), ("pause", 5),
                      ("sprecher", "Jetzt hören Sie die Ansage."), ("pause", 1.5), ("text", text), ("pause", 5),
                      ("sprecher", "Die Ansage kommt jetzt noch einmal."), ("pause", 1.5), ("text", text), ("pause", 9)])
    return stages


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("narrator_model", type=Path)
    parser.add_argument("demo_model", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--kit", type=Path, help="Original KIT MP3, needed only for the KIT practice track")
    args = parser.parse_args()
    args.destination.mkdir(parents=True, exist_ok=True)
    rules = "Entscheiden Sie bei jeder Aussage, ob sie richtig oder falsch ist. Markieren Sie Ihre Antworten."
    words = ("einundvierzig", "zweiundvierzig", "dreiundvierzig", "vierundvierzig", "fünfundvierzig",
             "sechsundfünfzig", "siebenundfünfzig", "achtundfünfzig", "neunundfünfzig", "sechzig")
    titles = ("eins", "zwei", "drei")
    with TemporaryDirectory() as working:
        work = Path(working)
        first = [("sprecher", f"Sie hören fünf kurze Texte, jeden Text einmal. {rules} "
                               "Lesen Sie jetzt die Aufgaben einundvierzig bis fünfundvierzig. "
                               "Dafür haben Sie dreißig Sekunden Zeit."),
                 ("pause", 30), ("sprecher", "Jetzt beginnen die Hörtexte."), ("pause", 1)]
        for number, text in zip(words[:5], script(1)):
            first.extend([("sprecher", f"Aufgabe {number}."), ("pause", 1.5), ("text", text), ("pause", 18)])
        turns = json.loads((ROOT / "hoeren-2.scene.json").read_text(encoding="utf-8"))["turns"]
        interview = [stage for _, text in turns for stage in (("text", text), ("pause", 0.45))]
        tracks = {"hoeren-1-narrated": (1, first), "hoeren-2-narrated": (2, conversation(interview, rules)),
                  "hoeren-3-narrated": (3, third(words, rules))}
        if args.kit:
            kit_wav = work / "kit.wav"
            convert(args.kit, kit_wav, "WAVE", "LEI16")
            tracks[KIT_TRACK] = (2, conversation([("kit", read_pcm(kit_wav, 58_116_303, 65_671_956))], rules))
        for stem, (part, stages) in tracks.items():
            stages = ([("sprecher", f"Hörverstehen, Teil {titles[part - 1]}."), ("pause", 1.5)] + stages
                      + [("sprecher", f"Damit endet Teil {titles[part - 1]} des Hörverstehens.")])
            seconds = render(stem, stages, work, args.destination, args.narrator_model, args.demo_model)
            print(f"{stem}: {seconds:.2f} s")


if __name__ == "__main__":
    main()
