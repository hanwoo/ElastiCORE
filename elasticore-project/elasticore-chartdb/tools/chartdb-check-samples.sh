#!/usr/bin/env bash
# Runs chartdb-check.sh for every sample that commits its DDL, on each database the DDL is written for.
#   tools/chartdb-check-samples.sh            (run from anywhere; PYTHON and CHARTDB_HOME as for chartdb-check.sh)
TOOLS="$(cd "$(dirname "$0")" && pwd)"
SAMPLES="$(cd "$TOOLS/../.." && pwd)"
FAILED=0
for s in "elasticore-sample-petstore hexagonal 23" "elasticore-template-ddd hexagonal" "elasticore-template layered/v2" \
         "elasticore-template-kt layered/kotlin"; do
    set -- $s
    for db in postgresql h2 oracle sqlserver; do
        echo "== $1 $db"
        # The third word is the sample's ddl { oracleVersion }, where its build.gradle says one.
        ORACLE_VERSION="${3:-}" bash "$TOOLS/chartdb-check.sh" "$SAMPLES/$1" "$2" "$db" || FAILED=1
    done
done
exit $FAILED
