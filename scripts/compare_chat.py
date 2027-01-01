"""Compare paired Android ChatReplay or Windows Chat logs.

Usage: python scripts/compare_chat.py tests/chat-020.tsv old.log new.log
Log both replays with the same harness. Only compare effort on tasks that
both versions finish, and always report the failed and recovered counts.
A change counts one replacement action even when it changes multiple glyphs.
"""
import argparse
from pathlib import Path


def read(path, tasks):
    groups = {}
    raw = path.read_bytes()
    lines = raw.decode("utf-16" if raw.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig").splitlines()
    for line in lines:
        if line.startswith("chat\t"):
            _, _, code, goal, taps, keys, route, changes = line.split("\t")
            if goal not in tasks:
                continue
            if tasks[goal] != code:
                raise ValueError(f"Spelling mismatch in {path}")
            layout = "Windows"
            data = dict(done=int(int(taps) > 0), taps=int(taps), keys=int(keys),
                        changes=int(changes), scrolls=0)
        elif line.lstrip(".").startswith("CHAT "):
            _, _, layout, goal, *fields = line.lstrip(".").split()
            if goal not in tasks:
                continue
            data = {key: int(value) for key, value in (x.split("=", 1) for x in fields) if key != "route"}
            if data["taps"] != sum(data[k] for k in ("keys", "open", "edit", "pick")):
                raise ValueError(f"Inconsistent count in {path}")
        else:
            continue
        group = groups.setdefault(layout, {})
        if goal in group:
            raise ValueError(f"Repeated task in {path}")
        group[goal] = data
    if not groups or any(group.keys() != tasks.keys() for group in groups.values()):
        raise ValueError(f"Unknown or incomplete task set in {path}")
    return groups


def compare(tasks, before, after):
    old = read(before, tasks)
    new = read(after, tasks)
    if old.keys() != new.keys():
        raise ValueError("Layouts differ")
    for layout in old:
        a, b = old[layout], new[layout]
        ok = [goal for goal in tasks if a[goal]["done"] and b[goal]["done"]]
        recovered = sum(b[g]["done"] and not a[g]["done"] for g in tasks)
        lost = sum(a[g]["done"] and not b[g]["done"] for g in tasks)
        print(f"{layout} N={len(tasks)} complete={len(ok)+lost}->{len(ok)+recovered} "
              f"recovered={recovered} lost={lost} both={len(ok)}")
        for field in ("taps", "changes", "scrolls", "keys"):
            totals = [sum(group[g][field] for g in ok) for group in (a, b)]
            diff = [b[g][field] - a[g][field] for g in ok]
            print(f"  {field}={totals[0]}->{totals[1]} less={sum(x<0 for x in diff)} "
                  f"equal={diff.count(0)} more={sum(x>0 for x in diff)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("tsv", "before", "after"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    rows = [line.split("\t") for line in args.tsv.read_text("utf8").splitlines() if line and not line.startswith("#")]
    tasks = {goal: code for code, goal in rows}
    if len(rows) != len(tasks):
        raise ValueError("The chat task file must have one row per distinct target")
    compare(tasks, args.before, args.after)
