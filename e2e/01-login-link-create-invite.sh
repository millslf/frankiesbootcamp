#!/bin/bash
# Scenario 1: Alice logs in, links fake Strava, creates a competition, invites Bob; Bob logs in, links, accepts.
B=${BASE:-http://localhost:8082}
T=$(mktemp -d)
A="$T/alice.jar"; BO="$T/bob.jar"
ok()   { echo "  PASS  $*"; }
bad()  { echo "  FAIL  $*"; FAILS=$((FAILS+1)); }
FAILS=0
code() { curl -s -o "$T/out.html" -w "%{http_code}" "$@"; }

login() {   # login <jar> <email> <name>
  code -c "$1" -b "$1" -X POST -H "Origin: $B" --data-urlencode "email=$2" --data-urlencode "name=$3" $B/test-login
}
link_strava() {  # link_strava <jar> <first> <last>
  loc=$(curl -s -o /dev/null -w "%{redirect_url}" "$B/test-strava/authorize/new?redirect_uri=$B/api/Auth&state=popup&first=$2&last=$3&sex=F")
  code -c "$1" -b "$1" "$loc"
}

echo "== 1. Alice logs in with the test login"
c=$(login $A alice@test.local "Alice Admin"); [ "$c" = 302 ] && ok "POST /test-login -> 302" || bad "login returned $c"
c=$(code -b $A -c $A $B/app/); echo "  /app/ -> $c"
grep -q -i "strava" $T/out.html && ok "new user is asked to link Strava" || bad "expected the Strava onboarding page"

echo "== 2. Alice links the fake Strava"
c=$(link_strava $A Alice Tester); [ "$c" = 200 ] && ok "callback /api/Auth -> 200 (linked)" || { bad "link returned $c"; head -c 300 $T/out.html; echo; }
c=$(code -b $A -c $A $B/app/); echo "  /app/ -> $c"
if grep -q -i "competition" $T/out.html; then ok "after linking, the app moves on to competitions"; else bad "no competition page after linking"; fi

echo "== 3. Alice creates a competition"
START=$(date -d "-60 days" +%Y-%m-%d 2>/dev/null || date -v-60d +%Y-%m-%d)
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Test Comp One" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "endDate=" --data-urlencode "startingGoal=20" $B/app/competition-setup)
echo "  create -> $c"; [ "$c" = 302 ] && ok "competition created (redirect)" || { bad "create returned $c"; sed 's/<[^>]*>//g' $T/out.html | tr -s ' \n' | head -c 400; echo; }
c=$(code -b $A -c $A $B/app/); echo "  /app/ -> $c"
grep -q "Test Comp One" $T/out.html && ok "dashboard shows Test Comp One" || echo "  (competition name not on the dashboard page; checking competitions list)"
c=$(code -b $A -c $A $B/app/competitions); grep -q "Test Comp One" $T/out.html && ok "competition listed under Competitions" || bad "competition not listed"

echo "== 4. Alice looks at the invitation page and invites Bob"
CID=$(curl -s -b $A -c $A $B/app/competitions | grep -o "competitionId=[0-9]*" | head -1 | cut -d= -f2); echo "  competition id: ${CID:-unknown}"
if [ -n "$CID" ]; then
  c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=bulkInvite" --data-urlencode "competitionId=$CID" --data-urlencode "emails=bob@test.local" --data-urlencode "message=Join us! https://evil.example/phish" $B/app/competition-invitations)
  echo "  bulkInvite -> $c"
  grep -q -i "invit" $T/out.html && ok "invite submitted" || bad "no invite feedback"
fi

echo "== 5. Bob logs in, links Strava and sees the invitation"
c=$(login $BO bob@test.local "Bob Builder"); [ "$c" = 302 ] && ok "Bob logged in" || bad "Bob login $c"
c=$(link_strava $BO Bob Builder); [ "$c" = 200 ] && ok "Bob linked fake Strava" || bad "Bob link $c"
c=$(code -b $BO -c $BO $B/app/); echo "  /app/ -> $c"
sed 's/<[^>]*>//g' $T/out.html | tr -s ' \n' | grep -i -m3 "invit" || echo "  (no invite text on /app/)"
c=$(code -b $BO -c $BO $B/app/invitations); echo "  /app/invitations -> $c"
sed 's/<[^>]*>//g' $T/out.html | tr -s ' \n' | grep -i -m3 "Test Comp One" && ok "Bob sees the invitation to Test Comp One" || bad "Bob does not see the invitation"

echo; echo "failures: $FAILS   (cookie jars and pages in $T)"
echo $T > /tmp/e2e_dir
