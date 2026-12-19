#!/bin/bash
# Scenario 7: "Delete my account". Runs after 01 (Alice owns "Test Comp One" with other members).
# A new person (Zed) links Strava, creates a solo competition, then deletes their account. Alice, an admin of a shared
# competition, is refused. Everyone else's data must be untouched.
. "$(dirname "$0")/lib.sh"
A="$T/alice.jar"; Z="$T/zed.jar"; rm -f $Z
login $A alice@test.local "Alice Admin" >/dev/null
echo "== 21. Delete my account"

login $Z zed@test.local "Zed Leaver" >/dev/null
link_strava $Z 1 Zed Leaver >/dev/null
ZID=$(sql "SELECT a.id FROM athletes a JOIN app_users u ON u.athlete_id=a.id WHERE u.email='zed@test.local'")
[ -n "$ZID" ] && ok "Zed exists with a linked athlete ($ZID)" || bad "Zed has no linked athlete"
START=$(date -d "-3 days" +%Y-%m-%d)
code -b $Z -c $Z -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Zed Solo" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup >/dev/null
[ -n "$(sql "SELECT id FROM competitions WHERE name='Zed Solo'")" ] && ok "Zed created a solo competition" || bad "solo competition not created"
ALICE_BEFORE=$(sql "SELECT COUNT(*) FROM athletes")

echo "  -- the page"
c=$(code -b $Z -c $Z $B/app/delete-account)
[ "$c" = 200 ] && text | grep -q "DELETE" && ok "delete page shows (HTTP 200)" || bad "delete page problem (HTTP $c)"
grep -q "<script>[^<]" $T/out.html && ! grep -q 'nonce=' $T/out.html && bad "inline script without a nonce on the page"

echo "  -- a wrong confirmation does nothing"
c=$(code -b $Z -c $Z -X POST -H "Origin: $B" --data-urlencode "confirmation=nope" $B/app/delete-account)
[ -n "$(sql "SELECT id FROM athletes WHERE id=$ZID")" ] && ok "still there after a wrong confirmation" || bad "deleted on a wrong confirmation"

echo "  -- a forged request (no Origin) is refused"
c=$(code -b $Z -c $Z -X POST -H "Origin: http://evil.example" --data-urlencode "confirmation=DELETE" $B/app/delete-account)
[ -n "$(sql "SELECT id FROM athletes WHERE id=$ZID")" ] && ok "cross-site POST did not delete (HTTP $c)" || bad "cross-site POST deleted the account"

echo "  -- an admin of a shared competition is blocked"
c=$(code -b $A -c $A $B/app/delete-account)
text | grep -q "Test Comp One" && ok "Alice is told which competition blocks her" || bad "no blocker shown for Alice (HTTP $c)"
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "confirmation=DELETE" $B/app/delete-account)
[ -n "$(sql "SELECT id FROM athletes WHERE firstname='Alice'")" ] && ok "Alice was not deleted" || bad "Alice was deleted"

echo "  -- Zed deletes their account"
c=$(code -b $Z -c $Z -X POST -H "Origin: $B" --data-urlencode "confirmation=delete" $B/app/delete-account)
[ "$c" = 200 ] && text | grep -qi "deleted" && ok "goodbye page shown (HTTP $c)" || bad "no goodbye page (HTTP $c)"
[ -z "$(sql "SELECT id FROM athletes WHERE id=$ZID")" ] && ok "athlete row gone" || bad "athlete row remains"
[ -z "$(sql "SELECT id FROM app_users WHERE email='zed@test.local'")" ] && ok "user row gone" || bad "user row remains"
[ -z "$(sql "SELECT id FROM competitions WHERE name='Zed Solo'")" ] && ok "solo competition gone" || bad "solo competition remains"
[ "$(sql "SELECT COUNT(*) FROM athletes")" = "$((ALICE_BEFORE-1))" ] && ok "exactly one athlete removed" || bad "athlete count changed by something other than 1"
[ -n "$(sql "SELECT id FROM competitions WHERE name='Test Comp One'")" ] && ok "other competitions untouched" || bad "Test Comp One is gone"
c=$(code -b $Z -c $Z $B/app/delete-account)
[ "$c" != 200 ] && ok "old session no longer works (HTTP $c)" || bad "old session still reaches the app"
c=$(code $B/account-deleted.jsp); [ "$c" = 302 ] && ok "goodbye page is only reachable as the result of a deletion" || bad "goodbye page directly: HTTP $c"
grep -c "ERROR" $SERVER_DIR/log/server.log | sed 's/^/  note: ERROR lines in log: /'
finish
