#!/usr/bin/env python3
"""Parse-corpus extractor (R13): every double-quoted string literal in Tests/**/*.sc|scd
and in the README's supercollider code blocks, deduplicated, written as an sclang array
literal of [string, "file:line, ..."] pairs that parseCorpus.scd reads.

    python3 Tests/Core/Sequencing/parseCorpus/extract.py <repo> <out.scd-data>

Not every literal is a pattern; parsing the rest is harmless (I8TParser.parse is pure)
and the diff only lists strings whose parse changed.

Owner: the parser lane (I8TParser.sc / I8TPattern.sc). Run it before and after every parser
change (R13 small rule, the later tokenizer rewrite):
    extract.py <repo> corpus.data            # once, on the tree BEFORE the change
    sclang ... parseCorpus.scd corpus.data before.tsv   # before the change
    sclang ... parseCorpus.scd corpus.data after.tsv    # after the change
    diff.py before.tsv after.tsv
Use the same corpus.data for both runs, so new test strings don't show up as "only in one dump".
"""
import pathlib
import re
import sys

LIT = re.compile(r'"((?:[^"\\\n]|\\.)*)"')


def sc_escape(s):
    return s.replace('\\', '\\\\').replace('"', '\\"')


def main():
    repo = pathlib.Path(sys.argv[1]).resolve()
    out = pathlib.Path(sys.argv[2])
    found = {}

    def add(text, where):
        # literals as sclang reads them: \" and \\ unescaped
        val = re.sub(r'\\(.)', r'\1', text)
        found.setdefault(val, []).append(where)

    me = pathlib.Path(__file__).resolve().parent
    for p in sorted(list((repo / 'Tests').rglob('*.sc')) + list((repo / 'Tests').rglob('*.scd'))):
        if me in p.resolve().parents:
            continue
        for n, line in enumerate(p.read_text(errors='replace').splitlines(), 1):
            for m in LIT.finditer(line):
                add(m.group(1), f'{p.relative_to(repo)}:{n}')

    in_block = False
    for n, line in enumerate((repo / 'README.md').read_text(errors='replace').splitlines(), 1):
        if line.strip().startswith('```'):
            in_block = line.strip().lower().startswith('```supercollider') if not in_block else False
            continue
        if in_block:
            for m in LIT.finditer(line):
                add(m.group(1), f'README.md:{n}')

    rows = []
    for s in sorted(found):
        where = ', '.join(found[s][:3]) + (f' (+{len(found[s]) - 3})' if len(found[s]) > 3 else '')
        rows.append(f'["{sc_escape(s)}", "{sc_escape(where)}"]')
    out.write_text('[\n' + ',\n'.join(rows) + '\n]\n')
    print(f'{len(rows)} distinct literals -> {out}')


main()
