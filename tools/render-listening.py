"""Render the author-written demo tracks using Piper and macOS afconvert."""
import argparse
from pathlib import Path
import re
import subprocess
import tempfile
import wave

ROOT = Path(__file__).resolve().parents[1] / "content/telc-b1/audio"


def render(index, model, directory):
    script = (ROOT / f"hoeren-{index}.txt").read_text()
    segments = re.split(r"(?=Nummer )", script.strip()) if index != 2 else [script.strip()]
    fragments = []
    for number, segment in enumerate(segments):
        path = directory / f"{index}-{number}.wav"
        subprocess.run(["piper", "-m", model, "-f", str(path)], input=segment, text=True, check=True)
        with wave.open(str(path)) as clip:
            fragments.append((clip.getparams(), clip.readframes(clip.getnframes())))
    joined = directory / f"{index}.wav"
    with wave.open(str(joined), "wb") as track:
        params = fragments[0][0]
        track.setparams(params)
        def pause(seconds):
            silence = bytes(params.framerate * params.nchannels * params.sampwidth)
            for _ in range(seconds):
                track.writeframes(silence)
        pause(60 if index == 2 else 30)
        for _, frames in fragments:
            track.writeframes(frames)
            if index != 1:
                pause(8)
                track.writeframes(frames)
            pause(10)
    output = directory / f"hoeren-{index}.m4a"
    subprocess.run(["afconvert", "-f", "m4af", "-d", "aac", str(joined), str(output)], check=True)
    (ROOT / output.name).write_bytes(output.read_bytes())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", help="Path to Piper's Thorsten Medium ONNX model")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as work:
        for index in (1, 2, 3):
            render(index, args.model, Path(work))


if __name__ == "__main__":
    main()
