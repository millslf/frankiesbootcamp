#!/bin/bash
# Scenario 2 (run after e2e1.sh): Bob accepts, then limits, new-account rule and CSRF.
B=${BASE:-http://localhost:8082}
T=$(cat /tmp/e2e_dir); A="$T/alice.jar"; BO="$T/bob.jar"; D="$T/dave.jar"
FAILS=0
ok()  { echo "  PASS  $*"; }
bad() { echo "  FAIL  $*"; FAILS=$((FAILS+1)); }
code() { curl -s -o "$T/out.html" -w "%{http_code}" "$@"; }
text() { sed 's/<[^>]*>/ /g' "$T/out.html" | tr -s ' \n'; }
MYSQL="/c/Program Files/MySQL/MySQL Server 9.1/bin/mysql.exe"

echo "== 6. Bob opens his invitation and accepts it"
c=$(code -b $BO -c $BO $B/app/invitations); echo "  /app/invitations -> $c"
text | grep -q "Test Comp One" && ok "Bob now sees the invitation to Test Comp One (the onboarding loop is fixed)" || bad "invitation page does not show Test Comp One"
INV=$(grep -o -E "name=.invitationId. value=.[0-9]+" $T/out.html | head -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o -E "name=.token. value=.[A-Za-z0-9]+" $T/out.html | head -1 | sed -E "s/.*value=.//")
echo "  invitationId: ${INV:-unknown}"
if [ -n "$INV" ]; then
  c=$(code -b $BO -c $BO -X POST -H "Origin: $B" --data-urlencode "action=accept" --data-urlencode "invitationId=$INV" --data-urlencode "token=$TOKEN" --data-urlencode "startingGoal=18" $B/app/invitations/respond)
  echo "  accept -> $c"; [ "$c" = 302 ] && ok "accepted (redirect)" || { bad "accept returned $c"; text | head -c 300; echo; }
  c=$(code -b $BO -c $BO $B/app/); text | grep -q "Test Comp One" && ok "Bob's dashboard now shows Test Comp One" || bad "Bob's dashboard does not show the competition"
fi

echo "== 7. Competition limits"
START=$(date -d "-30 days" +%Y-%m-%d)
for n in 2 3 4; do
  c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Extra Comp $n" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup)
  if [ $n -le 3 ]; then [ "$c" = 302 ] && ok "competition #$n created" || bad "competition #$n returned $c"
  else
    if [ "$c" = 200 ] && text | grep -q -i "live competitions\|limit"; then ok "4th competition is refused: $(text | grep -i -o 'You already run [^.]*\.[^.]*\.' | head -1)"; else bad "4th competition was not refused (HTTP $c)"; fi
  fi
done

echo "== 8. The create / invite / delete loop is closed"
IDS=$(curl -s -b $A -c $A $B/app/competitions | grep -o "competitionId=[0-9]*" | sort -u | cut -d= -f2 | tr '\n' ' '); echo "  Alice's competitions: $IDS"
LAST=$(echo $IDS | awk '{print $NF}')
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=delete" --data-urlencode "competitionId=$LAST" $B/app/competitions); echo "  delete (alone in it) -> $c"
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Loop Comp" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup)
if [ "$c" = 200 ] && text | grep -q -i "every 30 days\|deleted ones still count"; then ok "after deleting, a new one is still refused: $(text | grep -i -o 'You can create at most[^.]*\.' | head -1)"; else bad "the delete-and-recreate loop is NOT closed (HTTP $c)"; fi
FIRST=$(echo $IDS | awk '{print $1}')
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=delete" --data-urlencode "competitionId=$FIRST" $B/app/competitions)
loc=$(curl -s -o /dev/null -w "%{redirect_url}" -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=delete" --data-urlencode "competitionId=$FIRST" $B/app/competitions)
echo "$loc" | grep -q "delete-has-members" && ok "deleting a competition Bob has joined is refused (end it instead)" || echo "  (delete of first competition -> $c $loc)"

echo "== 9. A brand-new account (Dave) cannot create or invite"
c=$(code -c $D -b $D -X POST -H "Origin: $B" --data-urlencode "email=dave@test.local" --data-urlencode "name=Dave Newcomer" --data-urlencode "fresh=1" $B/test-login)
loc=$(curl -s -o /dev/null -w "%{redirect_url}" "$B/test-strava/authorize/new?redirect_uri=$B/api/Auth&state=popup&first=Dave&last=New&sex=M"); code -c $D -b $D "$loc" >/dev/null
c=$(code -b $D -c $D -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Dave Comp" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup)
text | grep -q "24 hours after signing up" && ok "Dave is told: $(text | grep -o 'New accounts[^.]*\.' | head -1)" || bad "Dave was not blocked (HTTP $c)"

echo "== 10. CSRF: a cross-site POST on a logged-in session is blocked"
c=$(code -b $A -c $A -X POST -H "Origin: https://evil.example" -H "Sec-Fetch-Site: cross-site" --data-urlencode "action=delete" --data-urlencode "competitionId=$FIRST" $B/app/competitions)
[ "$c" = 403 ] && ok "cross-site delete -> 403" || bad "cross-site delete returned $c"

echo "== 11. What the limit logs recorded (permanent, not removed by deleting a competition)"
PW=$(grep -o 'user-name="[^"]*" password="[^"]*"' /c/TFS/wildfly-test-auto/configuration/standalone.xml | sed -n 2p | sed -E 's/.*password="([^"]*)".*/\1/'); US=$(grep -o 'user-name="[^"]*" password="[^"]*"' /c/TFS/wildfly-test-auto/configuration/standalone.xml | sed -n 2p | sed -E 's/.*user-name="([^"]*)".*/\1/')
MYSQL_PWD="$PW" "$MYSQL" -u "$US" -N -e "SELECT CONCAT('  competitions created (log): ', COUNT(*)) FROM stravainfo_test_auto.competition_creation_log; SELECT CONCAT('  invites sent (log): ', COUNT(*)) FROM stravainfo_test_auto.invite_send_log; SELECT CONCAT('  competitions now marked deleted: ', COUNT(*)) FROM stravainfo_test_auto.competitions WHERE status='deleted';" 2>/dev/null
echo; echo "failures: $FAILS"
