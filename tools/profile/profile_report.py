#!/usr/bin/env python3
r"""Reads spark profiles saved with `/spark profiler stop --save-to-file` (run/config/spark/*.sparkprofile).

Setup, once, on the PC (Windows; all of it under tools/profile and ignored by git):
    curl spark-common/src/main/proto/spark/{spark,spark_sampler}.proto from github.com/lucko/spark into proto/spark/
    py -m venv .venv && .venv\Scripts\python -m pip install protobuf grpcio-tools
    .venv\Scripts\python -m grpc_tools.protoc -Iproto --python_out=sparkgen proto/spark/spark.proto proto/spark/spark_sampler.proto
    (mkdir sparkgen first), then run this with .venv\Scripts\python.

Or in the cloud (GitHub and PyPI are reachable there):
    git clone --depth 1 --filter=blob:none --sparse https://github.com/lucko/spark.git /tmp/spark
    git -C /tmp/spark sparse-checkout set spark-common/src/main/proto
    pip install --break-system-packages grpcio-tools
    python3 -m grpc_tools.protoc -I/tmp/spark/spark-common/src/main/proto --python_out=/tmp/sparkgen \\
        /tmp/spark/spark-common/src/main/proto/spark/spark.proto /tmp/spark/spark-common/src/main/proto/spark/spark_sampler.proto
    (mkdir /tmp/sparkgen first)

Usage:
    profile_report.py share PROFILE...            the mod's share of tick time, and its biggest entry points
    profile_report.py top PROFILE [N]             the mod's methods by inclusive time (recursion counted once)
    profile_report.py drill PROFILE METHOD [D]    who calls a method and what it spends its time in, D levels down
    profile_report.py html OUT.html PROFILE...    a page to read in a browser: each profile's numbers, entry points,
                                                  methods and a foldable call tree; several side by side
Options: --gen DIR (where spark_pb2 was generated; default sparkgen beside this script if it's there, else /tmp/sparkgen).

Times are summed samples of the Server thread; ms a tick is that over the profile's tick count. In a
spikes-only profile (--only-ticks-over) the tick count is every tick seen, the samples only the slow ones.
"""
import collections, re, sys

args = sys.argv[1:]
import os
here = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'sparkgen')
gen = here if os.path.isdir(here) else '/tmp/sparkgen'
if '--gen' in args:
    i = args.index('--gen'); gen = args[i + 1]; del args[i:i + 2]
sys.path.insert(0, gen); sys.setrecursionlimit(100000)
from spark import spark_sampler_pb2 as sp  # noqa: E402

MOD = 'dev.concord'
TICK = 'net.minecraft.server.MinecraftServer.tickServer'


LAMBDA = re.compile(r'\$\$Lambda[/$][0-9a-fA-Fx.]+')


def name(n):
    # A lambda's class name carries an address that changes every run: drop it, so runs compare.
    return f'{LAMBDA.sub("$$Lambda", n.class_name)}.{n.method_name}'


def load(path):
    d = sp.SamplerData(); d.ParseFromString(open(path, 'rb').read())
    th = next(t for t in d.threads if 'Server thread' in t.name)
    return d, th, th.children


def inclusive(th, nodes):
    incl, own, anc = collections.Counter(), collections.Counter(), collections.Counter()

    def walk(i):
        n = nodes[i]; k = name(n); t = sum(n.times)
        if anc[k] == 0: incl[k] += t
        own[k] += t - sum(sum(nodes[c].times) for c in n.children_refs)
        anc[k] += 1
        for c in n.children_refs: walk(c)
        anc[k] -= 1
    for r in th.children_refs: walk(r)
    return incl, own


def header(path, d, th):
    m = d.metadata
    print(f'== {path.split("/")[-1]}  {m.comment!r}  {(m.end_time - m.start_time) / 1000:.0f} s, {m.number_of_ticks} ticks'
          + (f', only ticks over {m.data_aggregator.tick_length_threshold / 1000:.0f} ms: {m.data_aggregator.number_of_included_ticks}'
             if m.data_aggregator.tick_length_threshold else '') + f', {sum(th.times) / 1000:.1f} s sampled')


