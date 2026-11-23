#!/bin/bash
# Scenario 6: a competition or user name that contains markup must be shown as text, never run.
# Runs after 01 (Alice owns "Test Comp One"). The name is changed straight in the database, because the creation form
# now refuses such names: this checks the pages themselves are safe too (names written before the check, or by any other route).
. "$(dirname "$0")/lib.sh"
A="$T/alice.jar"
login $A alice@test.local "Alice Admin" >/dev/null     # a fresh session, in case the server was restarted since scenario 1
echo "== 20. Hostile names are harmless"

echo "  -- the creation form refuses a name with markup"
START=$(date -d "-10 days" +%Y-%m-%d)
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=<script>alert(1)</script>" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup)
text | grep -q "cannot contain" && ok "refused: $(text | grep -o 'Competition name cannot contain[^.]*\.' | head -1)" || bad "a markup name was not refused (HTTP $c)"
[ -z "$(sql "SELECT id FROM competitions WHERE name LIKE '%<script>%'")" ] && ok "nothing was created" || bad "a competition with markup in its name exists"
LONG=$(printf 'x%.0s' $(seq 1 81))
c=$(code -b $A -c $A -X POST -H "Origin: $B" --data-urlencode "action=create" --data-urlencode "competitionName=$LONG" --data-urlencode "timezone=Australia/Sydney" --data-urlencode "startDate=$START" --data-urlencode "startingGoal=20" $B/app/competition-setup)
text | grep -q "too long" && ok "an 81 character name is refused" || bad "an over-long name was not refused"

echo "  -- pages show a hostile name as text"
COMP=$(sql "SELECT id FROM competitions WHERE name='Test Comp One'")
sql "UPDATE competitions SET name='<b id=pwned>BOLD</b> <img src=x onerror=alert(1)> Fran''s & \"Friends\"' WHERE id=$COMP"
curl -s -o /dev/null -b $A -c $A "$B/app/select-competition?competitionId=$COMP"
for page in /app/ /app/competitions; do
  c=$(code -b $A -c $A "$B$page")
  if grep -q '<b id=pwned>' $T/out.html || grep -q '<img src=x onerror' $T/out.html; then bad "$page: the raw markup is on the page (it would run)"; else ok "$page: no raw markup on the page"; fi
  grep -q '&lt;b id=pwned&gt;BOLD&lt;/b&gt;' $T/out.html && ok "$page: the name is shown as visible text" || bad "$page: the escaped name is not on the page"
done

echo "  -- the End / Leave confirm dialogs cannot be broken out of"
c=$(code -b $A -c $A "$B/app/competitions")
CONFIRM=$(grep -o 'data-confirm="End [^"]*"' $T/out.html | grep "pwned" | head -1)
echo "  rendered: $(echo "$CONFIRM" | cut -c1-110)"
if echo "$CONFIRM" | grep -q "<b id=pwned>"; then bad "raw markup inside the confirm text"
elif echo "$CONFIRM" | grep -q '&lt;b id=pwned&gt;' && echo "$CONFIRM" | grep -q "Fran&#39;s"; then ok "the hostile name is HTML-escaped inside data-confirm"
else bad "unexpected confirm text: $CONFIRM"; fi
grep -q 'onclick=\|onsubmit=' $T/out.html && bad "an inline onclick/onsubmit handler is still on the page" || ok "no inline event handlers on the page"

sql "UPDATE competitions SET name='Test Comp One' WHERE id=$COMP"
finish
