#!/bin/bash
# Runs every scenario in order against a test-mode server on a FRESH database. Usage:
#   scripts/local-test/start-test-server.ps1 -DummyAuth0 -ResetDatabase -Port 8082 -BaseDir C:\TFS\wildfly-test-auto -DbName stravainfo_test_auto
#   e2e/run-all.sh
cd "$(dirname "$0")"
BASE=${BASE:-http://localhost:8082}
[ "$(curl -s -o /dev/null -w '%{http_code}' $BASE/test-login)" = 200 ] || { echo "No test server answering at $BASE (is test mode running?)"; exit 2; }
TOTAL=0
for s in 01-*.sh 02-*.sh 03-*.sh 04-*.sh 05-*.sh 06-*.sh 07-*.sh 08-*.sh 09-*.sh 10-*.sh; do
  echo; echo "################ $s"
  out=$(bash ./$s 2>&1); echo "$out" | grep -E "^==|PASS|FAIL|failures|Alice's|competition id|note:" 
  n=$(echo "$out" | grep -c "^  FAIL"); TOTAL=$((TOTAL+n))
done
echo; echo "=========== TOTAL FAILURES: $TOTAL"; exit $TOTAL
