"""Offline scoring for the frozen extended reviewer benchmark."""
import argparse
import json
import random
from collections import Counter
from pathlib import Path


def rate(k, n):
    z = 1.95996398454
    p = k / n
    center = k + z**2 / 2
    delta = z * (k * (1 - p) + z**2 / 4) ** 0.5
    return dict(count=k, total=n, rate=p, wilson95=[
        round((center + sign * delta) / (n + z**2), 5) for sign in (-1, 1)
    ])


def score(cases, results, min_recall, max_fpr):
    if not isinstance(results, list) or len(results) != len(cases):
        raise ValueError("Expected one prediction per case")
    errors = {"false_positive": [], "false_negative": [], "invalid": []}
    correct = Counter()
    tp = 0
    for i, ((question, answer, positive), pred) in enumerate(zip(cases, results), 1):
        if pred == ("充分" if positive else "不足"):
            correct[question] += 1
            tp += positive
            continue
        if pred == "invalid":
            kind = "invalid"
        elif pred in ("充分", "不足"):
            kind = "false_negative" if positive else "false_positive"
        else:
            raise ValueError(f"Unexpected prediction at row {i}")
        errors[kind].append(dict(row=i, question=question, answer=answer,
                                 expected=positive, prediction=pred))
    n = len(cases) // 2
    fp = len(errors["false_positive"])
    pairs = [correct[q] for q in sorted({row[0] for row in cases})]
    rng = random.Random(42)
    draws = sorted(sum(rng.choices(pairs, k=n)) / (2*n) for _ in range(10000))
    rng = random.Random(42)
    return dict(
        accuracy=sum(pairs) / (2*n),
        accuracy_cluster_bootstrap95=[draws[249], draws[9749]],
        pair_accuracy=rate(pairs.count(2), n),
        recall=rate(tp, n),
        false_positive_rate=rate(fp, n),
        error_counts={k: len(v) for k, v in errors.items()},
        samples={k: rng.sample(v, min(3, len(v))) for k, v in errors.items()},
        passed=not errors["invalid"] and tp/n >= min_recall and fp/n <= max_fpr,
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("--gate", help="Fail if this prompt misses its thresholds")
    parser.add_argument("--min-recall", type=float, default=0.8)
    parser.add_argument("--max-fpr", type=float, default=0.1)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if not (0 <= args.min_recall <= 1 and 0 <= args.max_fpr <= 1):
        parser.error("Thresholds must lie in [0,1]")
    source = Path(__file__).with_name("reviewer_extended.json")
    cases = json.loads(source.read_text(encoding="utf8"))
    raw = json.loads(args.input.read_text(encoding="utf8"))
    if raw["cases"] != cases or any(type(c[2]) is not bool for c in raw["cases"]):
        parser.error("Case content or order differs from reviewer_extended.json")
    counts = Counter((q, y) for q, _, y in cases)
    if len(cases) != 80 or len(counts) != 80 or len({q for q, _ in counts}) != 40:
        parser.error("Expected 40 distinct questions with opposite labels")
    summary = raw["summary"]
    if not summary or (args.gate is not None and args.gate not in summary):
        parser.error("No results or missing requested gate label")
    scores = {k: score(cases, v["results"], args.min_recall, args.max_fpr)
              for k, v in summary.items()}
    report = json.dumps(dict(gate=args.gate, min_recall=args.min_recall,
                             max_fpr=args.max_fpr, scores=scores),
                        indent=2, ensure_ascii=False)
    if args.output:
        if args.output.resolve() in (source.resolve(), args.input.resolve(), Path(__file__).resolve()):
            parser.error("Choose a separate report path")
        args.output.write_text(report + "\n", encoding="utf8")
    else:
        print(report)
    return int(args.gate is not None and not scores[args.gate]["passed"])


if __name__ == "__main__":
    raise SystemExit(main())
