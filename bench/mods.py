"""mods.py LIST DIR : downloads every mod of the list that Modrinth has, by checksum. Says what is missing."""
import hashlib, json, os, sys, urllib.request
from concurrent.futures import ThreadPoolExecutor
want = dict(l.split(' ', 1) for l in open(sys.argv[1]).read().split('\n') if l.strip()); out = sys.argv[2]
UA = {'User-Agent': 'RemoteConstruct/minecraft-factory-bot (test bench)', 'Content-Type': 'application/json'}
need = {h: n for h, n in want.items() if not os.path.exists(os.path.join(out, n))}
found = {}
hs = list(need)
for i in range(0, len(hs), 50):
    q = urllib.request.Request('https://api.modrinth.com/v2/version_files', json.dumps({'hashes': hs[i:i + 50], 'algorithm': 'sha1'}).encode(), UA)
    found.update(json.load(urllib.request.urlopen(q, timeout=60)))
def get(h):
    f = next(f for f in found[h]['files'] if f['hashes']['sha1'] == h)
    for t in range(4):
        try:
            d = urllib.request.urlopen(urllib.request.Request(f['url'], headers={'User-Agent': UA['User-Agent']}), timeout=120).read()
            if hashlib.sha1(d).hexdigest() == h: open(os.path.join(out, need[h]), 'wb').write(d); return
        except OSError as e: err = e
    print('failed', need[h])
with ThreadPoolExecutor(8) as p: list(p.map(get, [h for h in need if h in found]))
miss = [n for h, n in want.items() if not os.path.exists(os.path.join(out, n))]
print(len(want) - len(miss), 'of', len(want), 'mods'); print('missing:', *miss, sep='\n  ')
