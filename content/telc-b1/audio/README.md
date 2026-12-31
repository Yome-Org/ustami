# Hören audio

People from open archives speak all the Hören texts. One narrator reads the instructions, the task numbers and the sound check: Piper with the German model [Thorsten High](https://huggingface.co/rhasspy/piper-voices/blob/main/de/de_DE/thorsten/high/MODEL_CARD). [Rules and sources](../../../docs/adr/0022-human-recordings.md)

| File | Contents |
| --- | --- |
| `<name>.cut.json` | The recipe: where the recording comes from, who speaks, the licence, the bounds of the excerpts and the transcript |
| `<name>.txt` | The full text of the track including the narrator, generated automatically |
| `<name>.m4a` | The finished track, stored in a GitHub release |
| [`media.json`](media.json) | The manifest: hash, speakers, licence and source |

`check.m4a` plays before Hören while the learner checks the volume and headphones.

```bash
node tools/media.mjs fetch
node tools/media.mjs check
```

## A new track

1. Write a recipe modelled on [hoeren-1-musik.cut.json](hoeren-1-musik.cut.json). `part` is the number of the Hören part, `cuts` are bounds in seconds of the original. Parts 1 and 3 need five texts, part 2 needs one conversation.
2. Build the track. The script downloads the original, checks its hash, cuts the excerpts, evens out the loudness and adds the narrator's instructions, numbers, pauses and repeats:

```bash
python3 -B tools/render-listening-edition.py /path/to/de_DE-thorsten-high.onnx /tmp/ustami-listening \
  --sources /tmp/ustami-sources --only hoeren-1-musik
```

3. Listen to the result, move the `.m4a` and `.txt` to this folder and update the manifest. The command takes the speakers, licence and source from the recipe:

```bash
node tools/media.mjs add content/telc-b1/audio/hoeren-1-musik.m4a
```

4. If you replaced a recording and every word in it stayed the same, add the SHA-256 of the earlier file to `earlier_recordings` in the recipe. Results of finished attempts then keep their transcript. If the words changed, empty the list: earlier results must not show words the learner did not hear.
5. Add a task, or raise the version of the task if you replaced a recording. A maintainer uploads new files with `node tools/media.mjs publish`.

You need macOS with `afconvert`, `piper` in PATH, the model with its JSON file and the Python package `mutagen`. During an attempt the app plays the approved file, and the server remembers its exact version. [Snapshots and the audio archive](../../../docs/adr/0012-content-format-and-snapshots.md)

## The voice library and scenes

`voices.json` stores the age and gender of a role, the original locale of the voice and the language of its lines. The list includes Azure Speech voices for Germany, Austria and Switzerland, among them the child voice Gisela. The multilingual Vivienne, Andrew and Ximena are candidates for German with a slight French, English or Spanish accent. Whether the accent is audible and natural has to be checked on a German text before it is mentioned in a description. A boy and older characters are planned as roles recorded by a speaker for now. Age roles in SSML depend on the specific voice. [Microsoft's catalog](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/language-support) · [Roles and languages in SSML](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/speech-synthesis-markup-voice)

The scene script stays for experiments with voices. Synthetic texts do not get into the pool. `hoeren-2.scene.json` contains a study scene of 20 lines. Katja plays the host, Jonas the guest. The scene keeps the pauses and both plays. Every line can be synthesised or recorded again separately. For a local recording, prepare `001.wav`, `002.wav` and so on, one per line, as mono 16-bit PCM at 24 kHz.

```bash
python3 tools/render-listening-scene.py content/telc-b1/audio/hoeren-2.scene.json /tmp/hoeren-2.wav --takes /path/to/takes
```

To mix in a background, add `--ambience /path/to/background.wav` and change its level with `--ambience-db` if needed. The background plays during the interview, while the pauses for reading and between repeats stay quiet. After listening, the finished WAV can be encoded as M4A.

Azure Speech provides ready-made models as a cloud service. Microsoft's terms allow customers of the paid tier to use the output of standard voices, commercially too. Before adding a recording to public Git, check the right to distribute it further under the chosen content licence. For every published mix, record the provider and voice of each role and the origin and licence of background tracks. Recordings by speakers need consent to distribution, for minors with a legal guardian. [Microsoft's terms for Azure](https://www.microsoft.com/licensing/terms/product/MicrosoftAzure/all)

## Providers and fallback voices

| Adapter | Voices included | Connection |
| --- | --- | --- |
| `google` | Chirp 3 HD Aoede and Charon for German in Germany | `gcloud auth application-default login`, a project with Cloud TTS and `USTAMI_GOOGLE_SPEECH_PROJECT` |
| `polly` | Neural Vicki, Daniel, Hannah and Sabrina for Germany, Austria and Switzerland | AWS CLI with a configured account, a region and the `polly:SynthesizeSpeech` permission |
| `piper` | Thorsten High for an adult male role with standard German | `piper` in PATH, `USTAMI_PIPER_MODELS` points to a folder with `de_DE-thorsten-high.onnx` and its `.onnx.json` |
| `azure` | Regional, child and multilingual voices from the catalog | `USTAMI_AZURE_SPEECH_REGION` and `USTAMI_AZURE_SPEECH_KEY` |

Candidates are easiest to compare on the same lines and in the official demos. Google Chirp 3 HD includes the first million characters a month for free and charges after that. What Polly offers depends on the account and plan. Piper works locally once the model is downloaded. ElevenLabs is left out of this chain: its free plan is limited to personal non-commercial use. For open recordings, distribution rights are checked separately from a free quota. [Google Chirp and demos](https://docs.cloud.google.com/text-to-speech/docs/chirp3-hd) · [Google pricing](https://cloud.google.com/text-to-speech/pricing) · [Polly voices](https://docs.aws.amazon.com/polly/latest/dg/available-voices.html) · [Polly pricing](https://aws.amazon.com/polly/pricing/) · [Thorsten High model](https://huggingface.co/rhasspy/piper-voices/blob/main/de/de_DE/thorsten/high/MODEL_CARD) · [ElevenLabs pricing](https://elevenlabs.io/pricing/api)

```bash
python3 -B tools/render-listening-scene.py content/telc-b1/audio/hoeren-2.scene.json /tmp/hoeren-2.wav \
  --providers google,polly,azure,piper --audition \
  --monthly-characters google=10000 --monthly-characters polly=10000 \
  --monthly-characters azure=10000 --report /tmp/hoeren-2-cast.json
```

These local limits are an example, choose values for your tariff and account usage. Without a limit a new cloud request is blocked. The script keeps reserves and finished lines in SQLite at `~/.cache/ustami/listening.sqlite3`. Use one database per machine or a shared generation process. The limit counts UTF-8 bytes of the source text per calendar month in UTC and covers only calls made by this tool through this database. After an error the reserve stays, because the provider may have processed the request. When the reserve is used up, the network fails, or the provider answers HTTP 429 or a temporary error, the script tries the next configured provider.

A fallback applies to the whole role. If synthesis has already begun, finished lines stay in the cache. `--takes` can be combined with the cloud role by role: pass all WAV lines of one character and choose providers for the others. If no voice suits a role, the script says so. For example, the Austrian male Jonas in the current interview needs Azure or a set of recorded lines. Piper Thorsten suits a profile with standard German. The report stores the chosen model and provider for each role.

Without `--audition` the script accepts only settings that have passed a listening test. After listening you can pass an editorial catalog with `--voices` and set `reviewed: true` for a specific variant or `azure_reviewed: true` for the main voice. The review checks whether the speakers can be told apart, numbers and times, the pronunciation of difficult words, tempo, how convincing the accent is and whether the final mix is clear on a phone speaker. Always listen to German speech in the chosen voice itself.
