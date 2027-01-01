"""Checks the rules of ADR 0030 on invented learners. Every number in the ADR that comes from a simulation is printed here.

Run: python3 docs/review/study-plan/simulation.py

It needs only the standard library, and fixed seeds give the same output every time. The learners and their error rates are
assumptions. The output shows whether the rules fit together, not how real learners do.
"""
import random

POINTS = {"lesen-1": 25, "lesen-2": 25, "lesen-3": 25, "sprachbausteine-1": 15, "sprachbausteine-2": 15,
          "hoeren-1": 25, "hoeren-2": 25, "hoeren-3": 25}
ITEMS = {"lesen-1": 5, "lesen-2": 5, "lesen-3": 10, "sprachbausteine-1": 10, "sprachbausteine-2": 10,
         "hoeren-1": 5, "hoeren-2": 10, "hoeren-3": 5}
OPTIONS = {"lesen-1": 10, "lesen-2": 3, "lesen-3": 13, "sprachbausteine-1": 3, "sprachbausteine-2": 15,
           "hoeren-1": 2, "hoeren-2": 2, "hoeren-3": 2}
MINUTES = {"lesen-1": 15, "lesen-2": 25, "lesen-3": 20, "sprachbausteine-1": 15, "sprachbausteine-2": 15,
           "hoeren-1": 10, "hoeren-2": 15, "hoeren-3": 10, "letter": 30, "round": 5}
PARTS = list(POINTS)
MOCK = [(90, PARTS[:5]), (30, PARTS[5:]), (30, ["letter"])]
GRADES = [0, 1, 3, 5]  # D, C, B, A
PASS_MARK, FULL = 135, 155
POOL, KEPT_FOR_MOCKS = 20, 2  # tasks of each type

# The learner of the example and the mockups: the share of right answers in each part. About 110 points without the letter.
EXAMPLE = dict(zip(PARTS, (.8, .6, .8, .6, .5, .5, .45, .6)))


# The plan

