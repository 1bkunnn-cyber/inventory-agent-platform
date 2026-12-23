"""Offline first-read ablation, Python 3.10+."""
from collections import deque
from math import sqrt
from random import Random

GOALS = ("库存和订单", "查看订单与库存")
GRAMS = [set(zip(g, g[1:])) for g in GOALS]
SIM = len(GRAMS[0] & GRAMS[1]) / len(GRAMS[0] | GRAMS[1])


def choose(history, goal, day, spare, policy):
    if policy == "fixed":
        return 0
    scores = []
    for arm in range(2):
        hits = weight = 0.
        for timestamp, subject, observed in history:
            if arm not in observed:
                continue
            w = (1 if goal == subject else SIM) * 2 ** ((timestamp-day)/7)
            if w >= .05:
                weight += w
                hits += w * observed[arm]
        bonus = .25 / sqrt(1 + weight) if spare and policy == "bandit" else 0
        scores.append((hits + 1)/(weight + 2) + bonus)
    return int(scores[1] > scores[0])


def simulate(policy, drift):
    hits = [0, 0]
    changed = 0
    for seed in range(100):
        rng = Random(seed)
        history = deque(maxlen=20)
        for i in range(200):
            context = rng.randrange(2)
            best = context ^ int(drift and i >= 100)
            outcomes = [rng.random() < (.85 if a == best else .35) for a in range(2)]
            spare = rng.random() < .4  # three steps, otherwise just one
            args = history, context, i/4, spare
            first = choose(*args, policy)
            if policy == "bandit":
                different = first != choose(*args, "greedy")
                assert spare or not different
                changed += different
            hits[i//100] += outcomes[first]
            observed = dict(enumerate(outcomes)) if spare else {first: outcomes[first]}
            history.append((i/4, context, observed))
    return hits, changed


if __name__ == "__main__":
    prior = [(0, 0, {0: i < 6}) for i in range(10)]
    assert choose(prior, 0, 0, True, "bandit") == 1
    assert choose(prior, 0, 0, False, "bandit") == 0
    for drift in (False, True):
        for policy in ("fixed", "greedy", "bandit"):
            (early, late), changed = simulate(policy, drift)
            print(f"{drift=} {policy:7} first={early/100:.2f}% last={late/100:.2f}% {changed=}")