def share(paths):
    for p in paths:
        d, th, nodes = load(p); header(p, d, th)
        first, tick = collections.Counter(), [0]

        def walk(i, in_tick):
            n = nodes[i]; t = sum(n.times)
            if name(n) == TICK and not in_tick: tick[0] += t; in_tick = True
            if in_tick and n.class_name.startswith(MOD): first[name(n)] += t; return
            for c in n.children_refs: walk(c, in_tick)
        for r in th.children_refs: walk(r, False)
        mod = sum(first.values()); ticks = d.metadata.number_of_ticks
        print(f'   the mod: {100 * mod / tick[0]:.1f}% of tick time, {mod / ticks:.3f} ms a tick (whole tick {tick[0] / ticks:.3f} ms)')
        for k, v in first.most_common(8): print(f'   {100 * v / tick[0]:5.1f}%  {k}')


def top(path, n=30):
    d, th, nodes = load(path); header(path, d, th)
    incl, own = inclusive(th, nodes)
    base = incl.get(TICK) or sum(th.times); ticks = d.metadata.number_of_ticks
    for k, v in sorted(((k, v) for k, v in incl.items() if k.startswith(MOD)), key=lambda x: -x[1])[:n]:
        print(f'   {100 * v / base:6.2f}%  {v / ticks:7.4f} ms/tick  own {100 * own[k] / base:5.2f}%  {k[len(MOD) + 1:]}')


def drill(path, target, depth=3, floor=2.0):
    d, th, nodes = load(path); header(path, d, th)
    hits, callers = [], collections.Counter()

    def walk(i, above):
        n = nodes[i]
        if name(n) == target:
            hits.append(i)
            callers[next((a for a in reversed(above) if a.startswith(MOD)), above[-1] if above else '?')] += sum(n.times)
            return
        for c in n.children_refs: walk(c, above + [name(n)])
    for r in th.children_refs: walk(r, [])
    total = sum(sum(nodes[i].times) for i in hits) or 1
    print(f'   {target}: {total / 1000:.2f} s, {100 * total / sum(th.times):.1f}% of the server thread; called from')
    for c, v in callers.most_common(6): print(f'     {100 * v / total:5.1f}%  {c}')

    def merge(ids, level):
        if level > depth: return
        kids = collections.defaultdict(list)
        for i in ids:
            for c in nodes[i].children_refs: kids[name(nodes[c])].append(c)
        for k, cs in sorted(kids.items(), key=lambda e: -sum(sum(nodes[c].times) for c in e[1])):
            v = sum(sum(nodes[c].times) for c in cs)
            if 100 * v / total < floor: continue
            print(f'   {"  " * level}{100 * v / total:5.1f}%  {k}')
            merge(cs, level + 1)
    merge(hits, 1)


CSS = """
:root { --surface:#ffffff; --ink:#191919; --ink2:#666666; --grid:#e7e7e7; --bar:#257de0; --track:#f3f3f3; --row:#fafafa; }
@media (prefers-color-scheme: dark) {
  :root { --surface:#191919; --ink:#efefef; --ink2:#9c9c9c; --grid:#303030; --bar:#338ced; --track:#242424; --row:#1f1f1f; }
}
body { background:var(--surface); color:var(--ink); font:14px/1.45 system-ui, sans-serif; margin:24px auto; max-width:1100px; padding:0 16px; }
h1 { font-size:20px; margin:0 0 4px; } h2 { font-size:17px; margin:32px 0 6px; border-top:1px solid var(--grid); padding-top:20px; }
h3 { font-size:14px; margin:20px 0 6px; } .sub { color:var(--ink2); margin:0 0 12px; }
nav a { color:var(--bar); margin-right:14px; text-decoration:none; }
.tiles { display:flex; gap:12px; flex-wrap:wrap; margin:10px 0; }
.tile { border:1px solid var(--grid); border-radius:8px; padding:8px 12px; min-width:120px; }
.tile b { display:block; font-size:20px; font-variant-numeric:tabular-nums; } .tile span { color:var(--ink2); font-size:12px; }
table { border-collapse:collapse; width:100%; font-variant-numeric:tabular-nums; }
th { text-align:left; color:var(--ink2); font-weight:500; font-size:12px; border-bottom:1px solid var(--grid); padding:4px 6px; }
td { padding:3px 6px; border-bottom:1px solid var(--grid); } td.n { text-align:right; white-space:nowrap; } td.m { font-family:ui-monospace, monospace; font-size:12.5px; word-break:break-all; }
.track { background:var(--track); border-radius:0 4px 4px 0; height:10px; width:160px; }
.bar { background:var(--bar); height:10px; border-radius:0 4px 4px 0; min-width:1px; }
details { margin-left:14px; } details > summary { cursor:pointer; list-style:none; padding:2px 4px; border-radius:4px; }
details > summary:hover { background:var(--row); } details > summary::before { content:'▸ '; color:var(--ink2); }
details[open] > summary::before { content:'▾ '; } .leaf { margin-left:14px; padding:2px 4px; } .leaf::before { content:'  '; white-space:pre; }
.tn { font-family:ui-monospace, monospace; font-size:12.5px; } .tv { color:var(--ink2); font-variant-numeric:tabular-nums; margin-left:6px; }
.vanilla .tn { color:var(--ink2); }
button { font:inherit; background:none; color:var(--bar); border:1px solid var(--grid); border-radius:6px; padding:2px 10px; cursor:pointer; margin-right:6px; }
"""


