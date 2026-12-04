#!/usr/bin/env bash
# Holds a blueprint's diagram to ChartDB itself: the JSON is read by ChartDB's own import, written
# again by its own export, brought back into the blueprint (which must not change), and exported as
# SQL by ChartDB, which is compared with the DDL the generator committed.
#
#   tools/chartdb-check.sh <project dir> [architecture] [database]
#
#   <project dir>   a project with src/main/resources/blueprint, and db/schema-{database}.sql beside it
#   [architecture]  the project's build.gradle value: layered (default), ddd, hexagonal, layered/kotlin
#   [database]      the database of the project's DDL: postgresql (default), h2, oracle, sqlserver
#
#   ORACLE_VERSION  the project's ddl { oracleVersion }, where it says one (23: a boolean is BOOLEAN)
#   CHARTDB_HOME    a clone of https://github.com/chartdb/chartdb with node_modules;
#                   default build/chartdb-src of this module, cloned and installed when missing
#   PYTHON          the Python 3 to run sqlcmp.py with; default python3, then python
#
# Needs git, node and npm, Python 3. Run from anywhere; exits 1 when anything differs.
set -u

PROJECT="${1:?usage: chartdb-check.sh <project dir> [architecture] [database]}"
ARCHITECTURE="${2:-layered}"
DATABASE="${3:-postgresql}"
OPTIONS="-Parchitecture=$ARCHITECTURE -Pdatabase=$DATABASE"
if [ "$DATABASE" = "oracle" ] && [ -n "${ORACLE_VERSION:-}" ]; then OPTIONS="$OPTIONS -PoracleVersion=$ORACLE_VERSION"; fi
TOOLS="$(cd "$(dirname "$0")" && pwd)"
MODULE="$(dirname "$TOOLS")"
ROOT="$(cd "$MODULE/../.." && pwd)"
PROJECT="$(cd "$PROJECT" && pwd)"
# Native programs (git, node, java) take C:/... on Windows, not /c/...
if command -v cygpath > /dev/null 2>&1; then
    TOOLS="$(cygpath -m "$TOOLS")"; MODULE="$(cygpath -m "$MODULE")"; ROOT="$(cygpath -m "$ROOT")"
    PROJECT="$(cygpath -m "$PROJECT")"
fi
CHARTDB_HOME="${CHARTDB_HOME:-$MODULE/build/chartdb-src}"
BLUEPRINT="$PROJECT/src/main/resources/blueprint"
DDL="$PROJECT/src/main/resources/db/schema-$DATABASE.sql"
NAME="$(basename "$PROJECT")-$DATABASE"
WORK="$MODULE/build/chartdb-check"
TASK=":elasticore-project:elasticore-chartdb"
PYTHON="${PYTHON:-$(command -v python3 || command -v python)}"
FAILED=0

[ -d "$BLUEPRINT" ] || { echo "no blueprint: $BLUEPRINT"; exit 2; }
mkdir -p "$WORK"

if [ ! -f "$CHARTDB_HOME/package.json" ]; then
    echo "[check] cloning ChartDB into $CHARTDB_HOME"
    git clone --depth 1 -q https://github.com/chartdb/chartdb.git "$CHARTDB_HOME" || exit 2
fi
if [ ! -d "$CHARTDB_HOME/node_modules" ]; then
    echo "[check] npm install (once)"
    (cd "$CHARTDB_HOME" && npm install --no-audit --no-fund > "$WORK/npm.log" 2>&1) || { tail -5 "$WORK/npm.log"; exit 2; }
fi
mkdir -p "$CHARTDB_HOME/src/__ext" && cp "$TOOLS/validate.test.ts" "$CHARTDB_HOME/src/__ext/validate.test.ts"
echo "[check] ChartDB $(cd "$CHARTDB_HOME" && git log --format='%h %s' -1)"

# 1. blueprint -> JSON
JSON="$WORK/$NAME.json"
(cd "$ROOT" && ./gradlew $TASK:chartdbToJson -Pblueprint="$BLUEPRINT" -Pjson="$JSON" $OPTIONS \
    --console=plain -q) 2>&1 | grep "chartdb\]" | grep -v " wrote "
[ -f "$JSON" ] || { echo "[check] FAILED: no diagram was written"; exit 1; }

# 2. ChartDB's own import, export and SQL export
if (cd "$CHARTDB_HOME" && CHARTDB_FILES="$JSON" npx vitest run src/__ext/validate.test.ts > "$WORK/$NAME.vitest.log" 2>&1); then
    echo "[check] import   ok: ChartDB reads the diagram ($WORK/$NAME.reexport.json, $NAME.chartdb.sql)"
else
    echo "[check] import   FAILED: see $WORK/$NAME.vitest.log"; grep -a "Error\|expected\|×" "$WORK/$NAME.vitest.log" | head -10
    exit 1
fi

# 3. what ChartDB exported, back into the blueprint: nothing edited, so nothing may change
SYNC="$( (cd "$ROOT" && ./gradlew $TASK:chartdbSync -Pblueprint="$BLUEPRINT" -Pjson="$WORK/$NAME.reexport.json" \
    $OPTIONS -PdryRun=true --console=plain -q) 2>&1 | grep "chartdb\]")"
if echo "$SYNC" | grep -q "applied\|NOT APPLIED\|DIFFERS\|picture"; then
    echo "[check] sync     FAILED: ChartDB's export is not the blueprint's diagram"; echo "$SYNC" | head -20; FAILED=1
else
    echo "[check] sync     ok: ChartDB's export changes nothing in the blueprint"
fi

# 4. ChartDB's SQL against the committed DDL
if [ -f "$DDL" ]; then
    if "$PYTHON" "$TOOLS/sqlcmp.py" "$DDL" "$WORK/$NAME.chartdb.sql" "$DATABASE" > "$WORK/$NAME.sqlcmp.txt"; then
        echo "[check] sql      ok: ChartDB's SQL has the tables of $(basename "$DDL")"
    else
        echo "[check] sql      FAILED: '-' the DDL's, '+' ChartDB's"; FAILED=1
    fi
    cat "$WORK/$NAME.sqlcmp.txt"
else
    echo "[check] sql      skipped: no $DDL"
fi
exit $FAILED
