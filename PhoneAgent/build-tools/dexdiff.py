#!/usr/bin/env python3
"""Semantic fingerprint diff between two dex files, per method.

For every method it collects the multiset of: invoked methods, const-string values,
field references, new-instance / check-cast / instance-of types, numeric literals
(>= 16, small ones move around between compilers) and presence of throw/monitor ops.
Compiler noise is normalised away: synthetic accessors (access$NNN) are resolved to what
they wrap, captured-variable fields (val$x) lose their names, anonymous classes ($1, $2)
and lambdas are merged, anonymous-class constructor params are sorted.

usage: dexdiff.py ORIGINAL.dex REBUILT.dex [--pkg Lcom/phoneagent/app/core/Agent] [-v] [--only name]
  --pkg  'Lpkg/Class' matches that class and its inner classes; otherwise a substring.
"""
import re, subprocess, sys, os, collections, argparse, signal
signal.signal(signal.SIGPIPE, signal.SIG_DFL)

DEXDUMP = os.environ.get('DEXDUMP', '/tmp/claude-0/s/067287888229/scratchpad/sdk/build-tools/dexdump')

def norm(s):
    s = re.sub(r'\$\$ExternalSyntheticLambda\d+', '$$Lambda', s)
    s = re.sub(r'\$\$ExternalSynthetic\w+?\d+', '$$Synth', s)
    s = re.sub(r'lambda\$(\w+?)\$\d+', r'lambda$\1', s)
    s = re.sub(r'\$r8\$lambda\$[\w-]+', 'r8lambda', s)
    s = re.sub(r'\$(\d+)(?=[;$.])', '$N', s)
    s = re.sub(r'\.val\$\w+:', '.val$:', s)
    s = re.sub(r'\.this\$\d+:', '.this$:', s)
    return s

COLL = re.compile(r'Ljava/util/(?:ArrayList|LinkedList|List|Collection|AbstractList|AbstractCollection|Set|HashSet|LinkedHashSet);')
MAPS = re.compile(r'Ljava/util/(?:HashMap|LinkedHashMap|TreeMap|Map|AbstractMap);')

def norm_call(t):
    t = COLL.sub('LColl;', t)
    t = MAPS.sub('LMap;', t)
    t = re.sub(r'^L[^;]+;\.(toString:\(\)Ljava/lang/String;|equals:\(Ljava/lang/Object;\)Z|hashCode:\(\)I)$', r'LAny;.\1', t)
    m = re.match(r'(.*\$N;\.<init>):\((.*)\)V$', t)
    if m:
        params = re.findall(r'\[*(?:L[^;]+;|[ZBSCIJFD])', m.group(2))
        t = f"{m.group(1)}:({''.join(sorted(params))})V"
    return t

def sort_init(key):
    # anonymous/local class constructors: captured params may be reordered
    m = re.match(r'(.*\$N;->(?:<init>))\((.*)\)V$', key)
    if not m:
        return key
    params = re.findall(r'\[*(?:L[^;]+;|[ZBSCIJFD])', m.group(2))
    return f"{m.group(1)}({''.join(sorted(params))})V"

def in_scope(cls, pkg):
    if not pkg:
        return True
    if pkg.startswith('L'):
        base = norm(pkg)
        return cls == base + ';' or cls.startswith(base + '$')
    return pkg in cls

