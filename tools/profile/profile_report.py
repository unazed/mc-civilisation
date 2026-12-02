#!/usr/bin/env python3
"""Reads spark profiles saved with `/spark profiler stop --save-to-file` (run/config/spark/*.sparkprofile).

Setup, once (in the cloud: GitHub and PyPI are reachable there):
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
Options: --gen DIR (where spark_pb2 was generated, default /tmp/sparkgen).

Times are summed samples of the Server thread; ms a tick is that over the profile's tick count. In a
spikes-only profile (--only-ticks-over) the tick count is every tick seen, the samples only the slow ones.
"""
import collections, sys

args = sys.argv[1:]
gen = '/tmp/sparkgen'
if '--gen' in args:
    i = args.index('--gen'); gen = args[i + 1]; del args[i:i + 2]
sys.path.insert(0, gen); sys.setrecursionlimit(100000)
from spark import spark_sampler_pb2 as sp  # noqa: E402

MOD = 'dev.concord'
TICK = 'net.minecraft.server.MinecraftServer.tickServer'


def name(n):
    return f'{n.class_name}.{n.method_name}'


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


if __name__ == '__main__':
    if not args: print(__doc__); sys.exit(1)
    cmd, rest = args[0], args[1:]
    if cmd == 'share': share(rest)
    elif cmd == 'top': top(rest[0], int(rest[1]) if len(rest) > 1 else 30)
    elif cmd == 'drill': drill(rest[0], rest[1], int(rest[2]) if len(rest) > 2 else 3)
    else: print(__doc__); sys.exit(1)
