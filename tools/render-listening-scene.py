"""Render a cast of voices to a 24 kHz mono WAV, with optional ambience."""
import argparse
from array import array
import io
import json
import os
from pathlib import Path
import re
import sys
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
import wave
from xml.sax.saxutils import escape, quoteattr

RATE = 24_000
VOICES = Path(__file__).resolve().parents[1] / "content/telc-b1/audio/voices.json"


def samples(pcm):
    result = array("h")
    result.frombytes(pcm)
    if sys.byteorder != "little":
        result.byteswap()
    return result


def read_wav(file):
    with wave.open(file, "rb") as track:
        if (track.getnchannels(), track.getsampwidth(), track.getframerate()) != (1, 2, RATE):
            raise ValueError(f"{getattr(file, 'name', 'Azure audio')}: expected mono 24 kHz 16-bit PCM WAV")
        if not track.getnframes():
            raise ValueError("Empty audio track")
        return samples(track.readframes(track.getnframes()))


def silence(milliseconds):
    return array("h", [0]) * (RATE * milliseconds // 1000)


def ssml(voice, text):
    speech = quoteattr(voice["speech_locale"])
    body = escape(text)
    if voice["speech_locale"] != voice["voice_locale"]:
        body = f"<lang xml:lang={speech}>{body}</lang>"
    return (f'<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang={speech}>'
            f'<voice name={quoteattr(voice["azure"])}>{body}</voice></speak>')


def synthesize(region, key, voice, text):
    request = Request(f"https://{region}.tts.speech.microsoft.com/cognitiveservices/v1",
                      data=ssml(voice, text).encode(), headers={
                          "Ocp-Apim-Subscription-Key": key,
                          "Content-Type": "application/ssml+xml",
                          "X-Microsoft-OutputFormat": "riff-24khz-16bit-mono-pcm",
                          "User-Agent": "ustami-content",
                      })
    with urlopen(request, timeout=30) as reply:
        return read_wav(io.BytesIO(reply.read()))


def render(args):
    scene = json.loads(args.scene.read_text(encoding="utf-8"))
    voices = json.loads(VOICES.read_text(encoding="utf-8"))
    turns = [(voices[scene["cast"][role]], text) for role, text in scene["turns"]]
    transcript = args.scene.with_name(args.scene.name.removesuffix(".scene.json") + ".txt")
    if transcript.exists() and " ".join(transcript.read_text(encoding="utf-8").split()) != " ".join(" ".join(text.split()) for _, text in turns):
        raise ValueError(f"Scene text differs from {transcript}")
    if not turns or not 1 <= scene["plays"] <= 3 or any(not 0 <= scene[field] <= 120_000 for field in
            ("lead_in_ms", "turn_gap_ms", "repeat_gap_ms", "tail_ms")):
        raise ValueError("Invalid scene timing or empty scene")

    takes = []
    for index, (voice, _) in enumerate(turns, 1):
        take = args.takes / f"{index:03d}.wav" if args.takes else None
        if take and take.is_file():
            takes.append(take)
        else:
            if not args.azure or "azure" not in voice:
                raise ValueError(f"Missing recorded WAV take: {take or 'provide --takes for recorded roles'}")
            takes.append(None)
    if None in takes:
        region = os.environ.get("USTAMI_AZURE_SPEECH_REGION", "")
        key = os.environ.get("USTAMI_AZURE_SPEECH_KEY", "")
        if not re.fullmatch(r"[a-z0-9]+", region) or not key:
            raise ValueError("Set USTAMI_AZURE_SPEECH_REGION and USTAMI_AZURE_SPEECH_KEY")

    speech = array("h")
    turns_gap = silence(scene["turn_gap_ms"])
    for index, ((voice, text), take) in enumerate(zip(turns, takes)):
        if index:
            speech.extend(turns_gap)
        if take:
            with take.open("rb") as file:
                speech.extend(read_wav(file))
        else:
            speech.extend(synthesize(region, key, voice, text))

    if args.ambience:
        with args.ambience.open("rb") as background:
            ambience = read_wav(background)
        gain = 10 ** (args.ambience_db / 20)  # Relative to the input ambience level.
        speech = array("h", (max(-32768, min(32767, round(0.94 * value + gain * ambience[i % len(ambience)])))
                             for i, value in enumerate(speech)))
    output = silence(scene["lead_in_ms"])
    for play in range(scene["plays"]):
        if play:
            output.extend(silence(scene["repeat_gap_ms"]))
        output.extend(speech)
    output.extend(silence(scene["tail_ms"]))
    if sys.byteorder != "little":
        output.byteswap()
    with wave.open(str(args.output), "wb") as track:
        track.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        track.writeframes(output.tobytes())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scene", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--azure", action="store_true", help="Synthesize missing takes using Azure Speech")
    parser.add_argument("--takes", type=Path, help="Directory with 001.wav, 002.wav, etc. in turn order")
    parser.add_argument("--ambience", type=Path, help="Optional mono 24 kHz 16-bit PCM WAV")
    parser.add_argument("--ambience-db", type=int, default=-24, choices=range(-45, -11), metavar="[-45..-12]")
    args = parser.parse_args()
    if not (args.azure or args.takes):
        parser.error("Use --takes, --azure, or both")
    try:
        render(args)
    except HTTPError as error:
        parser.exit(1, f"Azure Speech returned HTTP {error.code}\n")
    except (KeyError, OSError, URLError, ValueError, wave.Error) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
