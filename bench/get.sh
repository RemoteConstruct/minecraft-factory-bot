#!/bin/bash
# get.sh DIR : the NeoForge server from its makers and the mods from Modrinth, each checked against bench/mods.txt
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"; mkdir -p "$1/mods"; cd "$1"; V=21.1.268
if [ ! -f "libraries/net/neoforged/neoforge/$V/unix_args.txt" ]; then
  curl -fsSL --retry 4 -o installer.jar "https://maven.neoforged.net/releases/net/neoforged/neoforge/$V/neoforge-$V-installer.jar"
  java -jar installer.jar --installServer . > install.log 2>&1 || { tail -30 install.log; exit 1; }
  rm -f installer.jar
fi
python3 "$HERE/mods.py" "$HERE/mods.txt" mods
