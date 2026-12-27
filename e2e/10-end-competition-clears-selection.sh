#!/bin/bash
# Scenario 10: after the only competition is ended, the dashboard must stop showing it (it used to stay selected).
. "$(dirname "$0")/lib.sh"
C="$T/erin.jar"
N=$(date +%s)
NAME="Erin Ending $N"
echo "== 10. Ending a competition clears the selection"
login $C erin@test.local "Erin End" >/dev/null
link_strava $C Erin End >/dev/null
S=$(date -d "-3 days" +%Y-%m-%d); E=$(date -d "+30 days" +%Y-%m-%d)
code -b $C -c $C -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=$NAME" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$S" --data-urlencode "endDate=$E" --data-urlencode "startingGoal=15" $B/app/competition-setup >/dev/null
sleep 6
ID=$(sql "SELECT id FROM competitions WHERE name='$NAME'")
[ -n "$ID" ] && ok "competition created (id $ID)" || bad "competition missing"
code -b $C -c $C "$B/app/select-competition?competitionId=$ID" >/dev/null
code -b $C -c $C "$B/app/History" >/dev/null
sleep 3
c=$(code -b $C -c $C "$B/app/"); text > $T/before.txt
echo "  (dashboard before ending: HTTP $c, mentions the competition: $(grep -c "$NAME" $T/before.txt))"
code -b $C -c $C -X POST -H "Origin: $B" --data-urlencode "action=end" --data-urlencode "competitionId=$ID" $B/app/competitions >/dev/null
st=$(sql "SELECT status FROM competitions WHERE id=$ID")
[ "$st" = ended ] && ok "the competition is ended" || bad "status is '$st'"
code -b $C -c $C "$B/app/" >/dev/null; text > $T/after.txt
if grep -q "$NAME" $T/after.txt; then bad "the dashboard still shows the ended competition"; else ok "the dashboard no longer shows the ended competition"; fi
code -b $C -c $C "$B/app/History" >/dev/null; text > $T/after_hist.txt
if grep -qi "week complete\|Selected week" $T/after_hist.txt; then bad "History still shows the ended competition's weeks"; else ok "History does not show the ended competition's weeks"; fi
finish