def plan(days, minutes, week, skill, mocks=(), missed=(), seed=1):
    """Returns one (kind, minutes, goal, tasks) for each study day. week is the number of study days in a week,
    mocks are the days on which an agreed mock starts, missed are the days without practice. Days are study days, so
    seven calendar days without practice are week missed days in a row. A day is done completely or not at all."""
    rng = random.Random(seed)
    results = {part: [] for part in PARTS}  # (share of right answers, weight)
    practised, debts, log = {}, [], []
    last_letter, last_long, missed_in_a_row = None, -week, 0
    letter_every = max(1, round(150 / minutes))
    most_extra = max(5, minutes // 4 // 5 * 5)
    mock_days = {start + step: step for start in mocks for step in range(3)}

    def submit(task, day, weight):
        nonlocal last_letter
        if task == "letter":
            last_letter = day
        elif task != "round":
            right = sum(rng.random() < skill[task] for _ in range(ITEMS[task]))
            results[task].append((right / ITEMS[task], weight))
            practised[task] = day

    def priority(part, day):
        """Points lost in the part times the study days since it was practised. Parts without a result come first."""
        if not results[part]:
            return 1e6 * POINTS[part]
        recent = results[part][-3:]
        share = sum(value * weight for value, weight in recent) / sum(weight for _, weight in recent)
        return POINTS[part] * max(.1, 1 - share) * (day - practised[part])

    for day in range(days):
        if day in mock_days:
            length, tasks = MOCK[mock_days[day]]
            for task in tasks:
                submit(task, day, 2)
            missed_in_a_row = 0
            log.append(("mock", length, length, tasks))
            continue

        if missed_in_a_row >= week:
            debts = []
        debts = [(since, rest) for since, rest in debts if day - since <= 2 * week and rest > 0]
        goal = minutes + min(most_extra, sum(rest for _, rest in debts))
        left, tasks, sections, kind = goal, [], set(), "day"
        by_priority = sorted(PARTS, key=lambda part: -priority(part, day))
        long_day = day - last_long >= week  # a task longer than the day gets one a week

        due = day >= min(4, letter_every - 1) if last_letter is None else day - last_letter >= letter_every
        if due and (MINUTES["letter"] <= goal + 5 or long_day):
            tasks.append("letter")
            left -= MINUTES["letter"]
            if MINUTES["letter"] > goal + 5:
                kind, last_long, left = "long", day, 0
        for part in by_priority:
            length, section = MINUTES[part], part.split("-")[0]
            if left <= 0 or section in sections:
                continue
            if not tasks and length > goal + 5:
                if long_day:
                    kind, tasks, left, last_long = "long", [part], 0, day
                continue
            if length <= left + (0 if tasks else 5):
                tasks.append(part)
                sections.add(section)
                left -= length
                if left >= 5 and "round" not in tasks:
                    tasks.append("round")
                    left -= 5
        for part in by_priority:
            if tasks and part not in tasks and MINUTES[part] <= left:
                tasks.append(part)
                left -= MINUTES[part]
        while left >= 5:
            tasks.append("round")
            left -= 5

        if day in missed:
            missed_in_a_row += 1
            debts.append((day, minutes))
            log.append(("missed", 0, goal, []))
            continue
        missed_in_a_row = 0
        total = sum(MINUTES[task] for task in tasks)
        surplus = max(0, total - minutes)
        for index, (since, rest) in enumerate(debts):
            paid = min(rest, surplus)
            surplus -= paid
            debts[index] = (since, rest - paid)
        for task in tasks:
            submit(task, day, 1)
        log.append((kind, total, goal, tasks))
    return log


def first_day(log, task):
    return next((number for number, entry in enumerate(log, 1) if task in entry[3]), None)


def report_example():
    log = plan(24, 30, 6, EXAMPLE, mocks=(10, 17))
    daily = [task for kind, _, _, tasks in log if kind == "day" for task in tasks]
    print("Example: 24 study days, 30 minutes, two mocks")
    print(f"  {sum(entry[1] for entry in log) / 60:.1f} hours, parts {sum(task in POINTS for task in daily)}, "
          f"letters {daily.count('letter')}, rounds {daily.count('round')}, "
          f"eight parts measured by day {max(first_day(log, part) for part in PARTS)}")
    late = plan(24, 30, 6, EXAMPLE, mocks=(10, 17), missed=(6, 7))
    print("  days 7 and 8 missed, goals:", " ".join(str(entry[2]) for entry in late))
    week_off = plan(12, 30, 7, EXAMPLE, missed=range(1, 8))
    print("  every day, days 2 to 8 missed, goals:", " ".join(str(entry[2]) for entry in week_off))


def report_measured():
    print("Study day by which all nine are measured / the first letter is written, latest of 20 runs, for 2 to 7 days a week")
    for minutes in (15, 20, 30, 45, 60):
        cells = []
        for week in range(2, 8):
            logs = [plan(40, minutes, week, EXAMPLE, seed=seed) for seed in range(20)]
            nine = max(first_day(log, task) for log in logs for task in PARTS + ["letter"])
            cells.append(f"{nine}/{max(first_day(log, 'letter') for log in logs)}")
        print(f"  {minutes} minutes: " + "  ".join(cells))


def report_plans(learners=1000):
    over = unfilled = crowded = 0
    incomplete = []
    for seed in range(learners):
        rng = random.Random(seed)
        minutes, week = rng.choice([15, 20, 30, 45, 60]), rng.randint(2, 7)
        days = rng.randint(5 * week, 12 * week)
        skill = {part: rng.uniform(.3, .98) for part in PARTS}
        log = plan(days, minutes, week, skill, missed={day for day in range(days) if rng.random() < .15}, seed=seed)
        over += any(kind == "day" and total > goal + 5 for kind, total, goal, _ in log)
        unfilled += any(kind == "day" and total < goal for kind, total, goal, _ in log)
        long_days = [day for day, entry in enumerate(log) if entry[0] == "long"]
        crowded += any(later - earlier < week for earlier, later in zip(long_days, long_days[1:]))
        if any(first_day(log, task) is None for task in PARTS + ["letter"]):
            incomplete.append(days)
    print(f"{learners} learners without mocks, each day missed with a chance of 15 %")
    print(f"  with a normal day over by more than 5 minutes: {over}, with a day that could not be filled: {unfilled}, "
          f"with two long days in a week: {crowded}")
    print(f"  without a result in all nine: {len(incomplete)}, study days of these: {incomplete}")


def report_pool():
    print("Weeks until practice repeats its first task, with a mock every four weeks")
    for minutes, week in ((15, 5), (30, 5), (30, 6), (60, 6)):
        days = 52 * week
        new = dict.fromkeys(PARTS + ["letter"], POOL)
        for number, (kind, _, _, tasks) in enumerate(plan(days, minutes, week, EXAMPLE, mocks=range(10, days - 3, 4 * week)), 1):
            repeated = [task for task in tasks if kind != "mock" and new.get(task, POOL) <= KEPT_FOR_MOCKS]
            if repeated:
                print(f"  {minutes} minutes, {week} days a week: {number / week:.1f} ({repeated[0]})")
                break
            for task in tasks:
                if task in new:
                    new[task] -= 1


# Readiness

def part_points(rng, skill, part, results):
    items = ITEMS[part] * results
    return POINTS[part] * sum(rng.random() < skill[part] for _ in range(items)) / items


def key_points(rng, skill, results=1):
    return sum(part_points(rng, skill, part, results) for part in PARTS)


def letter_points(grades):
    return 3 * sum(GRADES[max(0, min(3, grade))] for grade in grades)


def step_off(rng, chance):
    return rng.choice((-1, 1)) if rng.random() < chance else 0


# How the app rates a letter, given its true grades.
def independent(rng, grades):
    return letter_points(grade + step_off(rng, .3) for grade in grades)


def too_kind(rng, grades):
    return letter_points(min(3, grade + (rng.random() < .5)) + step_off(rng, .3) for grade in grades)


def whole_letter(rng, grades):
    step = rng.choice((-1, 1))
    return letter_points(grade + step for grade in grades)


def report_estimate(runs=4000):
    rng = random.Random(3)
    print("Points without the letter for the learner of the example")
    for results in (1, 3):
        points = [key_points(rng, EXAMPLE, results) for _ in range(runs)]
        mean = sum(points) / runs
        print(f"  results for each part: {results}, mean {mean:.0f}, nine of ten within "
              f"{sorted(abs(value - mean) for value in points)[runs * 9 // 10]:.0f} points")
    guess = sum(POINTS[part] / OPTIONS[part] for part in PARTS)
    print(f"  guessing: {guess:.0f} points, {guess / FULL:.0%} of a full bar")


def report_readiness(learners=20000):
    """The estimate from three results and three letters, then one invented exam, whose raters are a step off in 15 % of the grades."""
    print(f"{learners} learners: share that passes the written exam, by estimated points")

    def run(title, rate, one_mock=False):
        rng = random.Random(7)
        groups = {"135-145": [], "155-165": [], "155-165 with a passed mock": []}
        for _ in range(learners):
            level = rng.uniform(.35, .95)
            skill = {part: min(.98, max(.1, rng.gauss(level, .1))) for part in PARTS}
            grades = [max(0, min(3, round(rng.gauss(level * 3.3, .5)))) for _ in range(3)]
            mock = key_points(rng, skill) + rate(rng, grades)
            if one_mock:  # a mock counts twice, next to one more result and one more letter
                estimate = (2 * mock + key_points(rng, skill) + rate(rng, grades)) / 3
            else:
                estimate = key_points(rng, skill, 3) + sum(rate(rng, grades) for _ in range(3)) / 3
            passed = key_points(rng, skill) + letter_points(grade + step_off(rng, .15) for grade in grades) >= PASS_MARK
            if PASS_MARK <= estimate < PASS_MARK + 10:
                groups["135-145"].append(passed)
            if FULL <= estimate < FULL + 10:
                groups["155-165"].append(passed)
                if mock >= PASS_MARK:
                    groups["155-165 with a passed mock"].append(passed)
        print(f"  {title}: " + ", ".join(f"{name} {sum(group) / len(group):.0%}" for name, group in groups.items()))

    run("three of ten grades a step off", independent)
    run("also a step too kind in half of the cases", too_kind)
    run("one mock and one more result", independent, one_mock=True)
    run("half of the letters a step too high, half too low", whole_letter)


if __name__ == "__main__":
    for report in (report_example, report_measured, report_plans, report_pool, report_estimate, report_readiness):
        report()
