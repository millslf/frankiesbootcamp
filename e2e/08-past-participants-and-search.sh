#!/bin/bash
# Scenario 8: the "add participants" page. Past participants (people from the admin's own earlier competitions, not in this
# one, A to Z), invite without a page reload (JSON answer), the browser never receives an email address, and the name search
# finds people site-wide while an email only matches when typed in full.
. "$(dirname "$0")/lib.sh"
echo "== 22. Past participants and search"
N=$(date +%s)
P="$T/pp.jar"; Q="$T/pq.jar"; R="$T/pr.jar"; S="$T/ps.jar"; rm -f $P $Q $R $S
for pair in "$P:pp$N@test.local:Pam Plan" "$Q:pq$N@test.local:Quinn Quartz" "$R:pr$N@test.local:Ro Ruby" "$S:ps$N@test.local:Stan Stranger"; do
  jar=${pair%%:*}; rest=${pair#*:}; email=${rest%%:*}; name=${rest#*:}
  login $jar $email "$name" >/dev/null; link_strava $jar 1 ${name% *} ${name#* } >/dev/null
done
id() { sql "SELECT a.id FROM athletes a JOIN app_users u ON u.athlete_id=a.id WHERE u.email='$1'"; }
PID=$(id pp$N@test.local); QID=$(id pq$N@test.local); RID=$(id pr$N@test.local); SID=$(id ps$N@test.local)
[ -n "$PID" ] && [ -n "$QID" ] && [ -n "$RID" ] && [ -n "$SID" ] && ok "four people exist ($PID $QID $RID $SID)" || bad "could not create the four people"

# An earlier competition that Pam, Quinn and Ro were in (Stan was not).
sql "INSERT INTO competitions (name,timezone,start_timestamp,end_timestamp,status) VALUES ('Old Comp $N','Australia/Sydney',UNIX_TIMESTAMP()-86400*200,UNIX_TIMESTAMP()-86400*100,'ended')"
OLD=$(sql "SELECT id FROM competitions WHERE name='Old Comp $N'")
sql "INSERT INTO competition_athlete (competition_id,athlete_id,role,starting_goal,status) VALUES ($OLD,$PID,'admin',20,'active'),($OLD,$QID,'member',20,'active'),($OLD,$RID,'member',20,'active')"

START=$(date -d "+3 days" +%Y-%m-%d)
code -b $P -c $P -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=Pam New Comp $N" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup >/dev/null
NEW=$(sql "SELECT id FROM competitions WHERE name='Pam New Comp $N'")
[ -n "$NEW" ] && ok "Pam created a new competition ($NEW)" || bad "new competition not created"

echo "  -- the page"
c=$(code -b $P -c $P "$B/app/competition-invitations?competitionId=$NEW")
[ "$c" = 200 ] && ok "page renders (HTTP 200)" || bad "page HTTP $c"
grep -q "data-past-list" $T/out.html && ok "past participants list is on the page" || bad "no past participants list"
names=$(grep -o 'data-past-row data-user-id="[^"]*" data-search="[^"]*"' $T/out.html | sed -E 's/.*data-search="([^"]*)"/\1/' | sed -E 's/ .*//' | tr '\n' ',')
[ "$names" = "quinn,ro," ] && ok "Quinn then Ro, A to Z, and not Pam herself or Stan ($names)" || bad "unexpected past list: $names"
grep -q "Last: Old Comp $N" $T/out.html && ok "shows the last competition they shared" || bad "no 'Last: Old Comp $N'"
grep -qi "pq$N@test.local\|pr$N@test.local\|ps$N@test.local" $T/out.html && bad "someone else's email address is in the page" || ok "nobody else's email address is in the page"
grep -q "Stan Stranger" $T/out.html && bad "a stranger is in the past list" || ok "someone from no shared competition is not listed"

echo "  -- invite without a reload"
QU=$(sql "SELECT id FROM app_users WHERE email='pq$N@test.local'")
c=$(code -b $P -c $P -X POST -H "Origin: $B" -H "X-Requested-With: fetch" --data-urlencode "action=inviteCandidate" --data-urlencode "competitionId=$NEW" --data-urlencode "invitedUserId=$QU" --data-urlencode "invitedEmail=attacker@evil.example" --data-urlencode "message=" $B/app/competition-invitations)
grep -q '"ok":true' $T/out.html && ok "JSON says it worked (HTTP $c)" || bad "invite answer: $(cat $T/out.html | head -c 200)"
inv=$(sql "SELECT invited_email FROM competition_invitation WHERE competition_id=$NEW AND invited_user_id='$QU'")
[ "$inv" = "pq$N@test.local" ] && ok "the invitation went to Quinn's own address, not the one the browser sent" || bad "invitation address was '$inv'"
code -b $P -c $P -X POST -H "Origin: $B" -H "X-Requested-With: fetch" --data-urlencode "action=inviteCandidate" --data-urlencode "competitionId=$NEW" --data-urlencode "invitedUserId=$QU" --data-urlencode "message=" $B/app/competition-invitations >/dev/null
grep -q '"ok":false' $T/out.html && ok "a second invite is refused politely: $(grep -o '"message":"[^"]*"' $T/out.html)" || bad "second invite not refused"
c=$(code -b $P -c $P "$B/app/competition-invitations?competitionId=$NEW")
grep -q 'data-user-id="'$QU'"' $T/out.html && bad "Quinn is still in the past list after being invited" || ok "Quinn left the past list once invited"

echo "  -- only the admin may use it"
c=$(code -b $S -c $S -X POST -H "Origin: $B" -H "X-Requested-With: fetch" --data-urlencode "action=inviteCandidate" --data-urlencode "competitionId=$NEW" --data-urlencode "invitedUserId=$QU" --data-urlencode "message=" $B/app/competition-invitations)
[ -z "$(sql "SELECT id FROM competition_invitation WHERE competition_id=$NEW AND invited_by_user_id=(SELECT id FROM app_users WHERE email='ps$N@test.local')")" ] && ok "a non-admin cannot invite (HTTP $c)" || bad "a non-admin created an invitation"

echo "  -- search"
find() { code -b $P -c $P "$B/app/competition-invitations?competitionId=$NEW&q=$1" >/dev/null; grep -c "Stan Stranger" $T/out.html; }
[ "$(find strang)" -ge 1 ] && ok "a name finds someone from anywhere on the site (partial, lower case)" || bad "name search did not find Stan"
[ "$(find STRANGER)" -ge 1 ] && ok "upper case works too" || bad "case-sensitive search"
[ "$(find ps$N@test.local)" -ge 1 ] && ok "a full email address finds the person" || bad "full email did not match"
[ "$(find ps@test)" = 0 ] && ok "part of an email address finds no one" || bad "a partial email matched"
[ "$(find test.local)" = 0 ] && ok "a domain finds no one" || bad "a domain matched people"
finish
