#!/bin/bash
# Scenario 9: the Leave button is offered for a competition that has not started yet, and the server accepts the request
# (here the person is the only admin, so the answer must be the "last admin" refusal, not "not active" or an error page).
. "$(dirname "$0")/lib.sh"
C="$T/dina.jar"
N=$(date +%s)
echo "== 9. Leave a competition before it starts"
login $C dina@test.local "Dina Dawn" >/dev/null
link_strava $C Dina Dawn >/dev/null
S=$(date -d "+10 days" +%Y-%m-%d)
code -b $C -c $C -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Dina Upcoming $N" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$S" --data-urlencode "startingGoal=15" $B/app/competition-setup >/dev/null
sleep 6
ID=$(sql "SELECT id FROM competitions WHERE name='Dina Upcoming $N'")
[ -n "$ID" ] && ok "upcoming competition created (id $ID)" || bad "competition missing"
code -b $C -c $C "$B/app/competitions" >/dev/null
# the Upcoming section is the part of the page between its heading and the next heading
awk '/Upcoming competitions/{f=1} /Available competitions to join/{f=0} f' $T/out.html > $T/upcoming.html
grep -q "name=\"competitionId\" value=\"$ID\"" $T/upcoming.html && grep -q 'value="leave"' $T/upcoming.html && ok "the upcoming list offers Leave" || bad "no Leave button in the upcoming list"
loc=$(curl -s -o /dev/null -w "%{redirect_url}" -b $C -c $C -X POST -H "Origin: $B" --data-urlencode "action=leave" --data-urlencode "competitionId=$ID" $B/app/competitions)
echo "$loc" | grep -q "leaveError=last-admin" && ok "the only admin is told they are the last admin" || bad "unexpected answer to Leave: $loc"
finish
