#!/bin/bash
# build.sh LIBRARIES MODS NESTED : makes dist/factorybench.jar. NESTED holds the jars that sit inside Create (META-INF/jarjar)
set -e
cd "$(dirname "$0")"; L=$1
python3 derive.py
rm -rf out; mkdir -p out/META-INF dist
NEO=$(find $L -name 'neoforge-21*-client.jar'); CREATE=$(ls $2/create-1.21.1-6*.jar)
CP="$NEO:$CREATE:$(find $3 -name '*.jar' | tr '\n' ':'):$(find $L -name '*.jar' ! -name 'neoforge-21*' ! -path '*/server/*' | tr '\n' ':')$(find $L -name 'neoforge-21*universal.jar')"
javac -nowarn -Xlint:none -proc:none -encoding UTF-8 --release 21 -d out -cp "$CP" $(find ../bot/src/core src -name '*.java') 2>&1 | grep -v "^Note\|^warning" || true
printf 'modLoader="javafml"\nloaderVersion="[1,)"\nlicense="All rights reserved"\n[[mods]]\nmodId="factorybench"\nversion="0.1"\ndisplayName="Factory Bench"\n' > out/META-INF/neoforge.mods.toml
rm -f dist/factorybench.jar; (cd out && zip -qr ../dist/factorybench.jar .); rm -rf out
