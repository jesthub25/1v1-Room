#!/usr/bin/env bash
# Gercek Paper sunucusunda 1v1Arena entegrasyon testi.
# Kullanim: run.sh <paper-surumu|latest> <plugin-jar> [bagli-plugin-klasoru]
# Ucuncu parametre verilirse ClanSwordPlugin, RoseAC ve HubThat ile baglanti testi (hooks.js) calisir.
set -euo pipefail

SPEC="$1"
PLUGIN_JAR="$(realpath "$2")"
HERE="$(cd "$(dirname "$0")" && pwd)"
HOOKS="${3:+$(realpath "${3:-.}")}"
SERVER="$(pwd)/server-$SPEC"
rm -rf "$SERVER"
mkdir -p "$SERVER/plugins/1v1Arena"

VERSION="$(python3 "$HERE/fetch.py" "$SPEC" "$SERVER")"
echo "Test edilen Paper surumu: $VERSION"
echo "PAPER_VERSION=$VERSION" >> "${GITHUB_ENV:-/dev/null}"

MAJOR="${VERSION%%.*}"
MINOR="$(echo "$VERSION" | cut -d. -f2)"
PATCH="$(echo "$VERSION" | cut -d. -f3)"; PATCH="${PATCH:-0}"
pick_java() { local v="JAVA_HOME_$1_X64"; echo "${!v:-$JAVA_HOME}/bin/java"; }
if [ "$MAJOR" -ge 26 ]; then
  JAVA="$(pick_java 25)"
elif [ "$MINOR" -le 16 ]; then
  JAVA="$(pick_java 11)"
elif [ "$MINOR" -lt 20 ] || { [ "$MINOR" -eq 20 ] && [ "$PATCH" -lt 5 ]; }; then
  JAVA="$(pick_java 17)"
else
  JAVA="$(pick_java 21)"
fi
if [ "$MAJOR" -eq 1 ] && [ "$MINOR" -lt 19 ]; then
  LEVEL_TYPE="flat"
else
  LEVEL_TYPE="minecraft\\:flat"
fi
"$JAVA" -version

cp "$PLUGIN_JAR" "$SERVER/plugins/1v1Arena.jar"

# Test icin kisa sureler
sed -e 's/^  mac-suresi: .*/  mac-suresi: 15/' \
    -e 's/^  bitis-bekleme-suresi: .*/  bitis-bekleme-suresi: 8/' \
    -e 's/^  kapi-silme-suresi: .*/  kapi-silme-suresi: 1/' \
    "$HERE/../../src/main/resources/config.yml" > "$SERVER/plugins/1v1Arena/config.yml"

cat > "$SERVER/eula.txt" <<EOF
eula=true
EOF
cat > "$SERVER/server.properties" <<EOF
online-mode=false
enable-rcon=true
rcon.password=test
rcon.port=25575
server-port=25565
level-type=$LEVEL_TYPE
generate-structures=false
spawn-protection=0
difficulty=peaceful
gamemode=survival
pvp=true
view-distance=4
simulation-distance=4
max-players=10
spawn-monsters=false
spawn-animals=false
enforce-secure-profile=false
EOF
cat > "$SERVER/bukkit.yml" <<EOF
settings:
  connection-throttle: -1
EOF

if [ -n "$HOOKS" ]; then
  cp "$HOOKS"/*.jar "$SERVER/plugins/"
  rm -f "$SERVER/plugins/WorldEdit.jar"
  sed -i -e 's/^  cikis-suresi: .*/  cikis-suresi: 8/' -e 's/^  mac-suresi: .*/  mac-suresi: 120/' "$SERVER/plugins/1v1Arena/config.yml"
  mkdir -p "$SERVER/plugins/RoseAC" "$SERVER/plugins/HubThat" "$SERVER/plugins/bStats"
  printf 'sadece-bildirim: true\n' > "$SERVER/plugins/RoseAC/config.yml"
  printf 'enabled: false\n' > "$SERVER/plugins/bStats/config.yml"
  printf 'update-checker:\n  enable: false\ngamemode:\n  set-on-join: false\nteleportation:\n  teleport-to-hub-on-join: false\n  teleport-to-hub-on-respawn: false\n  respawn-handler: false\n' > "$SERVER/plugins/HubThat/config.yml"
fi

cd "$SERVER"
: > all.log
PID=""
cleanup() { [ -n "$PID" ] && kill "$PID" 2>/dev/null || true; }
trap cleanup EXIT

start_server() {
  "$JAVA" -Xms1G -Xmx2G -Dcom.mojang.eula.agree=true -jar paper.jar --nogui > console.log 2>&1 &
  PID=$!
  for i in $(seq 1 300); do
    if grep -q "Done (" console.log 2>/dev/null; then break; fi
    if ! kill -0 "$PID" 2>/dev/null; then echo "Sunucu kapandi!"; tail -100 console.log; exit 1; fi
    sleep 1
  done
  grep -q "Done (" console.log || { echo "Sunucu 300 sn icinde acilmadi"; tail -100 console.log; exit 1; }
  echo "Sunucu hazir."
}

start_server
RESULT=0
if [ -z "$HOOKS" ]; then
  node "$HERE/test.js" "$VERSION" "$(cat worldedit.txt)" || RESULT=1
else
  node "$HERE/hooks.js" "$VERSION" baglanti || RESULT=1
  # Mac ortasinda sunucuyu oldur, yeniden ac: arena duzelmeli
  SERVER_PID=$PID node "$HERE/hooks.js" "$VERSION" cokme || RESULT=1
  wait "$PID" 2>/dev/null || true
  cat console.log >> all.log
  rm -f world*/session.lock
  start_server
  node "$HERE/hooks.js" "$VERSION" duzelme || RESULT=1
fi

node -e "
const {Rcon}=require('$HERE/node_modules/rcon-client');
Rcon.connect({host:'127.0.0.1',port:25575,password:'test'}).then(async r=>{await r.send('stop');r.end();}).catch(()=>{});
" || true
for i in $(seq 1 60); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
cat all.log console.log > birlesik.log && mv birlesik.log console.log

echo "================ 1v1Arena log satirlari ================"
grep -E "1v1Arena|org\.jestron\.arena" console.log | head -150 || true
echo "========================================================"
echo "================ WorldEdit log satirlari ==============="
grep -iE "worldedit" console.log | head -40 || true
echo "========================================================"

if ! grep -q "1v1Arena v.* aktif edildi" console.log; then
  echo "HATA: Plugin aktif edilemedi"; RESULT=1
fi
if grep -nE "at org\.jestron\.arena1v1|Could not pass event .* to 1v1Arena|Error occurred while enabling 1v1Arena|Exception.*1v1Arena|\[1v1Arena\].*(WARN|ERROR)|(WARN|ERROR)\]: \[1v1Arena\]" console.log; then
  echo "HATA: Sunucu logunda plugin hatasi/uyarisi var"; RESULT=1
fi
if [ -n "$HOOKS" ] && ! grep -q "Klan: bagli | RoseAC: bagli | HubThat: bagli" console.log; then
  echo "HATA: baglantilardan biri kurulamadi"; RESULT=1
fi
exit $RESULT