def dump(path, pkg):
    out = subprocess.run([DEXDUMP, '-d', path], capture_output=True, text=True, errors='replace').stdout
    methods = {}
    raw_access = {}
    cls = None; name = None; cur = None; in_methods = False
    for line in out.splitlines():
        sec = re.match(r"\s+(Static fields|Instance fields|Direct methods|Virtual methods)\s+-", line)
        if sec:
            in_methods = sec.group(1).endswith('methods'); cur = None; name = None; continue
        m = re.match(r"\s+Class descriptor\s+:\s+'(L[^']+;)'", line)
        if m:
            cls = norm(m.group(1)); continue
        m = re.match(r"\s+#\d+\s+:\s+\(in (L[^)]+;)\)", line)
        if m:
            cls = norm(m.group(1)); name = None; continue
        m = re.match(r"\s+name\s+:\s+'([^']+)'", line)
        if m:
            name = norm(m.group(1)); continue
        m = re.match(r"\s+type\s+:\s+'([^']+)'", line)
        if m and name is not None and in_methods:
            typ = norm(m.group(1))
            if re.match(r'access\$\d+$', name):
                cur = raw_access.setdefault(f"call {cls[:-1]};.{name}:{typ}", collections.Counter())
                continue
            if not in_scope(cls, pkg):
                cur = None; continue
            key = sort_init(f"{cls}->{name}{typ}")
            cur = methods.setdefault(key, collections.Counter())  # merged if anonymous classes collide
            continue
        if cur is None or '|' not in line:
            continue
        ins = line.split('|', 1)[1]
        ins = re.sub(r'^[0-9a-f]+:\s*', '', ins)
        op = ins.split(' ', 1)[0]
        if op.startswith('invoke-'):
            m = re.search(r'(L[^ ]+;\.[^ ]+:\([^ ]*\)[^ ]+)', ins)
            if m:
                t = norm(m.group(1))
                if t == 'Ljava/lang/StringBuilder;.<init>:(Ljava/lang/String;)V':
                    cur['call Ljava/lang/StringBuilder;.<init>:()V'] += 1
                    cur['call Ljava/lang/StringBuilder;.append:(Ljava/lang/String;)Ljava/lang/StringBuilder;'] += 1
                elif not t.startswith('Ljava/lang/Object;.<init>') and not t.startswith('Ljava/util/Objects;.requireNonNull'):
                    cur['call ' + norm_call(t)] += 1
        elif op.startswith('const-string'):
            m = re.search(r'"(.*)" // string@', ins)
            if m: cur['str ' + m.group(1)] = 1  # presence: compilers differ in constant reuse
        elif op.startswith(('iget', 'iput', 'sget', 'sput')):
            m = re.search(r'(L[^ ]+;\.[^ ]+:[^ ]+) // field@', ins)
            if m: cur[op.split('-')[0][:4] + ' ' + norm(m.group(1))] += 1
        elif op in ('new-instance', 'check-cast', 'instance-of', 'const-class'):
            m = re.search(r'(\[*L[^ ]+;|\[+[A-Z])', ins)
            if m: cur[op + ' ' + norm(m.group(1))] += 1
        elif op.startswith('const') and not op.startswith('const-string') and not op.startswith('const-class'):
            m = re.search(r'// #([0-9a-fA-F]+)', ins)
            if m:
                v = int(m.group(1), 16)
                if v >= 16 and v not in (0xffffffff, 0xffffffffffffffff):
                    cur['lit ' + hex(v)] = 1  # presence
        elif op in ('throw', 'monitor-enter'):
            cur['has ' + op] = 1
    # resolve synthetic accessors to what they wrap
    amap = {}
    for k, c in raw_access.items():
        inner = [t for t in c if t.startswith(('call ', 'iget ', 'iput ', 'sget ', 'sput '))]
        amap[k] = inner[0] if len(inner) == 1 else None
    for c in methods.values():
        for t in [t for t in c if t in amap]:
            n = c.pop(t)
            if amap[t]:
                c[amap[t]] += n
    return methods

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('orig'); ap.add_argument('new')
    ap.add_argument('--only', help='substring of method key to show in detail')
    ap.add_argument('--pkg', default='com/phoneagent')
    ap.add_argument('-v', action='store_true')
    a = ap.parse_args()
    A = dump(a.orig, a.pkg); B = dump(a.new, a.pkg)
    keys = sorted(set(A) | set(B))
    bad = 0
    for k in keys:
        if a.only and a.only not in k:
            continue
        ca, cb = A.get(k), B.get(k)
        if ca is None:
            print(f"ONLY-NEW  {k}"); bad += 1; continue
        if cb is None:
            print(f"ONLY-ORIG {k}"); bad += 1; continue
        if ca != cb:
            bad += 1
            print(f"DIFF      {k}")
            if a.v or a.only:
                for t in sorted(set(ca) | set(cb)):
                    if ca[t] != cb[t]:
                        print(f"     orig={ca[t]} new={cb[t]}  {t}")
    print(f"--- {bad} differing / {len(keys)} methods")

if __name__ == '__main__':
    main()
