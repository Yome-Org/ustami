"""Files from Anki for the tests of import and export, and a look at our export through Anki.

Run it with a Python that has the package "anki", for example the one of an installed Anki. Everything happens in a
temporary collection, the collections of the user are never opened.

    python tools/anki-decks.py make apps/api/src/test/resources/anki
    python tools/anki-decks.py check exported.apkg
"""
import base64
import json
import os
import struct
import sys
import tempfile
import wave
from datetime import datetime, timedelta, timezone

from anki.collection import Collection, ExportAnkiPackageOptions, ImportAnkiPackageRequest
from anki.import_export_pb2 import ImportAnkiPackageOptions

PIXEL = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
START = datetime(2026, 11, 2, 9, 0, tzinfo=timezone.utc)


def make(folder: str) -> None:
    os.makedirs(folder, exist_ok=True)
    with tempfile.TemporaryDirectory() as home:
        col = Collection(os.path.join(home, "made.anki2"))
        with open(os.path.join(home, "kočka 1.png"), "wb") as file:
            file.write(PIXEL)
        with wave.open(os.path.join(home, "猫.wav"), "wb") as sound:
            sound.setnchannels(1), sound.setsampwidth(2), sound.setframerate(8000)
            sound.writeframes(struct.pack("<h", 0) * 200)
        for name in ("kočka 1.png", "猫.wav"):
            col.media.add_file(os.path.join(home, name))

        # A type with readings above the characters, a hint, a condition and a script.
        readings = col.models.copy(col.models.by_name("Basic"), add=False)
        readings["name"] = "Čtení"
        readings["id"] = 0
        for name in ("Reading", "Hint"):
            col.models.add_field(readings, col.models.new_field(name))
        readings["tmpls"][0]["qfmt"] = "<!-- {{#Broken}} -->{{furigana:Reading}}{{#Hint}}{{hint:Hint}}{{/Hint}}{{^Hint}}bez nápovědy{{/Hint}}<script>document.title='x'</script>"
        readings["tmpls"][0]["afmt"] = "{{FrontSide}}<hr id=answer>{{Back}} <i>{{Tags}}</i>"
        readings["css"] += '.card { background: url("https://example.org/track.png"); }'
        col.models.add(readings)

        top, verbs, arabic = (col.decks.id(name) for name in ("Japonština", "Japonština::Slovesa", "العربية"))

        def note(kind, deck, *fields, tags=()):
            made = col.new_note(col.models.by_name(kind))
            for index, field in enumerate(fields):
                made.fields[index] = field
            made.tags = list(tags)
            col.add_note(made, deck)
            return made.cards()

        cat = note("Basic", top, "猫 [sound:猫.wav]", 'kočka<br><img src="kočka 1.png">', tags=["n5", "zvířata"])[0]
        eat = note("Basic (and reversed card)", verbs, "食べる", "jíst &amp; <b>pojídat</b>")
        drink = note("Cloze", verbs, "私は{{c1::水}}を{{c2::飲む::sloveso}}。", "Piju vodu.")
        read = note("Čtení", verbs, "読む", 'číst <a href="https://example.org/">odkaz</a><img src="https://example.org/x.png" onerror="alert(1)">', "日本語[にほんご]を 読[よ]む", "")[0]
        book = note("Basic (type in the answer)", arabic, "كتاب", "kniha")[0]
        note("Basic", arabic, "قلم", "pero")

        day = (START - datetime.fromtimestamp(col.crt, timezone.utc)).days

        def reviewed(card, answers, factor, memory=None, suspended=False):
            """Answers are (days since START, rating, interval, factor, type). The last one leaves the card in review."""
            for index, (after, rating, interval, ease, kind) in enumerate(answers):
                moment = int((START + timedelta(days=after)).timestamp() * 1000) + card.id % 1000 + index
                last = answers[index - 1][2] if index else 0
                col.db.execute("insert into revlog values (?,?,-1,?,?,?,?,4000,?)", moment, card.id, rating, interval, last, ease, kind)
            after, _, interval, _, _ = answers[-1]
            col.db.execute("update cards set type=2, queue=?, due=?, ivl=?, factor=?, reps=?, lapses=?, left=0, data=? where id=?", -1 if suspended else 2,
                           day + int(after) + interval, interval, factor, len(answers), sum(1 for answer in answers if answer[1] == 1 and answer[4] == 1),
                           json.dumps(memory) if memory else "{}", card.id)

        # The older algorithm: learnt, reviewed, forgotten, learnt again.
        reviewed(cat, [(0, 3, -600, 0, 0), (0.01, 3, 1, 2500, 0), (1, 3, 3, 2500, 1), (4, 1, -600, 2300, 1), (4.01, 3, 1, 2300, 2), (5, 3, 40, 2300, 1)], 2300)
        # The beginning of the history is lost.
        reviewed(eat[0], [(3, 3, 30, 2100, 1)], 2100, suspended=True)
        # A memory state that Anki has calculated itself.
        reviewed(read, [(0, 4, 9, 100, 0), (9, 3, 60, 100, 1)], 2500, {"s": 61.5, "d": 3.25, "dr": 0.9, "decay": 0.1542, "lrt": int((START + timedelta(days=9)).timestamp())})
        # No history at all, as in a deck from somebody who removed it.
        reviewed(book, [(2, 3, 100, 2500, 1)], 2500)
        col.db.execute("delete from revlog where cid=?", book.id)
        # A learning step, at a fixed time.
        col.db.execute("update cards set type=1, queue=1, due=?, reps=1, left=1 where id=?", int((START + timedelta(days=30)).timestamp()), drink[0].id)

        for name, legacy in (("latest", False), ("legacy", True)):
            col.export_anki_package(out_path=os.path.join(folder, name + ".apkg"), limit=None,
                                    options=ExportAnkiPackageOptions(with_scheduling=True, with_deck_configs=True, with_media=True, legacy=legacy))
        col.close()


def check(package: str) -> None:
    """Prints what Anki finds in the package. Anki also checks the integrity of its collection."""
    with tempfile.TemporaryDirectory() as home:
        col = Collection(os.path.join(home, "checked.anki2"))
        col.set_config("fsrs", True)
        log = col.import_anki_package(ImportAnkiPackageRequest(package_path=os.path.abspath(package), options=ImportAnkiPackageOptions(with_scheduling=True, with_deck_configs=True))).log
        problems, fine = col.fix_integrity()
        created = datetime.fromtimestamp(col.crt).date()
        out = {"new": len(log.new), "integrity": "ok" if fine else problems, "decks": sorted(deck.name for deck in col.decks.all_names_and_ids()), "media": sorted(os.listdir(col.media.dir())), "cards": []}
        for card in (col.get_card(id) for id in col.find_cards("")):
            state = card.memory_state
            out["cards"].append({"type": card.note_type()["name"], "deck": col.decks.name(card.did), "fields": card.note().fields, "tags": card.note().tags, "ord": card.ord, "state": [card.type, card.queue],
                                 "due": str(created + timedelta(days=card.due)) if card.type == 2 else card.due, "ivl": card.ivl, "factor": card.factor, "reps": card.reps, "lapses": card.lapses,
                                 "memory": [round(state.stability, 3), round(state.difficulty, 3)] if state else None,
                                 "answers": col.db.all("select id, ease, ivl, type from revlog where cid=? order by id", card.id),
                                 "question": card.question(), "sounds": [str(tag) for tag in card.question_av_tags()]})
        col.close()
        print(json.dumps(out, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    {"make": make, "check": check}[sys.argv[1]](sys.argv[2])
