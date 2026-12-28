#!/bin/bash
# run.sh SERVER SEED TICKS OUT : one new world with the bot in it, as fast as the machine goes, then its log and film into OUT
HERE="$(cd "$(dirname "$0")" && pwd)"; S="$(cd "$1" && pwd)"; mkdir -p "$4"; OUT="$(cd "$4" && pwd)"; W="${WORK:-/tmp}/run-$2"
rm -rf "$W"; mkdir -p "$W/mods" "$W/link" "$W/schematics"; cd "$W"
ln -s "$S/libraries" libraries; for f in "$S"/mods/*.jar; do ln -s "$f" "mods/$(basename "$f")"; done; cp "$HERE/dist/factorybench.jar" mods/; cp "$HERE"/data/schematics/*.nbt schematics/
echo "eula=true" > eula.txt
printf 'online-mode=false\nserver-ip=127.0.0.1\nserver-port=25600\nlevel-name=world\nlevel-seed=%s\nview-distance=8\nsimulation-distance=6\nmax-tick-time=-1\nspawn-protection=0\nsync-chunk-writes=false\ndifficulty=normal\n%b' "$2" "$PROPS" > server.properties
printf 'link_dir = %s\nroutes_file = %s\nmodules_file = %s\nplan_file = %s\nauto_gather_for_builds = true\nmax_furnaces = 6\nat_night = work\ndeath_reset = true\n' "$W/link" "$HERE/data/item_routes.json" "$HERE/data/modules/modules.json" "$HERE/data/plan.json" > factorybot.cfg
mkfifo in; (sleep 21000 > in &)
java -Xmx${MEM:-7g} $JO @libraries/net/neoforged/neoforge/21.1.268/unix_args.txt nogui < in > out.txt 2>&1 & P=$!
for i in $(seq 1 240); do sleep 5; grep -q "Done (" out.txt && break; kill -0 $P 2>/dev/null || break; done
if ! grep -q "Done (" out.txt; then echo "the server did not start"; grep -nE "ERROR|FATAL|requires|Missing|missing" out.txt | cut -c1-260 | tail -60; tail -40 out.txt | cut -c1-200; kill $P; tail -c 400000 out.txt > "$OUT/log-$2.txt"; exit 1; fi
echo "tick sprint $3" > in
for i in $(seq 1 ${MINUTES:-300}); do sleep 60; grep -q "Sprint completed\|TOTAL died" out.txt && break; kill -0 $P 2>/dev/null || break; done
echo stop > in; sleep 25; kill $P 2>/dev/null
grep "fa.be.Bench/\]" out.txt | sed 's/^\[\([0-9:]*\)\] \[Server thread\/[A-Z]*\] \[fa.be.Bench\/\]: /\1 /' | gzip > "$OUT/log-$2.txt.gz"; [ -f film.jsonl ] && gzip -c film.jsonl > "$OUT/film-$2.jsonl.gz"
zcat "$OUT/log-$2.txt.gz" | grep -E "plan_step|death: |barren|\[bench\]|TOTAL" | cut -c1-200 | tail -60
# the whole log and film again as text, for whoever can read the job log but not fetch the files
for f in log-$2.txt.gz film-$2.jsonl.gz; do [ -f "$OUT/$f" ] && { echo "@@BEGIN $f"; base64 -w 4000 "$OUT/$f"; echo "@@END $f"; }; done