def esc(s):
    return s.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;').replace('"', '&quot;')


def short(k):
    return k[len(MOD) + 1:] if k.startswith(MOD + '.') else k


def bar(frac, tip):
    w = max(0.0, min(1.0, frac)) * 100
    return f'<div class="track" title="{esc(tip)}"><div class="bar" style="width:{w:.2f}%"></div></div>'


def analyse(path):
    """What the page shows for one profile: its numbers, the mod's entry points, its methods, and its tree."""
    d, th, nodes = load(path)
    m = d.metadata; ticks = max(1, m.number_of_ticks)
    first, first_ids, tick = collections.Counter(), collections.defaultdict(list), [0]

    def walk(i, in_tick):
        n = nodes[i]; t = sum(n.times)
        if name(n) == TICK and not in_tick: tick[0] += t; in_tick = True
        if in_tick and n.class_name.startswith(MOD): first[name(n)] += t; first_ids[name(n)].append(i); return
        for c in n.children_refs: walk(c, in_tick)
    for r in th.children_refs: walk(r, False)
    incl, own = inclusive(th, nodes)
    mod = sum(first.values())
    return dict(path=path, comment=m.comment, secs=(m.end_time - m.start_time) / 1000, ticks=ticks,
                tick=tick[0] or sum(th.times), mod=mod, first=first, first_ids=first_ids, incl=incl, own=own, nodes=nodes)


def tree_html(a, floor=0.5, depth=16):
    """The mod's entry points as a call tree merged by method, down to what's over floor % of the mod's time."""
    nodes, mod, ticks = a['nodes'], a['mod'] or 1, a['ticks']
    out = []

    def row(k, v):
        cls = '' if k.startswith(MOD) else ' vanilla'
        return (f'<span class="tn{cls}">{esc(short(k))}</span>'
                f'<span class="tv">{100 * v / mod:.1f}% of the mod · {v / ticks:.4f} ms/tick</span>')

    def merge(ids, level):
        kids = collections.defaultdict(list)
        for i in ids:
            for c in nodes[i].children_refs: kids[name(nodes[c])].append(c)
        for k, cs in sorted(kids.items(), key=lambda e: -sum(sum(nodes[c].times) for c in e[1])):
            v = sum(sum(nodes[c].times) for c in cs)
            if 100 * v / mod < floor: continue
            has = level < depth and any(100 * sum(sum(nodes[g].times) for g in nodes[c].children_refs) / mod >= floor for c in cs)
            if has:
                out.append(f'<details{" open" if level < 2 else ""}><summary>{row(k, v)}</summary>')
                merge(cs, level + 1)
                out.append('</details>')
            else:
                out.append(f'<div class="leaf">{row(k, v)}</div>')
    for k, v in a['first'].most_common():
        if 100 * v / mod < floor: continue
        out.append(f'<details open><summary>{row(k, v)}</summary>')
        merge(a['first_ids'][k], 1)
        out.append('</details>')
    return '\n'.join(out)


