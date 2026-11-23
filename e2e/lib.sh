# Shared helpers for the end-to-end scenarios (bash + curl, no browser). Used by 04 and later scripts.
# The scenarios run against a TEST-MODE server that nobody else is using, never against a person's playground
# and never against production: see docs/ops/local-test-server.md.
B=${BASE:-http://localhost:8082}
SERVER_DIR=${SERVER_DIR:-/c/TFS/wildfly-test-auto}
DB=${TEST_DB:-stravainfo_test_auto}
T=$(cat /tmp/e2e_dir)
FAILS=0
ok()   { echo "  PASS  $*"; }
bad()  { echo "  FAIL  $*"; FAILS=$((FAILS+1)); }
code() { curl -s -o "$T/out.html" -w "%{http_code}" "$@"; }
text() { sed 's/<[^>]*>/ /g' "$T/out.html" | tr -s ' \n'; }
login() { code -c "$1" -b "$1" -X POST -H "Origin: $B" --data-urlencode "email=$2" --data-urlencode "name=$3" $B/test-login; }
link_strava() { loc=$(curl -s -o /dev/null -w "%{redirect_url}" "$B/test-strava/authorize/new?redirect_uri=$B/api/Auth&state=popup&first=$2&last=$3&sex=F"); code -c "$1" -b "$1" "$loc"; }
CONF=$SERVER_DIR/configuration/standalone.xml
PW=$(grep -o 'user-name="[^"]*" password="[^"]*"' $CONF | sed -n 2p | sed -E 's/.*password="([^"]*)".*/\1/')
US=$(grep -o 'user-name="[^"]*" password="[^"]*"' $CONF | sed -n 2p | sed -E 's/.*user-name="([^"]*)".*/\1/')
MYSQL="/c/Program Files/MySQL/MySQL Server 9.1/bin/mysql.exe"
sql() { MYSQL_PWD="$PW" "$MYSQL" -u "$US" -N -e "$1" $DB 2>/dev/null; }
finish() { echo; echo "failures: $FAILS"; exit $FAILS; }
