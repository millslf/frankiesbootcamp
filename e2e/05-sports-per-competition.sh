#!/bin/bash
# Scenario 5: choosing which sports count in a competition.
# Erin has a Run, a Walk, a Swim and a Ride in the window. A "runs only" competition must score only the run;
# a competition with no sports ticked scores all four; a later webhook Walk is ignored by the runs-only one.
. "$(dirname "$0")/lib.sh"
E="$T/erin.jar"
echo "== 19. Sports per competition"
login $E erin@test.local "Erin Example" >/dev/null
link_strava $E Erin Example >/dev/null
EID=$(sql "SELECT id FROM test_strava_athlete WHERE firstname='Erin' LIMIT 1"); echo "  Erin's fake Strava id: $EID"
# a known mix inside the competition window, on top of the generated history
sql "DELETE FROM test_strava_activity WHERE athlete_id=$EID"
NOW=$(date +%s)
for spec in "Run:Run:8000:2700" "Walk:Walk:5000:3600" "Swim:Swim:1500:2400" "Ride:Ride:30000:4500" "Pickleball:Pickleball:0:7200"; do
  IFS=: read t s d m <<< "$spec"
  sql "INSERT INTO test_strava_activity (athlete_id,name,type,sport_type,distance_m,moving_time_s,elapsed_time_s,start_epoch) VALUES ($EID,'Mix $t','$t','$s',$d,$m,$m,$((NOW-86400*(RANDOM%5+2))))"
done

echo "  -- the creation form offers the sports"
c=$(code -b $E -c $E $B/app/competition-setup)
grep -q 'name="eligibleSports"' $T/out.html && grep -q "Road ride" $T/out.html && grep -q "Pickleball" $T/out.html && grep -q "Yoga" $T/out.html && ok "form has the sport tick-boxes (including Road ride, Pickleball and Yoga)" || bad "no sport picker on the form, or the new sports are missing from it"

START=$(date -d "-30 days" +%Y-%m-%d)
echo "  -- an unknown sport is refused"
c=$(code -b $E -c $E -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Bad Sports" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" --data-urlencode "eligibleSports=Quidditch" $B/app/competition-setup)
text | grep -q "Unknown sport" && ok "unknown sport refused: $(text | grep -o 'Unknown sport[^.]*' | head -1)" || bad "unknown sport not refused (HTTP $c)"
[ -z "$(sql "SELECT id FROM competitions WHERE name='Bad Sports'")" ] && ok "nothing was created for the bad request" || bad "a competition was created anyway"

echo "  -- a runs-only competition"
c=$(code -b $E -c $E -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Runs Only" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" --data-urlencode "eligibleSports=Run" $B/app/competition-setup)
[ "$c" = 302 ] && ok "created (redirect)" || bad "create returned $c"
RUNS=$(sql "SELECT id FROM competitions WHERE name='Runs Only'")
echo "  stored sports: $(sql "SELECT eligible_sports FROM competitions WHERE id=$RUNS")"
sleep 10
TYPES=$(sql "SELECT GROUP_CONCAT(DISTINCT d.sport_type ORDER BY d.sport_type) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.competition_id=$RUNS")
echo "  sports scored in Runs Only: ${TYPES:-none}"
[ "$TYPES" = "Run" ] && ok "only the run was scored" || bad "expected only Run, got: $TYPES"

echo "  -- a competition with nothing ticked counts everything"
c=$(code -b $E -c $E -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Everything" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup)
ALL=$(sql "SELECT id FROM competitions WHERE name='Everything'")
STORED=$(sql "SELECT eligible_sports FROM competitions WHERE id=$ALL"); { [ -z "$STORED" ] || [ "$STORED" = "NULL" ]; } && ok "no restriction stored (all sports)" || bad "a restriction was stored: $STORED"
sleep 10
TYPES=$(sql "SELECT GROUP_CONCAT(DISTINCT d.sport_type ORDER BY d.sport_type) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.competition_id=$ALL")
echo "  sports scored in Everything: ${TYPES:-none}"
N=$(echo "$TYPES" | tr ',' '\n' | grep -c .)
[ "$N" -ge 5 ] && ok "all five sports were scored ($TYPES)" || bad "expected 5 sports, got: $TYPES"
PB=$(sql "SELECT ROUND(SUM(d.calculated_distance),2) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.competition_id=$ALL AND d.sport_type='Pickleball'")
awk -v v="$PB" 'BEGIN{exit !(v>7.99 && v<8.01)}' && ok "2 hours of pickleball scored 8 points (it used to be ignored)" || bad "pickleball scored '$PB', expected 8.00"

echo "  -- the competitions page says what counts"
c=$(code -b $E -c $E $B/app/competitions)
text | grep -q "Counts only: Run" && ok "page shows 'Counts only: Run' for the restricted competition" || bad "no 'Counts only' label"
[ "$(text | grep -o 'Counts only' | wc -l)" = 1 ] && ok "and nothing for the all-sports one" || bad "unexpected number of 'Counts only' labels: $(text | grep -o 'Counts only' | wc -l)"

echo "  -- a new Walk arriving by webhook: ignored by Runs Only, counted by Everything"
WID=$(sql "INSERT INTO test_strava_activity (athlete_id,name,type,sport_type,distance_m,moving_time_s,elapsed_time_s,start_epoch) VALUES ($EID,'Webhook Walk','Walk','Walk',3000,1800,1800,$((NOW-1800))); SELECT LAST_INSERT_ID();")
cnt() { sql "SELECT COUNT(*) FROM competition_activity_detail d JOIN competition_athlete ca ON ca.id=d.competition_athlete_id WHERE ca.competition_id=$1"; }
R0=$(cnt $RUNS); A0=$(cnt $ALL)
curl -s -o /dev/null -X POST -H "Content-Type: application/json" -d "{\"object_type\":\"activity\",\"object_id\":$WID,\"aspect_type\":\"create\",\"owner_id\":$EID,\"subscription_id\":1,\"event_time\":$NOW}" $B/api/strava/webhook
sleep 10
R1=$(cnt $RUNS); A1=$(cnt $ALL)
[ "$R1" = "$R0" ] && ok "Runs Only unchanged ($R0 -> $R1)" || bad "Runs Only changed ($R0 -> $R1)"
[ "$A1" -gt "$A0" ] && ok "Everything gained the walk ($A0 -> $A1)" || bad "Everything did not gain the walk ($A0 -> $A1)"
finish