def html(out, paths, n=40):
    runs = [analyse(p) for p in paths]
    parts = [f'<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>Concord profile</title><style>{CSS}</style></head><body>',
             '<h1>Concord: spark profile</h1>',
             f'<p class="sub">{len(runs)} profile(s), the Server thread. Times are summed samples (on Windows spark samples every 4 ms, so small entries are fuzzy).</p>']
    if len(runs) > 1:
        parts.append('<nav>' + ''.join(f'<a href="#p{i}">{esc(r["comment"] or r["path"].split("/")[-1])}</a>' for i, r in enumerate(runs)) + '</nav>')
        keys = collections.Counter()
        for r in runs:
            for k, v in r['first'].items(): keys[k] += v / r['ticks']
        parts.append('<h2>Side by side: the mod\'s entry points, ms a tick</h2><table><tr><th>entry point</th>'
                     + ''.join(f'<th>{esc(r["comment"] or str(i))}</th>' for i, r in enumerate(runs)) + '</tr>')
        for k, _ in keys.most_common(15):
            parts.append(f'<tr><td class="m">{esc(short(k))}</td>' + ''.join(f'<td class="n">{r["first"].get(k, 0) / r["ticks"]:.4f}</td>' for r in runs) + '</tr>')
        parts.append('<tr><td><b>the whole tick</b></td>' + ''.join(f'<td class="n"><b>{r["tick"] / r["ticks"]:.3f}</b></td>' for r in runs) + '</tr></table>')
    for i, r in enumerate(runs):
        ticks, tick, mod = r['ticks'], r['tick'] or 1, r['mod']
        parts.append(f'<h2 id="p{i}">{esc(r["comment"] or r["path"].split("/")[-1])}</h2>')
        parts.append(f'<p class="sub">{esc(r["path"].split("/")[-1])}</p><div class="tiles">'
                     f'<div class="tile"><b>{tick / ticks:.3f} ms</b><span>a whole tick (mean)</span></div>'
                     f'<div class="tile"><b>{mod / ticks:.3f} ms</b><span>the mod a tick</span></div>'
                     f'<div class="tile"><b>{100 * mod / tick:.1f}%</b><span>the mod\'s share</span></div>'
                     f'<div class="tile"><b>{ticks}</b><span>ticks over {r["secs"]:.0f} s</span></div></div>')
        top_first = r['first'].most_common(10); big = top_first[0][1] if top_first else 1
        parts.append('<h3>Where the mod\'s time goes (entry points from the tick)</h3><table><tr><th>entry point</th><th>% of tick</th><th>ms/tick</th><th></th></tr>')
        for k, v in top_first:
            parts.append(f'<tr><td class="m">{esc(short(k))}</td><td class="n">{100 * v / tick:.2f}%</td><td class="n">{v / ticks:.4f}</td>'
                         f'<td>{bar(v / big, f"{short(k)}: {v / ticks:.4f} ms a tick, {100 * v / tick:.2f}% of the tick")}</td></tr>')
        parts.append('</table>')
        ms = sorted(((k, v) for k, v in r['incl'].items() if k.startswith(MOD)), key=lambda x: -x[1])[:n]
        big = ms[0][1] if ms else 1
        parts.append(f'<h3>The mod\'s methods by time inside them (top {n}; recursion counted once)</h3>'
                     '<table><tr><th>method</th><th>% of tick</th><th>ms/tick</th><th>own</th><th></th></tr>')
        for k, v in ms:
            parts.append(f'<tr><td class="m">{esc(short(k))}</td><td class="n">{100 * v / tick:.2f}%</td><td class="n">{v / ticks:.4f}</td>'
                         f'<td class="n">{100 * r["own"][k] / tick:.2f}%</td>'
                         f'<td>{bar(v / big, f"{short(k)}: {v / ticks:.4f} ms a tick inside it, {100 * r["own"][k] / tick:.2f}% in itself")}</td></tr>')
        parts.append('</table>')
        parts.append(f'<h3>Call tree from the mod\'s entry points</h3><p class="sub">Merged by method; '
                     'anything under 0.5% of the mod\'s time is left out. Grey is vanilla or a library.</p>'
                     f'<div><button onclick="document.querySelectorAll(\'#t{i} details\').forEach(d=>d.open=true)">open all</button>'
                     f'<button onclick="document.querySelectorAll(\'#t{i} details\').forEach(d=>d.open=false)">close all</button></div>'
                     f'<div id="t{i}">{tree_html(r)}</div>')
    parts.append('</body></html>')
    open(out, 'w', encoding='utf-8').write('\n'.join(parts))
    print(f'wrote {out}')


if __name__ == '__main__':
    if not args: print(__doc__); sys.exit(1)
    cmd, rest = args[0], args[1:]
    if cmd == 'html': html(rest[0], rest[1:])
    elif cmd == 'share': share(rest)
    elif cmd == 'top': top(rest[0], int(rest[1]) if len(rest) > 1 else 30)
    elif cmd == 'drill': drill(rest[0], rest[1], int(rest[2]) if len(rest) > 2 else 3)
    else: print(__doc__); sys.exit(1)
