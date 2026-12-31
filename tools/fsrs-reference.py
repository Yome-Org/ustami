"""Answer histories scheduled by py-fsrs, the reference for apps/api/src/main/kotlin/org/ustami/Fsrs.kt.

uv run --no-project --with fsrs==6.3.5 python tools/fsrs-reference.py apps/api/src/test/resources/fsrs-reference.json
"""
from datetime import datetime, timedelta, timezone
from importlib.metadata import version
import json
import random
import sys

from fsrs import Card, Rating, Scheduler, State

random.seed(26)
scheduler = Scheduler(enable_fuzzing=False)
histories = []
for _ in range(60):
    card, now, history = Card(), datetime(2026, 1, 1, 12, tzinfo=timezone.utc), []
    for _ in range(12):
        rating = random.choices([1, 2, 3, 4], [2, 2, 5, 1])[0]
        elapsed = None if card.last_review is None else (now - card.last_review).days
        card, _log = scheduler.review_card(card, Rating(rating), now)
        wait, review = card.due - now, card.state == State.Review
        history.append([rating, elapsed, card.state.name.lower(), card.step, round(card.stability, 9), round(card.difficulty, 9),
                        wait.days if review else None, None if review else wait.total_seconds()])
        # The next answer comes on time, a little later, much later or on the same day.
        if random.random() < 0.85:
            now = card.due + random.choice([timedelta(0), timedelta(0), timedelta(hours=5), timedelta(days=random.randint(1, 40))])
        else:
            now += timedelta(hours=2)
    histories.append(history)

with open(sys.argv[1], "w") as file:
    json.dump({"source": "py-fsrs " + version("fsrs"),
               "columns": ["rating", "elapsed_days", "state", "step", "stability", "difficulty", "days", "seconds"],
               "histories": histories}, file, separators=(",", ":"))
    file.write("\n")
