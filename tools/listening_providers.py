"""Batch speech adapters and local accounting for listening scenes."""
import base64
from datetime import datetime, timezone
import hashlib
import io
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
from tempfile import TemporaryDirectory
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
import wave
from array import array
from xml.sax.saxutils import escape, quoteattr

RATE = 24_000
CLOUD = ("azure", "google", "polly")
PROVIDERS = (*CLOUD, "piper")


class Unavailable(Exception):
    """The renderer can switch to another voice for the entire role."""


class BudgetReached(Unavailable):
    pass


def samples(pcm):
    result = array("h")
    result.frombytes(pcm)
    if sys.byteorder != "little":
        result.byteswap()
    return result


def pcm_bytes(audio):
    if sys.byteorder == "little":
        return audio.tobytes()
    copy = audio[:]
    copy.byteswap()
    return copy.tobytes()


def resample(audio, rate):
    if rate == RATE:
        return audio
    result = array("h")
    for frame in range((len(audio) * RATE + rate - 1) // rate):
        index, fraction = divmod(frame * rate, RATE)
        following = audio[min(index + 1, len(audio) - 1)]
        result.append(round((audio[index] * (RATE - fraction) + following * fraction) / RATE))
    return result


def read_wav(file, *, convert=False):
    with wave.open(file, "rb") as track:
        rate = track.getframerate()
        if (track.getnchannels(), track.getsampwidth()) != (1, 2) or (not convert and rate != RATE):
            raise ValueError(f"{getattr(file, 'name', 'provider audio')}: expected mono 24 kHz 16-bit PCM WAV")
        audio = samples(track.readframes(track.getnframes()))
    if not audio or not any(audio):
        raise ValueError("Empty or silent audio track")
    return resample(audio, rate)


def request_bytes(provider, request):
    try:
        with urlopen(request, timeout=30) as reply:
            return reply.read()
    except HTTPError as error:
        body = error.read(8192) if provider == "google" and error.code == 403 else b""
        if error.code == 429 or error.code >= 500 or b'"rateLimitExceeded"' in body or b'"quotaExceeded"' in body:
            raise Unavailable(f"HTTP {error.code}, unavailable or over quota") from None
        raise ValueError(f"{provider}: HTTP {error.code}") from None
    except (TimeoutError, URLError):
        raise Unavailable("connection unavailable") from None


def azure(voice, text):
    region = os.environ.get("USTAMI_AZURE_SPEECH_REGION", "")
    key = os.environ.get("USTAMI_AZURE_SPEECH_KEY", "")
    if not re.fullmatch(r"[a-z0-9]+", region) or not key:
        raise Unavailable("set USTAMI_AZURE_SPEECH_REGION and USTAMI_AZURE_SPEECH_KEY")
    speech = quoteattr(voice["speech_locale"])
    body = escape(text)
    if voice["speech_locale"] != voice["voice_locale"]:
        body = f"<lang xml:lang={speech}>{body}</lang>"
    markup = (f'<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang={speech}>'
              f'<voice name={quoteattr(voice["id"])}>{body}</voice></speak>')
    request = Request(f"https://{region}.tts.speech.microsoft.com/cognitiveservices/v1",
                      data=markup.encode(), headers={
                          "Content-Type": "application/ssml+xml",
                          "X-Microsoft-OutputFormat": "riff-24khz-16bit-mono-pcm", "User-Agent": "ustami-content",
                      })
    request.add_unredirected_header("Ocp-Apim-Subscription-Key", key)
    return read_wav(io.BytesIO(request_bytes("azure", request)))


def command(argv, *, env=None, text=None):
    try:
        return subprocess.run(argv, env=env, input=text, capture_output=True, timeout=60, check=False)
    except (FileNotFoundError, subprocess.TimeoutExpired):
        raise Unavailable(f"{argv[0]} is missing or timed out") from None


def google_auth():
    project = os.environ.get("USTAMI_GOOGLE_SPEECH_PROJECT")
    if not project:
        raise Unavailable("set USTAMI_GOOGLE_SPEECH_PROJECT")
    token = command(["gcloud", "auth", "application-default", "print-access-token"])
    if token.returncode or not token.stdout.strip():
        raise Unavailable("Google Application Default Credentials unavailable")
    return project, token.stdout.decode().strip()


def google(voice, text, auth):
    project, token = auth
    body = {"input": {"text": text}, "voice": {"languageCode": voice["speech_locale"], "name": voice["id"]},
            "audioConfig": {"audioEncoding": "LINEAR16", "sampleRateHertz": RATE}}
    request = Request("https://texttospeech.googleapis.com/v1/text:synthesize", data=json.dumps(body).encode(),
                      headers={"x-goog-user-project": project, "Content-Type": "application/json"})
    request.add_unredirected_header("Authorization", f"Bearer {token}")
    audio = base64.b64decode(json.loads(request_bytes("google", request))["audioContent"], validate=True)
    return read_wav(io.BytesIO(audio))


def polly(voice, text):
    with TemporaryDirectory() as work:
        path = Path(work) / "take.pcm"
        request = {"VoiceId": voice["id"], "LanguageCode": voice["speech_locale"], "Engine": voice["engine"],
                   "OutputFormat": "pcm", "SampleRate": "16000", "Text": text, "TextType": "text"}
        response = command(["aws", "--no-cli-pager", "polly", "synthesize-speech",
                            "--cli-input-json", json.dumps(request), str(path)],
                           env=dict(os.environ, AWS_MAX_ATTEMPTS="1"))
        if response.returncode:
            message = response.stderr
            if any(code in message for code in (b"Throttling", b"TooManyRequests", b"ServiceFailure", b"LimitExceeded",
                                                  b"ServiceUnavailable", b"Could not connect", b"Unable to locate credentials",
                                                  b"must specify a region", b"ExpiredToken")):
                raise Unavailable("temporarily unavailable or over quota")
            raise ValueError(f"Polly request failed (AWS CLI exit {response.returncode})")
        audio = samples(path.read_bytes())
        if not audio or not any(audio):
            raise ValueError("Empty or silent Polly audio")
        return resample(audio, 16_000)


def piper_model(voice):
    folder = os.environ.get("USTAMI_PIPER_MODELS")
    if not folder:
        raise Unavailable("set USTAMI_PIPER_MODELS")
    model = Path(folder) / (voice["id"] + ".onnx")
    config = model.with_suffix(".onnx.json")
    if not model.is_file() or not config.is_file():
        raise Unavailable(f"Piper model {voice['id']} is missing")
    return model, config


def piper(model, text):
    with TemporaryDirectory() as work:
        path = Path(work) / "take.wav"
        response = command(["piper", "-m", str(model), "-f", str(path)], text=text.encode())
        if response.returncode:
            raise ValueError(f"Piper failed (exit {response.returncode})")
        with path.open("rb") as file:
            return read_wav(file, convert=True)


class Takes:
    def __init__(self, path, caps):
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path)
        self.db.executescript("""
            create table if not exists takes (key text primary key, pcm blob not null);
            create table if not exists quota (provider text, month text, used integer, primary key (provider, month));
        """)
        self.caps = caps
        self.disabled = {}
        self.google_credentials = None

    def close(self):
        self.db.close()

    def usage(self, provider):
        month = datetime.now(timezone.utc).strftime("%Y-%m")
        row = self.db.execute("select used from quota where provider=? and month=?", (provider, month)).fetchone()
        return month, row[0] if row else 0

    def reserve(self, provider, amount):
        with self.db:
            self.db.execute("begin immediate")
            month, used = self.usage(provider)
            if used + amount > self.caps.get(provider, 0):
                raise BudgetReached("local monthly character budget reached")
            self.db.execute("""insert into quota values (?, ?, ?) on conflict(provider, month)
                do update set used=excluded.used""", (provider, month, used + amount))

    def role(self, provider, voice, lines):
        fingerprints = {}
        if provider == "piper":
            model, config = piper_model(voice)
            for path in (model, config):
                with path.open("rb") as file:
                    digest = hashlib.sha256()
                    for chunk in iter(lambda: file.read(1024 * 1024), b""):
                        digest.update(chunk)
                    fingerprints[path.suffix] = digest.hexdigest()

        def key(text):
            return hashlib.sha256(json.dumps([1, provider, voice, fingerprints, text], sort_keys=True).encode()).hexdigest()

        keys = [key(text) for text in lines]
        ready = {}
        missing = {}
        for token, text in zip(keys, lines):
            row = self.db.execute("select pcm from takes where key=?", (token,)).fetchone()
            if row:
                ready[token] = samples(row[0])
            else:
                missing[token] = text
        if missing and provider in self.disabled:
            raise Unavailable(self.disabled[provider])
        if missing and provider in CLOUD:
            _, used = self.usage(provider)
            if used + sum(len(text.encode()) for text in missing.values()) > self.caps.get(provider, 0):
                raise BudgetReached("local monthly character budget reached")

        for token, text in missing.items():
            try:
                if provider == "google" and self.google_credentials is None:
                    self.google_credentials = google_auth()
                if provider == "azure":
                    if not os.environ.get("USTAMI_AZURE_SPEECH_KEY") or not os.environ.get("USTAMI_AZURE_SPEECH_REGION"):
                        raise Unavailable("Azure credentials unavailable")
                if provider in CLOUD:
                    self.reserve(provider, len(text.encode()))
                if provider == "azure":
                    audio = azure(voice, text)
                elif provider == "google":
                    audio = google(voice, text, self.google_credentials)
                elif provider == "polly":
                    audio = polly(voice, text)
                else:
                    audio = piper(model, text)
            except Unavailable as error:
                if provider in CLOUD and not isinstance(error, BudgetReached):
                    self.disabled[provider] = str(error)
                raise
            with self.db:
                self.db.execute("insert or ignore into takes values (?, ?)", (token, pcm_bytes(audio)))
            ready[token] = audio
        return [ready[token] for token in keys]
