import argparse
from array import array
import base64
from contextlib import ExitStack
import io
import json
from pathlib import Path
import runpy
import sys
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request
import subprocess
import wave

TOOLS = Path(__file__).resolve().parents[1] / "tools"
sys.path.insert(0, str(TOOLS))
import listening_providers as providers

renderer = runpy.run_path(str(TOOLS / "render-listening-scene.py"))
edition = runpy.run_path(str(TOOLS / "render-listening-edition.py"))


class ListeningSynthesisTest(unittest.TestCase):
    def test_quota_falls_back_for_the_whole_role_and_keeps_paid_takes(self):
        voice = {"id": "test-google", "voice_locale": "de-DE", "speech_locale": "de-DE"}
        scene = {"cast": {"guest": "guest-voice"}, "turns": [["guest", "eins"], ["guest", "zwei"]]}
        voices = {"guest-voice": {"voice_locale": "de-DE", "speech_locale": "de-DE", "alternatives": {
            "google": {"id": "test-google", "reviewed": True},
            "polly": {"id": "test-polly", "engine": "neural", "reviewed": True},
        }}}
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / "cache.sqlite3"
            args = argparse.Namespace(providers=["google", "polly"], cache=path, takes=None,
                                      monthly_characters={"google": 11, "polly": 8}, audition=False)
            with ExitStack() as context:
                context.enter_context(patch.object(providers, "google_auth", return_value=("example", "fixture")))
                context.enter_context(patch.object(providers, "google",
                                                   side_effect=[array("h", [11]), providers.Unavailable("HTTP 429")]))
                fallback = context.enter_context(patch.object(providers, "polly",
                                                               side_effect=[array("h", [21]), array("h", [22])]))
                audio, cast = renderer["cast_takes"](scene, voices, args)
                self.assertEqual(fallback.call_count, 2)
            self.assertEqual([list(audio[i]) for i in (1, 2)], [[21], [22]])
            self.assertEqual(cast["guest"]["provider"], "polly")
            storage = providers.Takes(path, args.monthly_characters)
            try:
                self.assertEqual(storage.usage("google")[1], 8)
                self.assertEqual(list(storage.role("google", voice, ["eins"])[0]), [11])
                with self.assertRaises(providers.BudgetReached):
                    storage.role("google", voice, ["zwei"])
                with patch.object(providers, "polly") as cache_only:
                    polly_voice = {**voice, "id": "test-polly", "engine": "neural"}
                    self.assertEqual(list(storage.role("polly", polly_voice, ["zwei"])[0]), [22])
                    cache_only.assert_not_called()
            finally:
                storage.close()

    def test_http_quota_is_retryable_and_auth_errors_are_actionable(self):
        request = Request("https://example.test")
        for status, body, expected in (
            (429, b"", providers.Unavailable),
            (403, b'{"reason":"quotaExceeded"}', providers.Unavailable),
            (401, b"", ValueError),
        ):
            error = HTTPError(request.full_url, status, "", {}, io.BytesIO(body))
            with patch.object(providers, "urlopen", side_effect=error):
                with self.assertRaises(expected):
                    providers.request_bytes("google", request)

    def test_unreviewed_candidate_requires_audition(self):
        scene = {"cast": {"guest": "guest-voice"}, "turns": [["guest", "eins"]]}
        voices = {"guest-voice": {"alternatives": {"piper": {"id": "candidate"}}}}
        with tempfile.TemporaryDirectory() as work:
            args = argparse.Namespace(providers=["piper"], cache=Path(work) / "cache", takes=None,
                                      monthly_characters={}, audition=False)
            with self.assertRaisesRegex(ValueError, "voice awaiting review"):
                renderer["cast_takes"](scene, voices, args)

    def test_google_and_polly_audio_contracts(self):
        blob = io.BytesIO()
        with wave.open(blob, "wb") as file:
            file.setparams((1, 2, 24_000, 0, "NONE", "not compressed"))
            file.writeframes(b"\x10\x00")
        encoded = base64.b64encode(blob.getvalue()).decode()
        google_voice = {"id": "de-DE-Chirp3-HD-Charon", "speech_locale": "de-DE"}
        with patch.object(providers, "request_bytes", return_value=json.dumps({"audioContent": encoded}).encode()) as send:
            self.assertEqual(list(providers.google(google_voice, "drei", ("example", "fixture-token"))), [16])
            _, request = send.call_args.args
            self.assertEqual(json.loads(request.data)["audioConfig"], {"audioEncoding": "LINEAR16", "sampleRateHertz": 24_000})
            self.assertEqual(request.unredirected_hdrs["Authorization"], "Bearer fixture-token")

        def fake_aws(argv, **kwargs):
            request = json.loads(argv[argv.index("--cli-input-json") + 1])
            self.assertEqual((request["Engine"], request["SampleRate"], request["LanguageCode"]), ("neural", "16000", "de-AT"))
            self.assertEqual(kwargs["env"]["AWS_MAX_ATTEMPTS"], "1")
            Path(argv[-1]).write_bytes(b"\x0f\x00\x1e\x00")
            return subprocess.CompletedProcess(argv, 0)

        with patch.object(providers, "command", side_effect=fake_aws):
            voice = {"id": "Hannah", "engine": "neural", "speech_locale": "de-AT"}
            self.assertEqual(list(providers.polly(voice, "drei")), [15, 25, 30])

    def test_exam_tracks_have_no_long_silence_after_a_text(self):
        for part, count, expected in ((1, 5, [1] * 5), (2, 1, [62, 1]), (3, 5, [1] * 10)):
            steps = edition["stages"](part, count)
            after = [following[1] for step, following in zip(steps, steps[1:]) if step[0] == "text"]
            self.assertEqual(after, expected)


if __name__ == "__main__":
    unittest.main()
