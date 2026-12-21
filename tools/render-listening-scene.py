"""Render a cast of voices to a 24 kHz mono WAV, with optional ambience."""
import argparse
from array import array
from contextlib import closing, nullcontext
import json
from pathlib import Path
import sys
from tempfile import NamedTemporaryFile
import wave
from listening_providers import CLOUD, PROVIDERS, RATE, Takes, Unavailable, pcm_bytes, read_wav
VOICES = Path(__file__).resolve().parents[1] / "content/telc-b1/audio/voices.json"


def silence(milliseconds):
    return array("h", [0]) * (RATE * milliseconds // 1000)


def cast_takes(scene, voices, args):
    by_role = {}
    for index, (role, text) in enumerate(scene["turns"], 1):
        by_role.setdefault(role, []).append((index, text))
    output = {}
    cast = {}
    if args.providers:
        cache = closing(Takes(args.cache, args.monthly_characters))
    else:
        cache = nullcontext()
    with cache as takes:
        for role, turns in by_role.items():
            tracks = {}
            for index, _ in turns:
                path = args.takes / f"{index:03d}.wav" if args.takes else None
                if path and path.is_file():
                    with path.open("rb") as file:
                        tracks[index] = read_wav(file)
            if tracks:
                if len(tracks) != len(turns):
                    raise ValueError(f"{role}: supply all WAV takes for this role to keep the voice consistent")
                output.update(tracks)
                cast[role] = {"provider": "recorded", "profile": scene["cast"][role]}
                continue

            profile = voices[scene["cast"][role]]
            options = dict(profile.get("alternatives", {}))
            if "azure" in profile:
                options["azure"] = {"id": profile["azure"], "reviewed": profile.get("azure_reviewed", False)}
            reasons = []
            for provider in args.providers:
                candidate = options.get(provider)
                if not candidate:
                    continue
                if candidate.get("reviewed") is not True and not args.audition:
                    reasons.append(f"{provider}: voice awaiting review")
                    continue
                voice = {key: value for key, value in candidate.items() if key != "reviewed"}
                voice.update(voice_locale=profile["voice_locale"], speech_locale=profile["speech_locale"])
                try:
                    rendered = takes.role(provider, voice, [text for _, text in turns])
                except Unavailable as error:
                    reasons.append(f"{provider}: {error}")
                    continue
                output.update((index, audio) for (index, _), audio in zip(turns, rendered))
                cast[role] = {"provider": provider, "voice": candidate["id"], "profile": scene["cast"][role],
                              "reviewed": candidate.get("reviewed") is True,
                              **({"engine": candidate["engine"]} if "engine" in candidate else {})}
                break
            else:
                raise ValueError(f"{role}: no usable voice ({'; '.join(reasons) or 'supply recorded WAV takes or a matching voice'})")
            for reason in reasons:
                print(f"{role}: {reason}", file=sys.stderr)
    return output, cast


def render(args):
    scene = json.loads(args.scene.read_text(encoding="utf-8"))
    voices = json.loads(args.voices.read_text(encoding="utf-8"))
    turns = scene["turns"]
    transcript = args.scene.with_name(args.scene.name.removesuffix(".scene.json") + ".txt")
    if transcript.exists() and " ".join(transcript.read_text(encoding="utf-8").split()) != " ".join(" ".join(text.split()) for _, text in turns):
        raise ValueError(f"Scene text differs from {transcript}")
    if not turns or not 1 <= scene["plays"] <= 3 or any(not 0 <= scene[field] <= 120_000 for field in
            ("lead_in_ms", "turn_gap_ms", "repeat_gap_ms", "tail_ms")):
        raise ValueError("Invalid scene timing or empty scene")

    takes, cast = cast_takes(scene, voices, args)
    speech = array("h")
    turns_gap = silence(scene["turn_gap_ms"])
    for index in range(1, len(turns) + 1):
        if index > 1:
            speech.extend(turns_gap)
        speech.extend(takes[index])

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
    with NamedTemporaryFile(dir=args.output.parent, delete=False) as file:
        temporary = Path(file.name)
        try:
            with wave.open(file, "wb") as track:
                track.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
                track.writeframes(pcm_bytes(output))
            file.flush()
            temporary.replace(args.output)
        finally:
            temporary.unlink(missing_ok=True)
    report = {"audition": args.audition, "cast": cast}
    if args.report:
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scene", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--providers", default="", help="Provider order: azure,google,polly,piper")
    parser.add_argument("--azure", action="store_true", help="Use Azure for roles without recorded takes")
    parser.add_argument("--audition", action="store_true", help="Allow voice candidates pending a listening review")
    parser.add_argument("--takes", type=Path, help="Directory with 001.wav, 002.wav, etc. in turn order")
    parser.add_argument("--voices", type=Path, default=VOICES, help="Voice catalogue with audition results")
    parser.add_argument("--report", type=Path, help="Record the selected provider and voice for each role")
    parser.add_argument("--cache", type=Path, default=Path.home() / ".cache/ustami/listening.sqlite3")
    parser.add_argument("--monthly-characters", action="append", default=[], metavar="PROVIDER=LIMIT",
                        help="Conservative byte budget for cloud calls across runs (default: 0)")
    parser.add_argument("--ambience", type=Path, help="Optional mono 24 kHz 16-bit PCM WAV")
    parser.add_argument("--ambience-db", type=int, default=-24, choices=range(-45, -11), metavar="[-45..-12]")
    args = parser.parse_args()
    if args.azure and args.providers:
        parser.error("Use either --azure or --providers")
    args.providers = ["azure"] if args.azure else args.providers.split(",") if args.providers else []
    if any(provider not in PROVIDERS for provider in args.providers) or len(set(args.providers)) != len(args.providers):
        parser.error("Use a list of distinct providers: azure,google,polly,piper")
    if not (args.providers or args.takes):
        parser.error("Use --takes or choose a provider")
    if args.report and args.report.resolve() == args.output.resolve():
        parser.error("The WAV and report need separate output paths")
    try:
        caps = {}
        for cap in args.monthly_characters:
            provider, limit = cap.split("=", 1)
            if provider not in CLOUD or provider in caps or int(limit) < 0:
                raise ValueError("Invalid cloud budget")
            caps[provider] = int(limit)
        args.monthly_characters = caps
        render(args)
    except (KeyError, OSError, ValueError, wave.Error) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
