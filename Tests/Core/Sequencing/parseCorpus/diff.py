#!/usr/bin/env python3
"""Diff two parseCorpus.scd dumps: lists every literal whose parse changed.

    python3 Tests/Core/Sequencing/parseCorpus/diff.py before.tsv after.tsv
"""
import sys


def load(path):
    rows = {}
    for line in open(path, encoding='utf-8', errors='replace'):
        parts = line.rstrip('\n').split('\t')
        if len(parts) >= 3:
            rows[parts[0]] = (parts[1], '\t'.join(parts[2:]))
    return rows


a, b = load(sys.argv[1]), load(sys.argv[2])
changed = [k for k in a if k in b and a[k][1] != b[k][1]]
only = sorted(set(a) ^ set(b))
print(f'{len(a)} literals before, {len(b)} after, {len(changed)} changed, {len(only)} only in one dump')
for k in changed:
    print(f'\n{k}   ({a[k][0]})\n  before: {a[k][1]}\n  after:  {b[k][1]}')
for k in only:
    print(f'\nonly in one dump: {k}')
