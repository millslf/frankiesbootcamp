#!/bin/bash
# Scenario 4: a user whose only competitions are one PAST and one UPCOMING (no active one).
# Regression test: the History, Summary and Insights tabs used to answer "A linked athlete is required" (HTTP 400).
. "$(dirname "$0")/lib.sh"
C="$T/carol.jar"
echo "== 18. Only a past and an upcoming competition"
login $C carol@test.local "Carol Coach" >/dev/null
link_strava $C Carol Coach >/dev/null
S1=$(date -d "-90 days" +%Y-%m-%d); E1=$(date -d "-20 days" +%Y-%m-%d); S2=$(date -d "+10 days" +%Y-%m-%d)
code -b $C -c $C -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Carol Past" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$S1" --data-urlencode "endDate=$E1" --data-urlencode "startingGoal=15" $B/app/competition-setup >/dev/null
code -b $C -c $C -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Carol Upcoming" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$S2" --data-urlencode "startingGoal=15" $B/app/competition-setup >/dev/null
sleep 8
PAST=$(sql "SELECT id FROM competitions WHERE name='Carol Past'")
[ -n "$PAST" ] && ok "past competition created (id $PAST)" || bad "past competition missing"
code -b $C -c $C "$B/app/select-competition?competitionId=$PAST" >/dev/null; sleep 12
for tab in "" AthleteHistory LeaderBoard HonourRoll AthleteSummary Insights; do
  c=$(code -b $C -c $C "$B/app/$tab"); len=$(wc -c < $T/out.html)
  if [ "$c" = 200 ] && [ "$len" -gt 300 ]; then ok "/app/$tab -> 200 ($len bytes)"; else bad "/app/$tab -> $c ($len bytes): $(text | head -c 80)"; fi
done
finish
