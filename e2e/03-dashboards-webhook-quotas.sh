#!/bin/bash
# Scenario 3 (run after e2e1.sh + e2e2.sh on the automated test server): dashboards, webhook, token refresh, quotas, past competition.
B=${BASE:-http://localhost:8082}
T=$(cat /tmp/e2e_dir); A="$T/alice.jar"; BO="$T/bob.jar"
FAILS=0
ok()  { echo "  PASS  $*"; }
bad() { echo "  FAIL  $*"; FAILS=$((FAILS+1)); }
code() { curl -s -o "$T/out.html" -w "%{http_code}" "$@"; }
text() { sed 's/<[^>]*>/ /g' "$T/out.html" | tr -s ' \n'; }
CONF=/c/TFS/wildfly-test-auto/configuration/standalone.xml
PW=$(grep -o 'user-name="[^"]*" password="[^"]*"' $CONF | sed -n 2p | sed -E 's/.*password="([^"]*)".*/\1/'); US=$(grep -o 'user-name="[^"]*" password="[^"]*"' $CONF | sed -n 2p | sed -E 's/.*user-name="([^"]*)".*/\1/')
M="/c/Program Files/MySQL/MySQL Server 9.1/bin/mysql.exe"
DB=stravainfo_test_auto
sql() { MYSQL_PWD="$PW" "$M" -u "$US" -N -e "$1" $DB 2>/dev/null; }
LOG=/c/TFS/wildfly-test-auto/console.log
logcount() { grep -c "$1" $LOG; }
webhook() { curl -s -o /dev/null -w "%{http_code}" -X POST -H "Content-Type: application/json" -d "$1" $B/api/strava/webhook; }
ev() { # ev <aspect> <activityId> <ownerId> <subscriptionId> [updatesJson]
  echo "{\"object_type\":\"activity\",\"object_id\":$2,\"aspect_type\":\"$1\",\"owner_id\":$3,\"subscription_id\":$4,\"event_time\":$(date +%s)${5:+,\"updates\":$5}}"; }

COMP=$(sql "SELECT id FROM competitions WHERE name='Test Comp One'")
ALICE=9000001
echo "competition: $COMP   alice strava id: $ALICE"

echo "== 12. Dashboard tabs render with real (generated) data"
# Scenario 2 deleted the competition Alice had selected, which now (correctly) clears the selection; pick hers again.
code -b $A -c $A "$B/app/select-competition?competitionId=$COMP" >/dev/null
for tab in AthleteHistory LeaderBoard HonourRoll AthleteSummary Insights; do
  c=$(code -b $A -c $A "$B/app/$tab"); len=$(wc -c < $T/out.html)
  if [ "$c" = 200 ] && [ "$len" -gt 300 ]; then ok "/app/$tab -> 200 ($len bytes)"; else bad "/app/$tab -> $c ($len bytes)"; fi
done
c=$(code -b $A -c $A "$B/app/Insights")
text | grep -q "Hall of fame" && ok "Insights shows the Hall of fame" || bad "no Hall of fame on Insights"
grep -q "rankTrendChart" $T/out.html && ok "position chart is on the page" || bad "no position chart"
grep -q "Full ranking" $T/out.html && ok "awards have the Full ranking toggle" || bad "no Full ranking toggle"
text | grep -q "You:" && ok "Alice sees her own standing on the cards ($(text | grep -o 'You: [^.]*(#[0-9]*)' | head -1))" || bad "no 'You:' standing line"
c=$(code -b $BO -c $BO "$B/app/Insights"); text | grep -q "Hall of fame" && ok "Bob sees it too" || bad "Bob has no Hall of fame"
c=$(code -b $A -c $A "$B/app/LeaderBoard"); text | grep -q -i "bob" && ok "leaderboard lists Bob" || echo "  (Bob not on leaderboard text; may be named from fake athlete: $(text | grep -o -i 'Bob [A-Za-z]*' | head -1))"

echo "== 13. Webhook handshake and event hardening"
c=$(curl -s -o /dev/null -w "%{http_code}" "$B/api/strava/webhook?hub.mode=subscribe&hub.verify_token=&hub.challenge=abc"); [ "$c" = 403 ] && ok "empty verify token refused (403)" || bad "empty verify token returned $c"
c=$(curl -s -o /dev/null -w "%{http_code}" "$B/api/strava/webhook?hub.mode=subscribe&hub.verify_token=guess&hub.challenge=abc"); [ "$c" = 403 ] && ok "wrong verify token refused (403)" || bad "wrong verify token returned $c"
c=$(webhook '{}'); [ "$c" = 200 ] && ok "empty event acknowledged (200), nothing to do" || bad "empty event returned $c"

ACT=$(sql "SELECT id FROM test_strava_activity WHERE athlete_id=$ALICE ORDER BY start_epoch DESC LIMIT 1"); echo "  Alice's newest fake activity: $ACT"
BEFORE=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
echo "  activity rows stored for Alice in the competition: $BEFORE"

echo "  -- forged DELETE (activity still exists on 'Strava'): must be ignored"
n0=$(logcount "not applied")
c=$(webhook "$(ev delete $ACT $ALICE 1)"); sleep 6
AFTER=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
n1=$(logcount "not applied")
[ "$AFTER" = "$BEFORE" ] && [ "$n1" -gt "$n0" ] && ok "forged delete ignored, rows still $AFTER, log says: $(grep 'not applied' $LOG | tail -1 | sed -E 's/.*StravaWebhook: //' | cut -c1-90)" || bad "forged delete NOT ignored (rows $BEFORE -> $AFTER, log lines $n0 -> $n1)"

echo "  -- forged HIDDEN (activity is still public): must be ignored"
n0=$(logcount "not applied")
c=$(webhook "$(ev update $ACT $ALICE 1 '{"private":"true"}')"); sleep 6
AFTER=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
n1=$(logcount "not applied")
[ "$AFTER" = "$BEFORE" ] && [ "$n1" -gt "$n0" ] && ok "forged hide ignored" || bad "forged hide NOT ignored (rows $BEFORE -> $AFTER)"

echo "  -- event for the wrong subscription id: ignored"
n0=$(logcount "ignoring event for subscription")
c=$(webhook "$(ev delete $ACT $ALICE 999)"); sleep 3; n1=$(logcount "ignoring event for subscription")
[ "$n1" -gt "$n0" ] && ok "wrong subscription ignored" || bad "wrong subscription not ignored"

echo "  -- real DELETE (activity really gone on 'Strava'): applied"
sql "UPDATE test_strava_activity SET deleted=1 WHERE id=$ACT"
c=$(webhook "$(ev delete $ACT $ALICE 1)"); sleep 8
AFTER=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
[ "$AFTER" -lt "$BEFORE" ] && ok "real delete applied: rows $BEFORE -> $AFTER" || bad "real delete NOT applied (rows $BEFORE -> $AFTER); log: $(grep -E 'onActivityDeleted|failed to process' $LOG | tail -2 | cut -c1-160)"

echo "  -- real HIDE (activity turned private on 'Strava'): applied"
ACT2=$(sql "SELECT id FROM test_strava_activity WHERE athlete_id=$ALICE AND deleted=0 AND is_private=0 ORDER BY start_epoch DESC LIMIT 1")
B2=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
sql "UPDATE test_strava_activity SET is_private=1 WHERE id=$ACT2"
c=$(webhook "$(ev update $ACT2 $ALICE 1 '{"private":"true"}')"); sleep 8
A2=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
[ "$A2" -lt "$B2" ] && ok "real hide applied: rows $B2 -> $A2" || bad "real hide NOT applied (rows $B2 -> $A2)"

echo "  -- CREATE: a new workout appears"
NOW=$(date +%s)
NEWID=$(sql "INSERT INTO test_strava_activity (athlete_id,name,type,sport_type,distance_m,moving_time_s,elapsed_time_s,start_epoch) VALUES ($ALICE,'Webhook Run','Run','Run',9000,3000,3100,$((NOW-3600))); SELECT LAST_INSERT_ID();")
B3=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
c=$(webhook "$(ev create $NEWID $ALICE 1)"); sleep 8
A3=$(sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.athlete_id='$ALICE' AND ca.competition_id=$COMP")
[ "$A3" -gt "$B3" ] && ok "new activity added: rows $B3 -> $A3" || bad "new activity NOT added (rows $B3 -> $A3); log: $(grep -E 'onActivityCreated|failed to process' $LOG | tail -2 | cut -c1-160)"

echo "== 14. Expired token is refreshed before the type-change update (the old bug)"
sql "UPDATE athletes SET expires_at=1000 WHERE id='$ALICE'"
r0=$(logcount "Refreshing token for athlete: Alice")
c=$(webhook "$(ev update $NEWID $ALICE 1 '{"type":"Ride"}')"); sleep 8
r1=$(logcount "Refreshing token for athlete: Alice")
EXP=$(sql "SELECT expires_at FROM athletes WHERE id='$ALICE'")
[ "$r1" -gt "$r0" ] && [ "$EXP" -gt "$NOW" ] && ok "token was refreshed (expires_at now $EXP) and the update went through" || bad "token not refreshed (refresh log $r0 -> $r1, expires_at $EXP)"
grep -q "failed to process" $LOG && echo "  note: some events logged 'failed to process': $(grep 'failed to process' $LOG | tail -1 | cut -c1-200)"

echo "== 15. Invite quotas with a big batch (35 addresses)"
EMAILS=$(for i in $(seq 1 35); do printf "guest%02d@test.local," $i; done)
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=bulkInvite" --data-urlencode "competitionId=$COMP" --data-urlencode "emails=$EMAILS" --data-urlencode "message=hi" $B/app/competition-invitations)
SENT=$(sql "SELECT COUNT(*) FROM invite_send_log WHERE sender_user_id=(SELECT id FROM app_users WHERE email='alice@test.local')")
PEND=$(sql "SELECT COUNT(*) FROM competition_invitation WHERE competition_id=$COMP AND status='pending'")
MEM=$(sql "SELECT COUNT(*) FROM competition_athlete WHERE competition_id=$COMP AND status='active'")
echo "  invites logged by Alice: $SENT   pending in competition: $PEND   active members: $MEM"
[ "$((PEND+MEM))" -le 30 ] && ok "members + pending invitations = $((PEND+MEM)) (never above the 30 limit)" || bad "competition exceeded 30: $((PEND+MEM))"
text | grep -o -i "not sent, [a-z0-9 ()]*" | sort | uniq -c | head -3
[ "$SENT" -le 30 ] && ok "Alice's invites in 24h = $SENT (limit 30)" || bad "Alice sent $SENT invites in a day"

echo "== 16. A past (completed) competition is listed and can be opened"
S1=$(date -d "-90 days" +%Y-%m-%d); E1=$(date -d "-20 days" +%Y-%m-%d)
echo "  (Alice already runs 3 live competitions, so use Bob to create the past one)"
c=$(code -b $BO -c $BO -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Past Comp" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$S1" --data-urlencode "endDate=$E1" --data-urlencode "startingGoal=15" $B/app/competition-setup); echo "  create past comp -> $c"
PAST=$(sql "SELECT id FROM competitions WHERE name='Past Comp'"); echo "  past competition id: ${PAST:-none}"
if [ -n "$PAST" ]; then
  c=$(code -b $BO -c $BO "$B/app/select-competition?competitionId=$PAST"); echo "  select -> $c"
  sleep 10
  for tab in AthleteHistory LeaderBoard HonourRoll AthleteSummary Insights; do
    c=$(code -b $BO -c $BO "$B/app/$tab"); len=$(wc -c < $T/out.html)
    if [ "$c" = 200 ] && [ "$len" -gt 200 ]; then ok "past comp: /app/$tab -> 200 ($len bytes)"; else bad "past comp: /app/$tab -> $c ($len bytes)"; fi
  done
fi

echo "== 17. Server log: anything unexpected?"
ERRS=$(grep " ERROR " $LOG | grep -v -E "Competition setup validation failed|Loading class .com.mysql.jdbc.Driver" | cut -c1-210)
if [ -z "$ERRS" ]; then ok "no unexpected ERROR lines"; else bad "unexpected errors in the log:"; echo "$ERRS" | head -8; fi
echo; echo "failures: $FAILS"
